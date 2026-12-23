import ImageIO
import Metal
import Shared

/// Paints a `StageFrame` with Metal. Everything about what is drawn, where and
/// in which colour is decided in shared code; this only passes it on. Port of
/// androidApp's `StagePainter`.
///
/// Immutable once made, so the live stage on the main thread and the stills on
/// their queue share one: the mesh, the textures and the pipelines are here, and
/// whatever changes from frame to frame is in the caller's `StageScratch`.
final class StagePainter: @unchecked Sendable {
    static let colour = MTLPixelFormat.bgra8Unorm
    static let depth = MTLPixelFormat.depth32Float
    static let samples = 4

    let device: MTLDevice
    let queue: MTLCommandQueue
    private let vertices: MTLBuffer
    private let indices: MTLBuffer
    private let textures: [MTLTexture]
    private let white: MTLTexture
    /// One for every frame and every still: they share a queue, which paints them one after the other.
    private let shadow: MTLTexture
    private let room: MTLRenderPipelineState
    private let surface: [StageBlend: MTLRenderPipelineState]
    private let mark: [StageBlend: MTLRenderPipelineState]
    private let surfaceShadow: MTLRenderPipelineState
    private let markShadow: MTLRenderPipelineState
    private let always: MTLDepthStencilState
    private let solid: MTLDepthStencilState
    private let seeThrough: MTLDepthStencilState

    enum Failure: Error { case noGPU, unreadable(String) }

    init(library: StageLibrary, folder: URL) throws {
        guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue() else { throw Failure.noGPU }
        self.device = device
        self.queue = queue
        let kit = library.kit

        func buffer(_ start: Int32, _ length: Int32) throws -> MTLBuffer {
            guard let made = device.makeBuffer(length: Int(length), options: .storageModeShared) else { throw Failure.noGPU }
            StageIos.shared.writeBytes(from: kit.bytes, start: start, count: length, to: made.contents())
            return made
        }
        vertices = try buffer(kit.vertexStart, kit.vertexCount * 32)
        indices = try buffer(kit.indexStart, kit.indexCount * 2)

        let names = kit.textures
        var loaded = [MTLTexture?](repeating: nil, count: names.count)
        loaded.withUnsafeMutableBufferPointer { slots in
            nonisolated(unsafe) let slots = slots
            DispatchQueue.concurrentPerform(iterations: names.count) { i in
                slots[i] = Self.texture(folder.appendingPathComponent("tex/\(names[i]).webp"), device: device)
            }
        }
        textures = try zip(names, loaded).map { name, texture in
            guard let texture else { throw Failure.unreadable(name) }
            return texture
        }
        let plain = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: 1, height: 1, mipmapped: false)
        guard let white = device.makeTexture(descriptor: plain) else { throw Failure.noGPU }
        white.replace(region: MTLRegionMake2D(0, 0, 1, 1), mipmapLevel: 0, withBytes: [UInt8](repeating: 255, count: 4), bytesPerRow: 4)
        self.white = white
        let size = Int(StageFrame.companion.SHADOW_SIZE)
        let map = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: Self.depth, width: size, height: size, mipmapped: false)
        map.usage = [.renderTarget, .shaderRead]
        map.storageMode = .private
        guard let shadow = device.makeTexture(descriptor: map) else { throw Failure.noGPU }
        self.shadow = shadow
        if let commands = queue.makeCommandBuffer(), let blit = commands.makeBlitCommandEncoder() {
            textures.forEach(blit.generateMipmaps)
            blit.endEncoding()
            commands.commit()
        }

        let source = try device.makeLibrary(source: StageShaders.shared.metal, options: nil)
        func pipeline(_ program: StageProgram, _ blend: StageBlend?) throws -> MTLRenderPipelineState {
            let name = StageShaders.shared.metalName(program: program)
            let made = MTLRenderPipelineDescriptor()
            made.vertexFunction = source.makeFunction(name: "\(name)Vertex")
            made.depthAttachmentPixelFormat = Self.depth
            if let blend, let colour = made.colorAttachments[0] {
                made.fragmentFunction = source.makeFunction(name: "\(name)Fragment")
                made.rasterSampleCount = Self.samples
                colour.pixelFormat = Self.colour
                if blend != .solid {
                    // Colours come out of the shader with alpha multiplied in.
                    colour.isBlendingEnabled = true
                    colour.sourceRGBBlendFactor = .one
                    colour.sourceAlphaBlendFactor = .one
                    colour.destinationRGBBlendFactor = blend == .over ? .oneMinusSourceAlpha : .one
                    colour.destinationAlphaBlendFactor = colour.destinationRGBBlendFactor
                }
            }
            return try device.makeRenderPipelineState(descriptor: made)
        }
        let blends: [StageBlend] = [.solid, .over, .glow]
        room = try pipeline(.room, .solid)
        surface = try Dictionary(uniqueKeysWithValues: blends.map { ($0, try pipeline(.surface, $0)) })
        mark = try Dictionary(uniqueKeysWithValues: blends.map { ($0, try pipeline(.mark, $0)) })
        surfaceShadow = try pipeline(.surfaceShadow, nil)
        markShadow = try pipeline(.markShadow, nil)

        func depthState(_ compare: MTLCompareFunction, writes: Bool) throws -> MTLDepthStencilState {
            let made = MTLDepthStencilDescriptor()
            made.depthCompareFunction = compare
            made.isDepthWriteEnabled = writes
            guard let state = device.makeDepthStencilState(descriptor: made) else { throw Failure.noGPU }
            return state
        }
        always = try depthState(.always, writes: true)
        solid = try depthState(.lessEqual, writes: true)
        seeThrough = try depthState(.lessEqual, writes: false)
    }

    /// Encodes the shadow pass and then `pass`, which must have `samples`
    /// samples and a `depth` attachment.
    func paint(_ frame: StageFrame, with scratch: StageScratch, to pass: MTLRenderPassDescriptor, in commands: MTLCommandBuffer) {
        scratch.fill(from: frame)
        let draws = frame.draws.filter { $0.count > 0 }

        let shade = MTLRenderPassDescriptor()
        shade.depthAttachment.texture = shadow
        shade.depthAttachment.loadAction = .clear
        shade.depthAttachment.storeAction = .store
        if let encoder = commands.makeRenderCommandEncoder(descriptor: shade) {
            encoder.setDepthStencilState(solid)
            encoder.setDepthBias(2, slopeScale: 2.5, clamp: 0.01)
            encoder.setVertexBuffer(scratch.scene, offset: 0, index: 1)
            encoder.setVertexBuffer(scratch.bones, offset: 0, index: 2)
            for draw in draws where draw.castsShadow {
                encoder.setRenderPipelineState(draw.isMark ? markShadow : surfaceShadow)
                issue(draw, with: scratch, in: encoder)
            }
            encoder.endEncoding()
        }

        guard let encoder = commands.makeRenderCommandEncoder(descriptor: pass) else { return }
        encoder.setFrontFacing(.counterClockwise)
        encoder.setCullMode(.none)
        encoder.setVertexBuffer(scratch.scene, offset: 0, index: 1)
        encoder.setFragmentBuffer(scratch.scene, offset: 0, index: 1)
        encoder.setVertexBuffer(scratch.bones, offset: 0, index: 2)
        encoder.setFragmentTexture(shadow, index: 2)
        encoder.setRenderPipelineState(room)
        encoder.setDepthStencilState(always)
        encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        for draw in draws {
            encoder.setDepthStencilState(draw.blend == .solid ? solid : seeThrough)
            guard let pipeline = (draw.isMark ? mark : surface)[draw.blend] else { continue }
            encoder.setRenderPipelineState(pipeline)
            encoder.setFragmentBuffer(scratch.uniforms, offset: Int(draw.slot) * StageScratch.stride, index: 3)
            if !draw.isMark {
                encoder.setFragmentTexture(draw.paint < 0 ? white : textures[Int(draw.paint)], index: 0)
                encoder.setFragmentTexture(draw.normals < 0 ? white : textures[Int(draw.normals)], index: 1)
            }
            issue(draw, with: scratch, in: encoder)
        }
        encoder.endEncoding()
    }

    private func issue(_ draw: StageDraw, with scratch: StageScratch, in encoder: MTLRenderCommandEncoder) {
        encoder.setVertexBuffer(scratch.uniforms, offset: Int(draw.slot) * StageScratch.stride, index: 3)
        if draw.isMark {
            encoder.setVertexBuffer(scratch.marks, offset: 0, index: 0)
            encoder.drawPrimitives(type: .triangle, vertexStart: Int(draw.first), vertexCount: Int(draw.count))
        } else {
            encoder.setVertexBuffer(vertices, offset: 0, index: 0)
            encoder.drawIndexedPrimitives(
                type: .triangle, indexCount: Int(draw.count), indexType: .uint16,
                indexBuffer: indices, indexBufferOffset: Int(draw.first) * 2
            )
        }
    }

    /// Alpha is multiplied in, which is what the shaders expect and what
    /// mipmaps need. The bitmap keeps the file's own colour space, so no number
    /// in a normal map is "corrected" on the way.
    private static func texture(_ url: URL, device: MTLDevice) -> MTLTexture? {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil),
              let space = image.colorSpace,
              let bitmap = CGContext(
                  data: nil, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: image.width * 4,
                  space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              )
        else { return nil }
        bitmap.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        let made = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .rgba8Unorm, width: image.width, height: image.height, mipmapped: true)
        guard let pixels = bitmap.data, let texture = device.makeTexture(descriptor: made) else { return nil }
        texture.replace(region: MTLRegionMake2D(0, 0, image.width, image.height), mipmapLevel: 0, withBytes: pixels, bytesPerRow: image.width * 4)
        return texture
    }
}

