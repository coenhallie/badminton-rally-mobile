package com.badmintontracker.shared

import com.badmintontracker.shared.local.LocalInferenceEngine
import com.badmintontracker.shared.localvideo.AnalyzeCoordinator
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.local.CompositeAnnotationsRepository
import com.badmintontracker.shared.local.CompositeClipsRepository
import com.badmintontracker.shared.local.CompositeMediaRepository
import com.badmintontracker.shared.local.DeviceThroughputRepository
import com.badmintontracker.shared.local.LocalAnalysisCoordinator
import com.badmintontracker.shared.local.LocalClipFile
import com.badmintontracker.shared.local.LocalClipTitles
import com.badmintontracker.shared.local.LocalClipsRepository
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.localvideo.orphanedLocalVideoIds
import com.badmintontracker.shared.prefs.PlaybackPreferenceRepository
import com.badmintontracker.shared.prefs.RacketArmPreferenceRepository
import com.badmintontracker.shared.prefs.ThemePreferenceRepository
import com.badmintontracker.shared.repo.AnnotationLabelsRepository
import com.badmintontracker.shared.repo.AnnotationLabelsRepositoryImpl
import com.badmintontracker.shared.repo.AnnotationsRepository
import com.badmintontracker.shared.repo.AnnotationsRepositoryImpl
import com.badmintontracker.shared.repo.AuthRepository
import com.badmintontracker.shared.repo.AuthRepositoryImpl
import com.badmintontracker.shared.repo.AuthState
import com.badmintontracker.shared.repo.ClipsRepository
import com.badmintontracker.shared.repo.ClipsRepositoryImpl
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.repo.MediaRepositoryImpl
import com.badmintontracker.shared.repo.SharesRepository
import com.badmintontracker.shared.repo.SharesRepositoryImpl
import com.badmintontracker.shared.repo.VideosRepository
import com.badmintontracker.shared.repo.VideosRepositoryImpl
import com.badmintontracker.shared.repo.toAuthState
import com.badmintontracker.shared.scoring.ScoreLogsRepository
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

