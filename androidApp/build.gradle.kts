import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
// Secrets from local.properties or the environment, never from the repo: a
// build handed to anyone outside the team has to be installable, and an
// unsigned release APK is not. Absent on a machine without the key (CI, a
// fresh checkout), the release build type simply stays unsigned rather than fail,
// so `assembleRelease` still works as a compile check there.
fun releaseSecret(name: String): String? =
    (localProperties[name] as? String)?.takeIf { it.isNotBlank() } ?: System.getenv(name)?.takeIf { it.isNotBlank() }

fun quoteBuildConfigString(value: String): String =
    "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r") + "\""

val supabaseUrl       = releaseSecret("SUPABASE_URL").orEmpty()
val supabaseAnonKey   = releaseSecret("SUPABASE_ANON_KEY").orEmpty()
val releaseStoreFile  = releaseSecret("RELEASE_STORE_FILE")?.let { file(it.replaceFirst("~", System.getProperty("user.home"))) }
val hasReleaseSigning = releaseStoreFile != null

// Shared Android/iOS version source — see Config/Version.xcconfig.
val versionConfig: Map<String, String> = rootProject.file("Config/Version.xcconfig")
    .readLines()
    .filterNot { it.trimStart().startsWith("//") }
    .mapNotNull { line ->
        val parts = line.split("=", limit = 2)
        if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
    }
    .toMap()
val sharedVersionName: String = versionConfig["MARKETING_VERSION"]
    ?: error("MARKETING_VERSION missing from Config/Version.xcconfig")
val sharedVersionCode: Int = versionConfig["CURRENT_PROJECT_VERSION"]?.toIntOrNull()
    ?: error("CURRENT_PROJECT_VERSION missing or not an Int in Config/Version.xcconfig")

// Phase 1 model identity: the first 8 hex of each pinned weight SHA, in a
// fixed order. Changes if and only if the weights change.
val phase1ModelVersion: String = run {
    val manifest = rootProject.file("tools/models/manifest.json")
    if (!manifest.exists()) {
        "unpinned"
    } else {
        @Suppress("UNCHECKED_CAST")
        val weights = (groovy.json.JsonSlurper().parse(manifest) as Map<String, Any>)["weights"]
            as Map<String, Map<String, Any>>
        listOf("tracknet", "inpaintnet", "badminton")
            .joinToString("-") { (weights[it]?.get("sha256") as? String)?.take(8) ?: "missing" }
    }
}

android {
    namespace = "com.badmintontracker.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.badmintontracker.android"
        minSdk = 26
        targetSdk = 36
        versionCode = sharedVersionCode
        versionName = sharedVersionName

        buildConfigField("String", "SUPABASE_URL",      quoteBuildConfigString(supabaseUrl))
        buildConfigField("String", "SUPABASE_ANON_KEY", quoteBuildConfigString(supabaseAnonKey))

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Derived from the pinned weight SHAs, never hand-typed. Section 5.4's
        // re-anchoring rule keys on this: when a model change moves a clip
        // boundary, every annotation on that clip has to move with it. A
        // version string someone forgets to bump makes that change invisible
        // and silently strands the annotations.
        buildConfigField("String", "MODEL_VERSION", quoteBuildConfigString(phase1ModelVersion))
    }

    buildFeatures {
        compose     = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseSecret("RELEASE_STORE_PASSWORD")
                keyAlias = releaseSecret("RELEASE_KEY_ALIAS")
                keyPassword = releaseSecret("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

composeCompiler {
    // See the file itself: :analysis has no Compose compiler, so its types
    // are inferred unstable and are compared by instance identity, which the
    // once-per-display-frame position poll defeats.
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_stability.conf"))
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.onnxruntime.android)

    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)

    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.video)
    implementation(libs.zxing.core)
    implementation(libs.play.services.code.scanner)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.settings)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.kotest.assertions)
    testImplementation(libs.settings.test)
    // A Supabase client over a mock HTTP engine, so a view model test can drive
    // a score log delete that the server accepts. Postgrest is what the score
    // log store talks to; the app itself only reaches it through :shared.
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.supabase.postgrest)
}

