package com.badmintontracker.android.localanalysis

import com.badmintontracker.shared.local.CheckpointFile
import java.io.File

/** [CheckpointFile] on this phone's storage: absent, its old self, or complete. */
internal class RawCheckpointFile(private val file: File) : CheckpointFile {

    override fun read(block: (size: Long, source: (into: ByteArray, offset: Int, count: Int) -> Int) -> Unit) {
        if (!file.isFile) return
        file.inputStream().use { block(file.length(), it::read) }
    }

    override fun write(block: (append: (bytes: ByteArray, count: Int) -> Unit) -> Unit) =
        file.writeAtomically { out -> block { bytes, count -> out.write(bytes, 0, count) } }

    override fun delete() {
        file.delete()
    }
}
