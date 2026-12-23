import SwiftUI
import Shared

@main
struct RallyIOSApp: App {
    /// Only for `supportedInterfaceOrientations`: the app is portrait except while a
    /// video plays fullscreen, and UIKit asks the delegate. See `OrientationLock`.
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    let rally: RallyApp
    let analyze: AnalyzeCoordinator
    /// The stores a fetched cloud analysis lands in. Held here rather than
    /// made per call: it is the same runner the panels read through.
    let localAnalysis: LocalAnalysisRunner

    init() {
        #if DEBUG
        let isDebug = true
        #else
        let isDebug = false
        #endif
        let info = Bundle.main.infoDictionary
        let app = RallyAppIosKt.createRallyApp(
            url: info?["SUPABASE_URL"] as? String ?? "",
            anonKey: info?["SUPABASE_ANON_KEY"] as? String ?? "",
            deleteLocalVideoFile: { LocalVideoFiles.delete(relativePath: $0) },
            deleteLocalAnalysis: { AnalysisFiles.deleteAll(entryId: $0, reason: $1) },
            allowPlaintextFallback: isDebug,
            debugLog: isDebug
        )
        rally = app
        let isRunningTests = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
        if !isRunningTests {
            AnalysisFiles.configureOwnerProvider { app.auth.currentUserId() }
        }
        let runner = LocalAnalysisRunner(
            log: LocalAnalysisRunner.systemLog,
            throughput: app.deviceThroughput,
            ledger: app.deviceRuns
        )
        localAnalysis = runner
        // Before anything can import: reclaim files not referenced by ANY account
        // on this phone (so launching signed-out or under a second account never
        // deletes another account's recorded videos), plus any orphaned temp
        // copies left by an interrupted import or Photos export.
        LocalVideoFiles.sweepOrphans(referenced: app.localVideos.allPersistedUris())
        LocalVideoFiles.sweepTempVideos()
        app.registerOnAccountCleared {
            let gen = runner.invalidateInFlightRuns()
            URLCache.shared.removeAllCachedResponses()
            Task { @MainActor in
                runner.clearStatesBefore(generation: gen)
            }
        }
        analyze = AnalyzeCoordinatorIosKt.createIosAnalyzeCoordinatorWithOwner(
            rally: app,
            documentsPath: LocalVideoFiles.documents.path,
            debugLog: isDebug,
            saveCloudAnalysis: { ownerId, entryId, outcome in
                KotlinBoolean(
                    value: runner.saveCloudAnalysis(ownerId: ownerId, entryId: entryId, outcome: outcome)
                )
            }
        )
        analyze.reattachToProcessing()
    }

    var body: some Scene {
        WindowGroup {
            RootView(rally: rally, analyze: analyze, localAnalysis: localAnalysis)
        }
    }
}