// The ONNX graphs ship as assets, but they are NOT in git: they are
// 36MB of binary reproducible from the SHA-pinned weights in
// tools/models/manifest.json via tools/models/export_yolo.py and
// export_tracknet.py. Copying them in at build time keeps the repository free
// of large derived artifacts without making the app fetch anything at runtime.
//
// Pose ships as the NANO model at 6.3MB. The medium model the cloud uses is
// 43.5MB, which is why pose was deliberately unbundled until now; nano is
// smaller than the detector and measured at 230ms a frame against medium's
// 1567, so it is both shippable and the only one that runs on a phone.
val bundledModels = listOf(
    "tracknet.fp16.onnx", "badminton.fp16.onnx", "posen.fp16.onnx",
)

// Exported and exercised, but NOT shipped: the gap-filling stage InpaintNet
// belongs to is not run on either platform - see TrackNetRunner's KDoc and the
// pipeline design's section 6.3 - so its 2MB sat in every install as a graph
// nothing loads. It stays in the build because it is the one graph here with a
// genuinely dynamic axis, which is worth proving ONNX Runtime handles on a real
// device; OnnxSessionTest reads it from the TEST apk's assets through the
// instrumentation's own context.
//
// fp32, deliberately, while every other graph here is fp16. The fp16 conversion
// of this one model is broken: measured against the real PyTorch module on
// trajectories shaped like production's chunks, the fp32 graph is within 0.05px
// at 512x288 and the fp16 graph is out by up to 76px and returns NaN outright on
// a third of chunks at the 256 length production uses. That matches the warning
// recorded for the converter it came from - onnxconverter-common fails at Resize
// nodes, and InpaintNet upsamples. See tools/models/README.md step 4. Do not
// "restore consistency" by switching this to the fp16 file.
val testOnlyModels = listOf("inpaintnet.onnx")
val onnxSourceDir = rootProject.layout.projectDirectory.dir("tools/models/onnx")
val onnxAssetsDir = layout.buildDirectory.dir("generated/onnxAssets")
val onnxTestAssetsDir = layout.buildDirectory.dir("generated/onnxTestAssets")

// Fail with the command that fixes it. Without this the app builds fine and
// dies at runtime on a missing asset, which is a far worse place to learn the
// export was never run.
//
// This lives in its own task rather than in copyOnnxModels.doFirst, where it
// used to live and where it did nothing. A Copy task whose source matches no
// file at all is skipped as NO-SOURCE, and a skipped task runs none of its
// actions - so on any checkout without tools/models/onnx, which is every CI
// runner because the directory is gitignored, the guard was skipped and the APK
// was packaged with no models in it. That is the exact failure the guard exists
// to prevent. A task with no inputs is never NO-SOURCE and always runs.
//
// -PonnxModelsOptional=true downgrades the failure to a warning, for builds that
// only need to prove the code compiles and packages. CI's assemble job passes it
// because it cannot export the graphs: that needs the Modal weights and torch.
// An APK built that way will not analyse anything, so do not pass it for a build
// anyone intends to install.
val verifyOnnxModels by tasks.registering {
    description = "Fail when the ONNX graphs the app bundles have not been exported or fail SHA-256 verification."
    val source = onnxSourceDir
    val manifestFile = rootProject.layout.projectDirectory.file("tools/models/manifest.json")
    val allModels = bundledModels + testOnlyModels
    val optional = providers.gradleProperty("onnxModelsOptional")
        .map { it.toBoolean() }.getOrElse(false)
    val signingConfigured = hasReleaseSigning
    doLast {
        val missing = allModels.filterNot { source.file(it).asFile.exists() }
        if (missing.isNotEmpty()) {
            val problem = "missing ONNX graphs in ${source.asFile}: ${missing.joinToString()}\n" +
                "Run: python tools/models/pull_weights.py --tracker-repo ../badminton-tracker\n" +
                "then: python tools/models/export_tracknet.py --tracker-repo ../badminton-tracker\n" +
                "then: python tools/models/export_yolo.py"
            if (optional && signingConfigured) {
                error(
                    "$problem\n-PonnxModelsOptional=true is forbidden when release signing is configured.",
                )
            } else if (optional) {
                logger.warn("WARNING: $problem\nBuilding anyway: -PonnxModelsOptional=true was set.")
            } else {
                error(problem)
            }
        }
        val manifest = manifestFile.asFile
        if (manifest.exists()) {
            val parsed = groovy.json.JsonSlurper().parse(manifest) as? Map<*, *>
                ?: error("tools/models/manifest.json must be a JSON object")
            if (parsed.containsKey("onnx")) {
                val onnxHashes = parsed["onnx"] as? Map<*, *>
                    ?: error("tools/models/manifest.json 'onnx' field must be a JSON object")
                val sha256Pattern = Regex("^[0-9a-fA-F]{64}$")
                val digest = MessageDigest.getInstance("SHA-256")
                for (modelName in allModels) {
                    val modelFile = source.file(modelName).asFile
                    if (!modelFile.exists()) continue
                    if (!onnxHashes.containsKey(modelName)) {
                        error("tools/models/manifest.json 'onnx' section is missing entry for $modelName")
                    }
                    val expected = when (val entry = onnxHashes[modelName]) {
                        is String -> entry
                        is Map<*, *> -> entry["sha256"] as? String
                        else -> null
                    }?.trim()
                    if (expected == null || !sha256Pattern.matches(expected)) {
                        error("tools/models/manifest.json 'onnx' entry for $modelName has invalid sha256")
                    }
                    digest.reset()
                    modelFile.inputStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            digest.update(buf, 0, n)
                        }
                    }
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expected, ignoreCase = true)) {
                        error(
                            "ONNX SHA-256 mismatch for $modelName: expected $expected, got $actual",
                        )
                    }
                }
            }
        }
    }
}