/// The memory one frame is written to while the GPU may still be reading the last.
final class StageScratch {
    static let stride = 256

    let scene: MTLBuffer
    let bones: MTLBuffer
    private(set) var uniforms: MTLBuffer
    private(set) var marks: MTLBuffer
    private let device: MTLDevice

    init?(device: MTLDevice) {
        guard let scene = device.makeBuffer(length: 32 * 16),
              let bones = device.makeBuffer(length: 256 * 48),
              let uniforms = device.makeBuffer(length: 64 * Self.stride),
              let marks = device.makeBuffer(length: 128 * 1024)
        else { return nil }
        self.device = device
        self.scene = scene
        self.bones = bones
        self.uniforms = uniforms
        self.marks = marks
    }

    fileprivate func fill(from frame: StageFrame) {
        write(frame.scene, frame.scene.size, to: scene)
        write(frame.bones, frame.bones.size, to: bones)
        uniforms = roomy(uniforms, for: frame.uniforms.size)
        write(frame.uniforms, frame.uniforms.size, to: uniforms)
        let floats = frame.markCount * StageFrame.companion.MARK_FLOATS
        marks = roomy(marks, for: floats)
        write(frame.marks, floats, to: marks)
    }

    private func write(_ floats: KotlinFloatArray, _ count: Int32, to buffer: MTLBuffer) {
        StageIos.shared.writeFloats(from: floats, count: count, to: buffer.contents())
    }

    private func roomy(_ buffer: MTLBuffer, for floats: Int32) -> MTLBuffer {
        let needed = Int(floats) * 4
        return buffer.length >= needed ? buffer : device.makeBuffer(length: needed * 2) ?? buffer
    }
}