class RallyApp(
    config: SupabaseConfig,
    private val settings: Settings,
    /**
     * Secure store for the auth session. Defaults to [settings]; iOS passes a
     * Keychain-backed store so the refresh token never sits in a plaintext plist.
     */
    sessionSettings: Settings = settings,
    httpEngine: HttpClientEngine? = null,
    /**
     * Releases what a local-video entry leaves on disk when that entry is
     * removed: the video itself where the app owns it, and on both platforms
     * whatever an on-device analysis of it wrote.
     *
     * iOS passes its file store's delete plus its analysis store's; Android's
     * entries are content:// handles into the gallery, which the app must not
     * delete, so it passes the analysis store's alone. See
     * [LocalVideoRepository].
     */
    onLocalVideoRemoved: (LocalVideoEntry) -> Unit = {},
    /**
     * The cut rallies on this phone, for one entry.
     *
     * Supplied by the platform because the clip sidecar is read with `File` on
     * Android and `URL` on iOS. Defaults to nothing, which is what a test graph
     * and a build without the on-device pipeline both want.
     */
    localClipFiles: (entryId: String) -> List<LocalClipFile> = { _ -> emptyList() },
    /**
     * Scope for the local clip list's recomputation.
     *
     * Android passes its own app-scoped one; iOS passes none and takes the
     * default built here, which is app-scoped by construction because the
     * `RallyApp` that owns it lives for the process.
     */
    appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val client: SupabaseClient = buildSupabaseClient(config, settings, sessionSettings, httpEngine)
    val auth:        AuthRepository        = AuthRepositoryImpl(client)
    val labels:      AnnotationLabelsRepository = AnnotationLabelsRepositoryImpl(client, settings)
    val shares:      SharesRepository      = SharesRepositoryImpl(client)
    val videos:      VideosRepository      = VideosRepositoryImpl(client)

    val authState: Flow<AuthState> = auth.sessionFlow.map { it.toAuthState() }

    // On-device local video registry + annotations (shared persistence, native UI).
    val localVideos:      LocalVideoRepository         = LocalVideoRepository(settings, onLocalVideoRemoved)
    val localAnnotations: LocalAnnotationsRepository   = LocalAnnotationsRepository(settings)
    val themePrefs:       ThemePreferenceRepository    = ThemePreferenceRepository(settings)
    val playbackPrefs:    PlaybackPreferenceRepository = PlaybackPreferenceRepository(settings)
    val racketArmPrefs:   RacketArmPreferenceRepository = RacketArmPreferenceRepository(settings)

    val localClipTitles: LocalClipTitles = LocalClipTitles(settings)
    val localClips: LocalClipsRepository = LocalClipsRepository(
        source = localClipFiles,
        localVideos = localVideos,
        localAnnotations = localAnnotations,
        titles = localClipTitles,
        scope = appScope,
    )

    // Declared below the local half on purpose: Kotlin initialises properties in
    // declaration order, and every one of these three reads `localClips`, which
    // reads `localVideos` and `localAnnotations`. Moved up, the composites would
    // capture uninitialised references - which through the Swift bridge surfaces
    // as nulls rather than as a crash anyone could find.
    //
    // The names and types are unchanged: every screen still reads `clips`,
    // `annotations` and `media`, and none of them knows a local half exists.
    val clips: ClipsRepository = CompositeClipsRepository(
        cloud = ClipsRepositoryImpl(client), local = localClips, titles = localClipTitles,
    )
    val annotations: AnnotationsRepository = CompositeAnnotationsRepository(
        cloud = AnnotationsRepositoryImpl(client),
        localAnnotations = localAnnotations,
        localClips = localClips,
    )
    val media: MediaRepository = CompositeMediaRepository(cloud = MediaRepositoryImpl(client))

    /**
     * Removes a local video and everything the phone holds about it: the entry,
     * its notes and its per-rally renames, plus whatever an analysis wrote (via
     * [onLocalVideoRemoved], which the platform supplies).
     *
     * One method rather than a line at each call site. Before this there were
     * five places that removed an entry and its notes, which is four places to
     * forget a third store and a guarantee that a fourth is forgotten in all of
     * them.
     */
    fun removeLocalVideo(entryId: String) {
        localVideos.remove(entryId)
        localAnnotations.removeAllFor(entryId)
        localClipTitles.removeAllFor(entryId)
    }

    /**
     * What this phone has learned about how fast it analyses.
     *
     * Here rather than in each app, where androidApp built its own: the metric
     * picker on both platforms quotes what this holds, and two instances over
     * the same Settings would each carry their own StateFlow and disagree about
     * the number for as long as one of them had not been rebuilt.
     */
    val deviceThroughput: DeviceThroughputRepository = DeviceThroughputRepository(settings)

    // Matches scored on this phone. Local first, like the video registry above it:
    // a match is created and scored courtside, where there is usually no signal.
    val scoreLogs: ScoreLogsRepository = ScoreLogsRepository(
        client, settings, Clock.System::now,
        onSynced = { knownScoreLogIds ->
            // A video whose match is gone is invisible: every "on this phone" list
            // filters to entries with no scoreLogId, and there is no match row left
            // to show it under. Detaching gives it back to the local video list.
            //
            // Wired here for the same reason onVideoRowReady below is: these are two
            // repositories that must not know about each other, and this is where
            // the app graph already joins them.
            orphanedLocalVideoIds(localVideos.entries.value, knownScoreLogIds)
                .forEach { id ->
                    // resultSeen too, and this is not tidiness. Both platforms
                    // raise the "no rallies found" dialog for the first standalone
                    // entry that is FAILED and unseen, so detaching an old orphan
                    // makes it eligible and it interrupts the next launch with the
                    // outcome of a run inside a match that no longer exists. Seen
                    // on a real device the first time this shipped. The failure is
                    // not hidden: the row itself still shows it, with Retry.
                    localVideos.update(id) { it.copy(scoreLogId = null, resultSeen = true) }
                }
        },
    )

    /**
     * Builds the on-device analyze pipeline. Both platforms call this rather
     * than constructing a coordinator themselves, for the same reason as
     * [analyzeCoordinator] below: the sequencing must not be able to differ
     * per platform.
     *
     * The platform supplies only [engine] - decode and inference. Everything
     * downstream of raw model output is shared code, which is what the
     * section 5.1 boundary is for.
     */
    fun localAnalysisCoordinator(
        engine: LocalInferenceEngine,
        log: (String) -> Unit = {},
    ): LocalAnalysisCoordinator = LocalAnalysisCoordinator(engine = engine, log = log)

    /**
     * Builds the analyze pipeline with the scoring link already wired in. Both
     * platforms call this rather than constructing a coordinator themselves, so
     * "a finished upload binds its match" cannot be true on one phone and not the
     * other.
     */
    fun analyzeCoordinator(
        scope: CoroutineScope,
        openChannel: suspend (uri: String, offset: Long) -> ByteReadChannel,
        log: (String) -> Unit = {},
    ): AnalyzeCoordinator = AnalyzeCoordinator(
        localVideos = localVideos,
        videos = videos,
        clips = clips,
        scope = scope,
        openChannel = openChannel,
        log = log,
        localAnnotations = localAnnotations,
        onVideoRowReady = { entryId ->
            // The videos row now exists, so the foreign key can be satisfied. A
            // video-first import has no match and this is a no-op.
            localVideos.get(entryId)?.scoreLogId?.let { scoreLogs.attachVideo(it, entryId) }
        },
    )
}
