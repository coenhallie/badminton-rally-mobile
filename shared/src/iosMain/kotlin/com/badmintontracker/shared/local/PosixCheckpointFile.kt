@file:OptIn(ExperimentalForeignApi::class)

package com.badmintontracker.shared.local

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.SEEK_END
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseeko
import platform.posix.fsync
import platform.posix.ftello
import platform.posix.fwrite
import platform.posix.remove
import platform.posix.rename
import platform.posix.rewind
import platform.posix.strerror

/**
 * [CheckpointFile] at [path], whose directory exists.
 *
 * Here and not in Swift, where every byte of an 81 MB stream would cross the bridge
 * in a call of its own. Written beside itself, forced to disk and renamed over the
 * old one, as Android's `writeAtomically` does: absent, its old self, or complete.
 */
class PosixCheckpointFile(private val path: String) : CheckpointFile {

    private val unfinished = "$path.tmp"

    override fun read(block: (size: Long, source: (into: ByteArray, offset: Int, count: Int) -> Int) -> Unit) {
        val file = fopen(path, "rb") ?: return
        try {
            fseeko(file, 0, SEEK_END)
            val size = ftello(file)
            rewind(file)
            block(size) { into, offset, count ->
                if (count == 0) 0
                else into.usePinned { fread(it.addressOf(offset), 1u, count.convert(), file).toInt() }
            }
        } finally {
            fclose(file)
        }
    }

    override fun write(block: (append: (bytes: ByteArray, count: Int) -> Unit) -> Unit) {
        val file = fopen(unfinished, "wb") ?: fail("open")
        try {
            try {
                block { bytes, count ->
                    if (count > 0) {
                        val put = bytes.usePinned { fwrite(it.addressOf(0), 1u, count.convert(), file) }
                        if (put.toInt() != count) fail("write")
                    }
                }
                if (fflush(file) != 0 || fsync(fileno(file)) != 0) fail("write")
            } finally {
                fclose(file)
            }
            if (rename(unfinished, path) != 0) fail("rename")
        } finally {
            // Nothing to remove after a rename, and the cleanup on every other path.
            remove(unfinished)
        }
    }

    override fun delete() {
        remove(path)
    }

    private fun fail(what: String): Nothing = error("could not $what: ${strerror(errno)?.toKString()}")
}
