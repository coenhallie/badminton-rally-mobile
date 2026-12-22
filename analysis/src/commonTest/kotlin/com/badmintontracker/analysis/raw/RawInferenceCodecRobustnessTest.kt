package com.badmintontracker.analysis.raw

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertFailsWith

class RawInferenceCodecRobustnessTest {

    private val header = RawHeader(
        version = RawInferenceCodec.VERSION,
        fps = 30.0,
        totalFrames = 2,
        videoWidth = 1920,
        videoHeight = 1080,
        modelVersion = "model-λ-v2",
    )

    private val validFrame = RawFrame(
        frame = 0,
        timestamp = 0.0,
        shuttle = RawShuttle(100f, 200f, 0.9f, true),
        boxes = listOf(RawBox(2, 0.8f, 1f, 2f, 3f, 4f)),
        persons = listOf(
            RawPerson(
                box = RawBox(0, 0.95f, 10f, 20f, 30f, 40f),
                keypoints = listOf(RawKeypoint(15f, 25f, 0.85f)),
            ),
        ),
    )

    private val identity = listOf(
        listOf(1.0, 0.0, 0.0),
        listOf(0.0, 1.0, 0.0),
        listOf(0.0, 0.0, 1.0),
    )

    @Test
    fun decode_rejects_non_finite_floats_and_doubles_in_all_payload_records() {
        val badPayloads = listOf(
            RawInference(header, listOf(validFrame.copy(timestamp = Double.NaN))),
            RawInference(header, listOf(validFrame.copy(timestamp = Double.POSITIVE_INFINITY))),
            RawInference(header, listOf(validFrame.copy(shuttle = RawShuttle(Float.NaN, 1f, 1f, true)))),
            RawInference(header, listOf(validFrame.copy(shuttle = RawShuttle(1f, Float.POSITIVE_INFINITY, 1f, true)))),
            RawInference(header, listOf(validFrame.copy(shuttle = RawShuttle(1f, 1f, Float.NEGATIVE_INFINITY, false)))),
            RawInference(header, listOf(validFrame.copy(boxes = listOf(RawBox(0, Float.NaN, 1f, 2f, 3f, 4f))))),
            RawInference(header, listOf(validFrame.copy(boxes = listOf(RawBox(0, 0.5f, 1f, Float.POSITIVE_INFINITY, 3f, 4f))))),
            RawInference(
                header,
                listOf(
                    validFrame.copy(
                        persons = listOf(
                            RawPerson(
                                RawBox(0, 0.9f, 1f, 2f, 3f, 4f),
                                listOf(RawKeypoint(Float.NaN, 1f, 0.9f)),
                            ),
                        ),
                    ),
                ),
            ),
            RawInference(
                header,
                listOf(
                    validFrame.copy(
                        persons = listOf(
                            RawPerson(
                                RawBox(0, 0.9f, 1f, 2f, 3f, 4f),
                                listOf(RawKeypoint(1f, 1f, Float.POSITIVE_INFINITY)),
                            ),
                        ),
                    ),
                ),
            ),
            RawInference(
                header,
                listOf(validFrame),
                camera = CameraMotion(
                    0.0,
                    listOf(
                        CameraSample(
                            0.0,
                            listOf(listOf(Double.NaN, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0)),
                        ),
                    ),
                ),
            ),
        )
        for (bad in badPayloads) {
            val bytes = RawInferenceCodec.encode(bad)
            assertFailsWith<IllegalArgumentException>("expected non-finite stream to be rejected: $bad") {
                RawInferenceCodec.decode(bytes)
            }
        }
    }

    @Test
    fun encode_rejects_malformed_camera_matrix_and_presizes_utf8_stream_exactly() {
        val badCamera = CameraMotion(0.0, listOf(CameraSample(0.0, listOf(listOf(1.0, 0.0)))))
        assertFailsWith<IllegalArgumentException> {
            RawInferenceCodec.encode(RawInference(header, listOf(validFrame), badCamera))
        }

        val full = RawInference(
            header,
            listOf(validFrame, validFrame.copy(frame = 1, timestamp = 0.04, shuttle = null)),
            CameraMotion(0.0, listOf(CameraSample(0.0, identity))),
        )
        val encoded = RawInferenceCodec.encode(full)
        RawInferenceCodec.decode(encoded) shouldBe full
    }
}