// Sync, not Copy: a Copy leaves whatever is already in the destination alone,
// so renaming a bundled graph left the old file staged and the APK carried
// both. That was not hypothetical - switching InpaintNet from the fp16 file to
// the fp32 one kept shipping the broken fp16 graph beside the good one. Sync
// makes the assets directory match this list exactly.
val copyOnnxModels by tasks.registering(Sync::class) {
    description = "Stage the ONNX graphs as app assets."
    dependsOn(verifyOnnxModels)
    from(onnxSourceDir) { include(bundledModels) }
    into(onnxAssetsDir.map { it.dir("models") })
}

// The same staging for the graph the app does not ship, into the test variant's
// own assets. One task each rather than one task and a filter: `Sync` deletes
// whatever its destination holds that its source does not name, so the two lists
// cannot share a directory.
val copyTestOnlyOnnxModels by tasks.registering(Sync::class) {
    description = "Stage the ONNX graphs only the instrumented tests load."
    dependsOn(verifyOnnxModels)
    from(onnxSourceDir) { include(testOnlyModels) }
    into(onnxTestAssetsDir.map { it.dir("models") })
}

// The 3D athlete and every drill's performance, which tools/drill3d writes. iOS
// bundles the same folder.
val stageAssetsDir = layout.buildDirectory.dir("generated/drillStageAssets")
val copyDrillStage by tasks.registering(Sync::class) {
    description = "Stage the 3D drills as app assets."
    from(rootProject.layout.projectDirectory.dir("drill3d"))
    into(stageAssetsDir.map { it.dir("drill3d") })
}

android.sourceSets.getByName("main").assets.srcDir(onnxAssetsDir)
android.sourceSets.getByName("main").assets.srcDir(stageAssetsDir)
android.sourceSets.getByName("androidTest").assets.srcDir(onnxTestAssetsDir)
// Lint is here alongside the asset merge because it builds its own model of the
// variant, assets included, so it reads this directory too. Without the edge,
// Gradle fails the task with "uses this output of task ':androidApp:copyOnnxModels'
// without declaring an explicit or implicit dependency".
//
// It only ever bit RELEASE builds, and that is why it went unnoticed: lintVital
// runs as part of `assembleRelease` and not of `assembleDebug`, so every debug
// build on every developer machine passed while `assembleRelease` could not
// complete at all.
tasks.matching {
    // ignoreCase because the two families are capitalised differently:
    // `generateReleaseLintVitalReportModel` and `lintVitalAnalyzeRelease`.
    // Matching "Lint" alone silently misses every task of the second kind.
    (it.name.startsWith("merge") && it.name.endsWith("Assets")) ||
        it.name.contains("lint", ignoreCase = true)
}.configureEach { dependsOn(copyOnnxModels, copyTestOnlyOnnxModels, copyDrillStage) }
