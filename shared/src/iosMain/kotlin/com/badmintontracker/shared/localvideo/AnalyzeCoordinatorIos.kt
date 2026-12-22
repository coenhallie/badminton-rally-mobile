package com.badmintontracker.shared.localvideo

import com.badmintontracker.shared.RallyApp
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.local.CloudPoseOutcome
import com.badmintontracker.shared.local.cloudPoseError
import kotlinx.cinterop.BetaInteropApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.stringByStandardizingPath

/**
 * Resolves a Documents-relative [uri] under [documentsPath], rejecting any
 * absolute, blank, or traversal path that could escape the documents root.
 */
@OptIn(BetaInteropApi::class)
internal fun resolveDocumentsVideoPath(documentsPath: String, uri: String): String {
    require(documentsPath.isNotBlank()) { "documentsPath must not be blank" }
    require(uri.isNotBlank()) { "Video path must not be blank" }
    require('\u0000' !in uri) { "Video path must not contain null bytes" }
    require(!uri.startsWith("/")) { "Video path must be relative: $uri" }
    require(uri.split('/').none { it == ".." }) { "Video path must not contain '..': $uri" }

    val base = NSString.create(string = documentsPath).stringByStandardizingPath.trimEnd('/')
    val candidate = NSString.create(string = "$base/$uri").stringByStandardizingPath
    val prefix = if (base.isEmpty()) "/" else "$base/"
    require(candidate.startsWith(prefix) && candidate.length > prefix.length) {
        "Video path escapes documents directory: $uri"
    }
    return candidate
}

/**
 * Backwards-compatible 3-argument iOS composition helper (suppresses stdout logging).
 */
fun createIosAnalyzeCoordinator(
    rally: RallyApp,
    documentsPath: String,
    saveCloudAnalysis: (entryId: String, outcome: CloudPoseOutcome) -> Boolean,
): AnalyzeCoordinator = createIosAnalyzeCoordinator(
    rally = rally,
    documentsPath = documentsPath,
    debugLog = false,
    saveCloudAnalysis = saveCloudAnalysis,
)

/**
 * iOS composition helper: wires the shared AnalyzeCoordinator with a
 * file-streaming channel (entry.uri is a Documents-relative path on iOS).
 */
fun createIosAnalyzeCoordinator(
    rally: RallyApp,
    documentsPath: String,
    debugLog: Boolean,
    saveCloudAnalysis: (entryId: String, outcome: CloudPoseOutcome) -> Boolean,
): AnalyzeCoordinator = createIosAnalyzeCoordinatorWithOwner(
    rally = rally,
    documentsPath = documentsPath,
    debugLog = debugLog,
    saveCloudAnalysis = { _, entryId, outcome -> saveCloudAnalysis(entryId, outcome) },
)

/**
 * Owner-aware iOS composition helper so Swift can route cloud pose writes directly
 * to the verified [ownerId]'s directory instead of relying on mutable global state.
 */
fun createIosAnalyzeCoordinatorWithOwner(
    rally: RallyApp,
    documentsPath: String,
    debugLog: Boolean,
    saveCloudAnalysis: (ownerId: String, entryId: String, outcome: CloudPoseOutcome) -> Boolean,
): AnalyzeCoordinator =
    rally.analyzeCoordinator(
        scope = rally.sessionScope,
        openChannel = { uri, offset ->
            openLocalVideoChannel(
                absolutePath = resolveDocumentsVideoPath(documentsPath, uri),
                offset = offset,
                scope = rally.sessionScope,
            )
        },
        log = { msg -> if (debugLog) println("AnalyzeCoordinator: $msg") },
        installCloudPoses = { videoId, onProgress ->
            val owner = rally.auth.currentUserId()
            rally.cloudPoseCoordinator(log = { msg -> if (debugLog) println("CloudPose: $msg") })
                .installChecked(videoId, onProgress) { outcome ->
                    owner != null &&
                        owner == rally.auth.currentUserId() &&
                        saveCloudAnalysis(owner, videoId, outcome)
                }.getOrThrow()
        },
    )

/**
 * Backwards-compatible 4-argument on-demand cloud pose downloader (suppresses stdout logging).
 */
suspend fun installCloudPoseOrMessage(
    rally: RallyApp,
    videoId: String,
    onProgress: (Float) -> Unit,
    saveCloudAnalysis: (entryId: String, outcome: CloudPoseOutcome) -> Boolean,
): String? = installCloudPoseOrMessage(
    rally = rally,
    videoId = videoId,
    debugLog = false,
    onProgress = onProgress,
    saveCloudAnalysis = saveCloudAnalysis,
)

/**
 * On-demand cloud pose downloader for iOS `AnalysisSection` (linked players and
 * second phones): downloads & decodes off the main thread, invokes [saveCloudAnalysis],
 * and returns a user-facing error message or null on success.
 */
suspend fun installCloudPoseOrMessage(
    rally: RallyApp,
    videoId: String,
    debugLog: Boolean,
    onProgress: (Float) -> Unit,
    saveCloudAnalysis: (entryId: String, outcome: CloudPoseOutcome) -> Boolean,
): String? = installCloudPoseWithOwnerOrMessage(
    rally = rally,
    videoId = videoId,
    debugLog = debugLog,
    onProgress = onProgress,
    saveCloudAnalysis = { _, entryId, outcome -> saveCloudAnalysis(entryId, outcome) },
)

/**
 * Owner-aware on-demand cloud pose downloader for iOS `AnalysisSection`.
 */
suspend fun installCloudPoseWithOwnerOrMessage(
    rally: RallyApp,
    videoId: String,
    debugLog: Boolean,
    onProgress: (Float) -> Unit,
    saveCloudAnalysis: (ownerId: String, entryId: String, outcome: CloudPoseOutcome) -> Boolean,
): String? {
    val result = withContext(Dispatchers.Default) {
        val owner = rally.auth.currentUserId()
        rally.cloudPoseCoordinator(log = { msg -> if (debugLog) println("CloudPose: $msg") })
            .installChecked(videoId, onProgress) { outcome ->
                owner != null &&
                    owner == rally.auth.currentUserId() &&
                    saveCloudAnalysis(owner, videoId, outcome)
            }
    }
    return result.fold(
        onSuccess = { installed -> if (installed) null else PlayerInviteCopy.ANALYSIS_UNAVAILABLE },
        onFailure = ::cloudPoseError,
    )
}
