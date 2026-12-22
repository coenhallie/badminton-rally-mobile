package com.badmintontracker.shared.localvideo

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writer
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.isActive
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileHandle
import platform.Foundation.create
import platform.Foundation.fileHandleForReadingAtPath
import platform.posix.memcpy

private const val CHUNK_BYTES = 65_536uL

/**
 * Streams a local video file into a ByteReadChannel starting at [offset] —
 * the iOS mirror of Android's contentResolver + skipExactly + toByteReadChannel.
 * Never loads the whole file into memory.
 */
@OptIn(DelicateCoroutinesApi::class)
@Throws(Throwable::class)
fun openLocalVideoChannel(absolutePath: String, offset: Long): ByteReadChannel =
    openLocalVideoChannel(absolutePath, offset, GlobalScope)

/**
 * Streams a local video file into a [ByteReadChannel] tied to [scope] using Ktor's
 * [writer], so cancelling either the channel or [scope] immediately cancels the
 * producer coroutine and closes the underlying [NSFileHandle].
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
@Throws(Throwable::class)
fun openLocalVideoChannel(
    absolutePath: String,
    offset: Long,
    scope: CoroutineScope,
): ByteReadChannel {
    require(offset >= 0L) { "offset must be non-negative: $offset" }
    val handle = NSFileHandle.fileHandleForReadingAtPath(absolutePath)
        ?: error("Video file is missing or access was revoked")
    try {
        handle.seekOrThrow(offset.toULong())
    } catch (t: Throwable) {
        handle.closeAndReturnError(error = null)
        throw t
    }
    return scope.writer(coroutineContext = Dispatchers.IO, autoFlush = true) {
        try {
            while (!channel.isClosedForWrite && isActive) {
                val bytes = autoreleasepool {
                    handle.readChunkOrThrow(CHUNK_BYTES)?.toByteArray()
                }
                if (bytes == null || bytes.isEmpty()) break
                channel.writeFully(bytes, 0, bytes.size)
            }
        } finally {
            handle.closeAndReturnError(error = null)
        }
    }.channel
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun NSFileHandle.seekOrThrow(offset: ULong) = memScoped {
    val err = alloc<ObjCObjectVar<NSError?>>()
    seekToOffset(offset, err.ptr)
    if (err.value != null) {
        error("Couldn't seek video file to resume offset: ${err.value?.localizedDescription}")
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun NSFileHandle.readChunkOrThrow(length: ULong): NSData? = memScoped {
    val err = alloc<ObjCObjectVar<NSError?>>()
    val data = readDataUpToLength(length, err.ptr)
    if (data == null && err.value != null) {
        error("Couldn't read video file: ${err.value?.localizedDescription}")
    }
    data
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun ByteArray.toNSData(): NSData = this.usePinned { pinned ->
    NSData.create(bytes = if (isEmpty()) null else pinned.addressOf(0), length = size.toULong())
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    return ByteArray(size).apply {
        usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    }
}
