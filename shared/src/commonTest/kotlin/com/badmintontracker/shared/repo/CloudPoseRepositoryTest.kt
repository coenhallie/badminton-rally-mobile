package com.badmintontracker.shared.repo

import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.testing.TestSupabase
import com.badmintontracker.shared.testing.jsonResponse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.string.shouldContain
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class CloudPoseRepositoryTest {

    private val marks = CourtKeypoints(
        topLeft = listOf(1f, 2f), topRight = listOf(3f, 4f),
        bottomRight = listOf(5f, 6f), bottomLeft = listOf(7f, 8f),
        netLeft = listOf(9f, 10f), netRight = listOf(11f, 12f),
        serviceLineNearLeft = listOf(13f, 14f), serviceLineNearRight = listOf(15f, 16f),
        serviceLineFarLeft = listOf(17f, 18f), serviceLineFarRight = listOf(19f, 20f),
        centerNear = listOf(21f, 22f), centerFar = listOf(23f, 24f),
    )

    @Test
    fun download_rejects_unsafe_storage_paths() = runTest {
        val client = TestSupabase.client { error("must not reach storage for invalid path") }
        val repo = CloudPoseRepositoryImpl(client)
        val badPaths = listOf(
            "",
            "   ",
            "/leading/slash.raw",
            "../escape.raw",
            "uid/../other/poses.raw",
            "uid\\poses.raw",
            "uid/poses\u0000.raw",
        )
        for (bad in badPaths) {
            val result = repo.download(CloudPoseArtifact("v1", bad, 10, marks)) {}
            result.isFailure.shouldBeTrue()
        }
    }

    @Test
    fun artifact_ignores_unsafe_storage_paths_returned_by_rpc() = runTest {
        val client = TestSupabase.signedInClient {
            jsonResponse(
                """[{
                  "poses_artifact_path":"../escape/poses.raw",
                  "poses_frame_count":10,
                  "manual_court_keypoints":{
                    "top_left":[1,2],"top_right":[3,4],"bottom_right":[5,6],"bottom_left":[7,8],
                    "net_left":[9,10],"net_right":[11,12],
                    "service_line_near_left":[13,14],"service_line_near_right":[15,16],
                    "service_line_far_left":[17,18],"service_line_far_right":[19,20],
                    "center_near":[21,22],"center_far":[23,24]
                  }
                }]"""
            )
        }
        val repo = CloudPoseRepositoryImpl(client)
        repo.artifact("v1").getOrThrow().shouldBeNull()
    }

    @Test
    fun download_aborts_when_content_length_exceeds_size_cap() = runTest {
        val piece = ByteArray(1024 * 1024)
        val pieces = 101
        val client = TestSupabase.signedInClient {
            respond(
                // As long as its header says, or the length is what the download fails on.
                content = backgroundScope.writer(Dispatchers.Default) {
                    repeat(pieces) { channel.writeFully(piece) }
                }.channel,
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.OctetStream.toString()),
                    HttpHeaders.ContentLength to listOf((pieces.toLong() * piece.size).toString()),
                ),
            )
        }
        val repo = CloudPoseRepositoryImpl(client)
        val result = repo.download(CloudPoseArtifact("v1", "uid/v1/poses.raw", 10, marks)) {}
        result.exceptionOrNull()?.message.orEmpty() shouldContain "Pose artifact exceeds size limit"
    }
}
