package com.badmintontracker.shared

import com.badmintontracker.shared.auth.accountOrNull
import com.badmintontracker.shared.exercises.DrillProgressRepository
import com.badmintontracker.shared.invites.PlayerAccessRepository
import com.badmintontracker.shared.invites.PlayerAccessRepositoryImpl
import com.badmintontracker.shared.localvideo.AnalyzeCoordinator
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.local.CloudPoseCoordinator
import com.badmintontracker.shared.local.DeviceThroughputRepository
import com.badmintontracker.shared.local.RallyReviews
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.LocalVideoRemoval
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.localvideo.orphanedLocalVideoIds
import com.badmintontracker.shared.players.PlayersRepository
import com.badmintontracker.shared.players.PlayersRepositoryImpl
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
import com.badmintontracker.shared.repo.CloudPoseRepository
import com.badmintontracker.shared.repo.CloudPoseRepositoryImpl
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.repo.MediaRepositoryImpl
import com.badmintontracker.shared.repo.SharesRepository
import com.badmintontracker.shared.repo.SharesRepositoryImpl
import com.badmintontracker.shared.repo.VideosRepository
import com.badmintontracker.shared.repo.VideosRepositoryImpl
import com.badmintontracker.shared.repo.toAuthState
import com.badmintontracker.shared.scoring.ScoreLogsRepository
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.runSuspendCatching
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.storage.resumable.ResumableCache
import io.github.jan.supabase.storage.resumable.SettingsResumableCache
import io.ktor.client.engine.HttpClientEngine
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
    onLocalVideoRemoved: (LocalVideoEntry, LocalVideoRemoval) -> Unit = { _, _ -> },
) {
    private val resumableCache: ResumableCache = SettingsResumableCache(settings)
    val client: SupabaseClient = buildSupabaseClient(config, settings, sessionSettings, httpEngine, resumableCache)

    internal val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Session restoration can finish between constructing the local stores and
    // starting the collector. Capture the owner before any store reads it so
    // that the first authenticated emission reloads stores created signed out.
    private val initialOwnerId = client.auth.accountOrNull()?.id
    private val clipsImpl = ClipsRepositoryImpl(client)
    private val mediaImpl = MediaRepositoryImpl(client)
    private val videosImpl = VideosRepositoryImpl(client)
    private val labelsImpl = AnnotationLabelsRepositoryImpl(
        client = client,
        settings = settings,
        scope = sessionScope,
        observeSession = false,
    )
    private val playersImpl = PlayersRepositoryImpl(
        client = client,
        settings = settings,
        scope = sessionScope,
        observeSession = false,
    )
    private val playerAccessImpl = PlayerAccessRepositoryImpl(client, settings)

    val auth:         AuthRepository             = AuthRepositoryImpl(client)
    val clips:        ClipsRepository            = clipsImpl
    val annotations:  AnnotationsRepository      = AnnotationsRepositoryImpl(client)
    val labels:       AnnotationLabelsRepository = labelsImpl
    val players:      PlayersRepository          = playersImpl
    val playerAccess: PlayerAccessRepository     = playerAccessImpl
    val media:        MediaRepository            = mediaImpl
    val shares:       SharesRepository           = SharesRepositoryImpl(client)
    val videos:       VideosRepository           = videosImpl
    val cloudPoses:   CloudPoseRepository        = CloudPoseRepositoryImpl(client)

    // distinct, because several statuses now share a value: a refresh that fails
    // and then succeeds is AUTHENTICATED three times over, and no screen should be
    // told the session changed when it did not.
    val authState: Flow<AuthState> = auth.sessionFlow.map { it.toAuthState() }.distinctUntilChanged()

    private val currentOwnerId: () -> String? = { client.auth.accountOrNull()?.id }

    // On-device local video registry + annotations (account-scoped persistence, native UI).
    val rallyReviews = RallyReviews(settings, currentOwnerId)
    val localVideos = LocalVideoRepository(settings, { entry, reason ->
        if (reason == LocalVideoRemoval.DISCARDED) rallyReviews.discard(entry.id)
        onLocalVideoRemoved(entry, reason)
    }, currentOwnerId)
    val localAnnotations: LocalAnnotationsRepository    = LocalAnnotationsRepository(settings, currentOwnerId)
    val themePrefs:       ThemePreferenceRepository     = ThemePreferenceRepository(settings)
    val playbackPrefs:    PlaybackPreferenceRepository  = PlaybackPreferenceRepository(settings)
    val racketArmPrefs:   RacketArmPreferenceRepository = RacketArmPreferenceRepository(settings, currentOwnerId)
    val drillProgress:    DrillProgressRepository       = DrillProgressRepository(client, settings) {
        Clock.System.now().toEpochMilliseconds()
    }

    /**
     * What this phone has learned about how fast it analyses.
     */
    val deviceThroughput: DeviceThroughputRepository = DeviceThroughputRepository(settings)

    // Matches scored on this phone. Local first, like the video registry above it:
    // a match is created and scored courtside, where there is usually no signal.
    val scoreLogs: ScoreLogsRepository = ScoreLogsRepository(
        client, settings, Clock.System::now,
        onSynced = { knownScoreLogIds ->
            orphanedLocalVideoIds(localVideos.entries.value, knownScoreLogIds)
                .forEach { id ->
                    localVideos.update(id) { it.copy(scoreLogId = null, resultSeen = true) }
                }
        },
    )

    private val listenersLock = SyncLock()
    private val accountClearedListeners = mutableListOf<() -> Unit>()

    /**
     * Registers a hook invoked whenever the signed-in account signs out or switches
     * to a different user, so coordinators and platform runners/caches can cancel
     * in-flight jobs and drop account-scoped state cleanly.
     */
    fun registerOnAccountCleared(listener: () -> Unit) {
        listenersLock.withLock { accountClearedListeners += listener }
    }

    /** Cancels background session scopes owned by this [RallyApp] instance. */
    fun close() {
        listenersLock.withLock { accountClearedListeners.clear() }
        sessionScope.cancel()
    }

    /**
     * Single owner-transition authority across all repositories: drops account-scoped
     * in-memory caches (and scrubs single-slot disk caches on explicit sign-out) as
     * soon as the session signs out or switches to another user.
     */
    internal val sessionCacheCleaner: Job = sessionScope.launch {
        var lastOwner: String? = initialOwnerId
        client.auth.sessionStatus.collect { status ->
            when (status) {
                is SessionStatus.Authenticated -> {
                    val nextOwner = status.session.user?.id
                    if (nextOwner != lastOwner) {
                        if (lastOwner != null) {
                            clearAccountCaches(explicitSignOut = false)
                        } else {
                            reloadLocalStoresForOwner()
                        }
                        lastOwner = nextOwner
                    }
                }
                is SessionStatus.RefreshFailure -> {
                    // Offline cold start: cached session restored without emitting Authenticated.
                    val nextOwner = client.auth.accountOrNull()?.id
                    if (nextOwner != lastOwner) {
                        if (lastOwner != null) {
                            clearAccountCaches(explicitSignOut = false)
                        } else if (nextOwner != null) {
                            reloadLocalStoresForOwner()
                        }
                        lastOwner = nextOwner
                    }
                }
                is SessionStatus.NotAuthenticated -> {
                    if (lastOwner != null) {
                        lastOwner = null
                        clearAccountCaches(explicitSignOut = true)
                    }
                }
                is SessionStatus.Initializing -> Unit
            }
        }
    }

    private suspend fun clearAccountCaches(explicitSignOut: Boolean) {
        clipsImpl.clear()
        videosImpl.clear()
        mediaImpl.clear()
        runSuspendCatching { resumableCache.clear() }
        if (explicitSignOut) {
            labelsImpl.clear(clearDisk = true)
            playersImpl.clear(clearDisk = true)
            playerAccessImpl.clear(clearDisk = true)
        } else {
            labelsImpl.reloadForCurrentOwner()
            playersImpl.reloadForCurrentOwner()
            playerAccessImpl.reloadForCurrentOwner()
        }
        scoreLogs.reloadForCurrentOwner()
        localVideos.reloadForCurrentOwner()
        localAnnotations.reloadForCurrentOwner()
        drillProgress.reloadForCurrentOwner()
        notifyAccountCleared()
    }

    private fun reloadLocalStoresForOwner() {
        labelsImpl.reloadForCurrentOwner()
        playersImpl.reloadForCurrentOwner()
        playerAccessImpl.reloadForCurrentOwner()
        scoreLogs.reloadForCurrentOwner()
        localVideos.reloadForCurrentOwner()
        localAnnotations.reloadForCurrentOwner()
        drillProgress.reloadForCurrentOwner()
    }

    private fun notifyAccountCleared() {
        val snapshot = listenersLock.withLock { accountClearedListeners.toList() }
        for (listener in snapshot) {
            try {
                listener()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep notifying remaining listeners even if one throws.
            }
        }
    }

    /**
     * The cloud sibling of the on-device [LocalAnalysisCoordinator]. Built
     * here rather than per platform so both phones fetch and decode a pose
     * artifact the same way; only the sink that stores the result differs.
     */
    fun cloudPoseCoordinator(log: (String) -> Unit = {}): CloudPoseCoordinator =
        CloudPoseCoordinator(repository = cloudPoses, log = log)

    /**
     * Builds the analyze pipeline with the scoring link, owner-change guards, and
     * automatic sign-out cancellation already wired in.
     */
    fun analyzeCoordinator(
        scope: CoroutineScope,
        openChannel: suspend (uri: String, offset: Long) -> ByteReadChannel,
        log: (String) -> Unit = {},
        installCloudPoses: suspend (videoId: String, onProgress: (Float) -> Unit) -> Unit = { _, _ -> },
    ): AnalyzeCoordinator = AnalyzeCoordinator(
        localVideos = localVideos,
        videos = videos,
        clips = clips,
        scope = scope,
        openChannel = openChannel,
        log = log,
        localAnnotations = localAnnotations,
        installCloudPoses = installCloudPoses,
        awaitSession = { client.auth.awaitInitialization() },
        currentOwnerId = currentOwnerId,
        onVideoRowReady = { entryId ->
            // The videos row now exists, so the foreign key can be satisfied. A
            // video-first import has no match and this is a no-op.
            localVideos.get(entryId)?.scoreLogId?.let { scoreLogs.attachVideo(it, entryId) }
        },
    ).also { coordinator ->
        registerOnAccountCleared { coordinator.cancelAll() }
    }
}
