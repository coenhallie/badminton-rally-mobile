package com.badmintontracker.shared.testing

import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.RallyAnnotation
import com.badmintontracker.shared.repo.AnnotationsRepository

data class AddAnnotationCall(
    val clipId: String,
    val timestampSeconds: Float,
    val body: String,
    val label: AnnotationLabel?,
)

class FakeAnnotationsRepository : AnnotationsRepository {
    var annotations: List<RallyAnnotation> = emptyList()
    var nextListForClipsResult: Result<List<RallyAnnotation>>? = null
    var nextAddResult: Result<RallyAnnotation>? = null
    var nextDeleteResult: Result<Unit> = Result.success(Unit)

    val listCalls = mutableListOf<String>()
    val listForClipsCalls = mutableListOf<List<String>>()
    val addCalls = mutableListOf<AddAnnotationCall>()
    val deleteCalls = mutableListOf<String>()

    override suspend fun list(clipId: String): List<RallyAnnotation> {
        listCalls += clipId
        return annotations.filter { it.clipId == clipId }
    }

    override suspend fun listForClips(clipIds: List<String>): Result<List<RallyAnnotation>> {
        listForClipsCalls += clipIds
        return nextListForClipsResult ?: Result.success(annotations.filter { it.clipId in clipIds })
    }

    override suspend fun add(
        clipId: String,
        timestampSeconds: Float,
        body: String,
        label: AnnotationLabel?,
    ): Result<RallyAnnotation> {
        addCalls += AddAnnotationCall(clipId, timestampSeconds, body, label)
        return nextAddResult ?: error("FakeAnnotationsRepository.add: no nextAddResult scripted")
    }

    override suspend fun delete(id: String): Result<Unit> {
        deleteCalls += id
        return nextDeleteResult
    }
}
