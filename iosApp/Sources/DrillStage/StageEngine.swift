import Metal
import Shared
import UIKit

/// The one place that owns the GPU for drills: the athlete's mesh and textures,
/// shared by the live stage and the stills on library cards. Port of
/// androidApp's `StageEngine`.
final class StageEngine: @unchecked Sendable {
    static let shared = StageEngine()

    struct Ready: @unchecked Sendable {
        let painter: StagePainter
        let library: StageLibrary
    }

    struct StillKey: Hashable, Sendable {
        let exerciseId: String
        let leftHanded: Bool
        let width: Int
        let height: Int
    }

    private let queue = DispatchQueue(label: "drill-stage", qos: .userInitiated)
    private let stills = NSCache<NSString, UIImage>()
    // Only ever touched on `queue`.
    private var made: Result<Ready, Error>?
    private var scratch: StageScratch?

    private init() {
        stills.totalCostLimit = 32 * 1024 * 1024
    }

    /// Reads the athlete the first time, off the main thread.
    func ready() async throws -> Ready {
        try await withCheckedThrowingContinuation { waiting in
            queue.async { waiting.resume(with: self.prepare()) }
        }
    }

    func cachedStill(_ key: StillKey) -> UIImage? {
        stills.object(forKey: name(key))
    }

    /// A picture of the drill's key moment, or nil if it was no longer wanted
    /// when its turn came. Drawn once, then kept while there is room.
    func still(_ key: StillKey) async -> UIImage? {
        if let kept = cachedStill(key) { return kept }
        let wanted = Wanted()
        return await withTaskCancellationHandler {
            await withCheckedContinuation { waiting in
                queue.async {
                    guard wanted.still, case let .success(ready) = self.prepare() else { return waiting.resume(returning: nil) }
                    let picture = self.cachedStill(key) ?? self.draw(key, ready)
                    if let picture { self.stills.setObject(picture, forKey: self.name(key), cost: key.width * key.height * 4) }
                    waiting.resume(returning: picture)
                }
            }
        } onCancel: {
            wanted.drop()
        }
    }

    private func name(_ key: StillKey) -> NSString {
        "\(key.exerciseId) \(key.leftHanded) \(key.width)x\(key.height)" as NSString
    }

    private func prepare() -> Result<Ready, Error> {
        if let made { return made }
        let folder = Bundle.main.bundleURL.appendingPathComponent("drill3d")
        let library = StageIos.shared.library(folder: folder.path)
        let result = Result { Ready(painter: try StagePainter(library: library, folder: folder), library: library) }
        // The files are part of the app and the shaders part of its code: failing here is a broken build.
        if case let .failure(error) = result { assertionFailure("The 3D drills cannot be drawn: \(error)") }
        made = result
        return result
    }

    private func draw(_ key: StillKey, _ ready: Ready) -> UIImage? {
        let painter = ready.painter
        scratch = scratch ?? StageScratch(device: painter.device)
        func target(_ format: MTLPixelFormat, samples: Int) -> MTLTexture? {
            let made = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: format, width: key.width, height: key.height, mipmapped: false)
            made.usage = .renderTarget
            made.sampleCount = samples
            made.textureType = samples > 1 ? .type2DMultisample : .type2D
            made.storageMode = samples > 1 ? .private : .shared
            return painter.device.makeTexture(descriptor: made)
        }
        guard let scratch, let commands = painter.queue.makeCommandBuffer(),
              let picture = target(StagePainter.colour, samples: 1),
              let colour = target(StagePainter.colour, samples: StagePainter.samples),
              let depth = target(StagePainter.depth, samples: StagePainter.samples)
        else { return nil }
        let pass = MTLRenderPassDescriptor()
        pass.colorAttachments[0].texture = colour
        pass.colorAttachments[0].resolveTexture = picture
        pass.colorAttachments[0].loadAction = .dontCare
        pass.colorAttachments[0].storeAction = .multisampleResolve
        pass.depthAttachment.texture = depth
        pass.depthAttachment.loadAction = .clear
        pass.depthAttachment.storeAction = .dontCare
        let stage = ready.library.stage(exerciseId: key.exerciseId, leftHanded: key.leftHanded)
        painter.paint(stage.compose(width: Int32(key.width), height: Int32(key.height), still: true), with: scratch, to: pass, in: commands)
        commands.commit()
        commands.waitUntilCompleted()

        let row = key.width * 4
        guard commands.error == nil, let space = CGColorSpace(name: CGColorSpace.sRGB),
              let bitmap = CGContext(
                  data: nil, width: key.width, height: key.height, bitsPerComponent: 8, bytesPerRow: row, space: space,
                  bitmapInfo: CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
              ),
              let pixels = bitmap.data
        else { return nil }
        picture.getBytes(pixels, bytesPerRow: row, from: MTLRegionMake2D(0, 0, key.width, key.height), mipmapLevel: 0)
        return bitmap.makeImage().map { UIImage(cgImage: $0) }
    }
}

/// Whether a card is still on screen, asked from another thread.
private final class Wanted: @unchecked Sendable {
    private let lock = NSLock()
    private var value = true

    var still: Bool { lock.withLock { value } }
    func drop() { lock.withLock { value = false } }
}
