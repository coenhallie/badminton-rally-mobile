package com.badmintontracker.android

import com.badmintontracker.android.localanalysis.AnalysisFiles
import com.badmintontracker.shared.local.CloudPoseUnavailable
import com.badmintontracker.android.localanalysis.BackgroundWorkMonitor
import com.badmintontracker.android.localanalysis.LocalAnalysisRunner
import com.badmintontracker.android.localanalysis.LocalAnalysisService
import com.badmintontracker.shared.local.DeviceThroughputRepository
import android.app.Application
import android.net.Uri
import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import com.badmintontracker.android.localvideo.skipExactly
import com.badmintontracker.shared.RallyApp
import com.badmintontracker.shared.SupabaseConfig
import com.badmintontracker.shared.auth.resolveSessionStore
import com.badmintontracker.shared.localvideo.AnalyzeCoordinator
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.prefs.ThemePreferenceRepository
import com.russhwolf.settings.SharedPreferencesSettings
import io.ktor.utils.io.jvm.javaio.toByteReadChannel
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RallyAndroidApp : Application(), SingletonImageLoader.Factory {

    /** App-wide Coil loader that can also decode video frames (local thumbnails). */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()

    lateinit var rally:              RallyApp                   private set
    lateinit var themePrefs:         ThemePreferenceRepository  private set
    lateinit var localVideos:        LocalVideoRepository       private set
    lateinit var localAnnotations:   LocalAnnotationsRepository private set
    lateinit var analyzeCoordinator: AnalyzeCoordinator         private set
    lateinit var localAnalysis:      LocalAnalysisRunner        private set
    lateinit var backgroundWork:     BackgroundWorkMonitor      private set
    lateinit var throughput:         DeviceThroughputRepository private set
    lateinit var installCloudPose:   suspend (String, (Float) -> Unit) -> Unit private set

    private val appExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (BuildConfig.DEBUG) {
            Log.e("RallyAndroidApp", "Uncaught coroutine error", throwable)
        }
    }

    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + appExceptionHandler)

    override fun onCreate() {
        super.onCreate()
        val settings = SharedPreferencesSettings(getSharedPreferences("rally", MODE_PRIVATE))
        val sessionSettings = resolveSessionStore(
            secure = EncryptedSessionSettings(this),
            fallback = settings,
            onFallback = { reason ->
                if (BuildConfig.DEBUG) {
                    Log.w("RallyAndroidApp", "Encrypted session store unavailable ($reason) - falling back")
                }
            },
            allowPlaintextFallback = BuildConfig.DEBUG,
        )
        rally       = RallyApp(
            config = SupabaseConfig(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY),
            settings = settings,
            sessionSettings = sessionSettings,
            // The video itself is a content:// handle into the gallery and is
            // not ours to delete. What IS ours is everything the on-device
            // pipeline wrote about it, and until this was passed nothing
            // deleted that.
            onLocalVideoRemoved = { entry, reason ->
                val root = AnalysisFiles.accountRoot(filesDir, rally.auth.currentUserId()) ?: return@RallyApp
                AnalysisFiles.deleteAll(root, entry.id, reason)
            },
        )
        themePrefs  = rally.themePrefs
        localVideos = rally.localVideos
        localAnnotations = rally.localAnnotations
        // Before analyzeCoordinator, which now needs it: the cloud pose sink
        // writes through this runner's stores. Application-scoped for the same
        // reason the coordinator is - an analysis outlives the screen that
        // starts it - and the app graph's throughput, not a second one over
        // the same Settings: two instances each carry their own StateFlow and
        // would disagree about the estimate until one of them was rebuilt.
        throughput = rally.deviceThroughput
        localAnalysis = LocalAnalysisRunner(
            context = this,
            scope = appScope,
            throughput = throughput,
            log = { if (BuildConfig.DEBUG) Log.i("LocalAnalysis", it) },
            ownerId = { rally.auth.currentUserId() },
            ledger = rally.deviceRuns,
            appBuild = BuildConfig.VERSION_CODE.toString(),
        )
        LocalAnalysisService.onServiceTimeout = localAnalysis::onServiceTimeout
        rally.registerOnAccountCleared {
            localAnalysis.cancelAll()
            val imageLoader = SingletonImageLoader.get(this)
            imageLoader.memoryCache?.clear()
            appScope.launch(Dispatchers.IO) {
                imageLoader.diskCache?.clear()
            }
        }

        val cloudPoses = rally.cloudPoseCoordinator(log = { if (BuildConfig.DEBUG) Log.i("CloudPose", it) })
        installCloudPose = { videoId, onProgress ->
            // Off the main thread: a 30-minute stream decodes to roughly
            // 1.8M keypoint objects, which is the same magnitude an
            // on-device run already holds but is not something to do on
            // the thread drawing a frame.
            withContext(Dispatchers.Default) {
                val owner = rally.auth.currentUserId() ?: throw CloudPoseUnavailable()
                val installed = cloudPoses.installChecked(videoId, onProgress) { outcome ->
                    localAnalysis.saveCloudAnalysis(owner, videoId, outcome)
                }.getOrThrow()
                if (!installed) throw CloudPoseUnavailable()
            }
        }
        analyzeCoordinator = rally.analyzeCoordinator(
            scope = appScope,
            openChannel = { uri, offset ->
                // Throwing here surfaces as FAILED(UPLOAD) with this message - the
                // "file missing / permission revoked" state.
                withContext(Dispatchers.IO) {
                    val stream = runCatching { contentResolver.openInputStream(Uri.parse(uri)) }.getOrNull()
                        ?: error("Video file is missing or access was revoked")
                    try {
                        stream.skipExactly(offset)
                    } catch (t: Throwable) {
                        runCatching { stream.close() }
                        throw t
                    }
                    stream.toByteReadChannel()
                }
            },
            log = { if (BuildConfig.DEBUG) Log.i("AnalyzeCoordinator", it) },
            installCloudPoses = installCloudPose,
        )
        analyzeCoordinator.reattachToProcessing()

        // Last: it reads the two coordinators above, so it cannot be built
        // before them.
        backgroundWork = BackgroundWorkMonitor(
            entries = localVideos.entries,
            progress = analyzeCoordinator.progress,
            device = localAnalysis.state,
            scope = appScope,
        )
    }
}
