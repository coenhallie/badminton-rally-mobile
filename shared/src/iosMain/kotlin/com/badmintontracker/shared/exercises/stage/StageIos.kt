package com.badmintontracker.shared.exercises.stage

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

/** What Swift needs to use the stage without walking Kotlin arrays one number at a time. */
@OptIn(ExperimentalForeignApi::class)
object StageIos {
    /** The drills in [folder], which is the app's bundled `drill3d`. */
    fun library(folder: String): StageLibrary = StageLibrary { path ->
        val data = checkNotNull(NSData.dataWithContentsOfFile("$folder/$path")) { "$path is not in the app" }
        ByteArray(data.length.toInt()).also { out ->
            if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    }

    /** The first [count] numbers of [from], to memory a GPU buffer lent. */
    fun writeFloats(from: FloatArray, count: Int, to: COpaquePointer) {
        if (count > 0) from.usePinned { memcpy(to, it.addressOf(0), count.toULong() * 4u) }
    }

    fun writeBytes(from: ByteArray, start: Int, count: Int, to: COpaquePointer) {
        if (count > 0) from.usePinned { memcpy(to, it.addressOf(start), count.toULong()) }
    }
}
