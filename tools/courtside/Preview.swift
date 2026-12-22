import UIKit
import WebKit

// This simulator shortcut opens the authenticated coach experience. The
// recording demo is available only by explicitly choosing the quick action.
@main
class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ app: UIApplication, configurationForConnecting session: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let config = UISceneConfiguration(name: nil, sessionRole: session.role)
        config.delegateClass = PreviewScene.self
        app.shortcutItems = DemoController.index == nil ? [] : [
            UIApplicationShortcutItem(type: "demo", localizedTitle: "Saved rally demo",
                                      localizedSubtitle: "One recording, offline",
                                      icon: UIApplicationShortcutIcon(type: .play))
        ]
        return config
    }
}

class PreviewScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private var showDemo = false
    private var needsLaunch = true

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession,
               options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.overrideUserInterfaceStyle = .dark
        window.rootViewController = LaunchController()
        self.window = window
        showDemo = DemoController.index != nil &&
            (options.shortcutItem?.type == "demo" || ProcessInfo.processInfo.arguments.contains("--demo"))
        window.makeKeyAndVisible()
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        guard needsLaunch else { return }
        needsLaunch = false
        if showDemo {
            window?.rootViewController = DemoController()
            showDemo = false
            return
        }
        let controller = LaunchController()
        window?.rootViewController = controller
        controller.openRoster()
    }

    func sceneDidEnterBackground(_ scene: UIScene) {
        needsLaunch = true
    }

    func windowScene(_ scene: UIWindowScene, performActionFor shortcut: UIApplicationShortcutItem,
                     completionHandler: @escaping (Bool) -> Void) {
        guard shortcut.type == "demo", DemoController.index != nil else { completionHandler(false); return }
        needsLaunch = false
        window?.rootViewController = DemoController()
        completionHandler(true)
    }
}

class LaunchController: UIViewController {
    private let retry = UIButton(configuration: .filled())
    private let descriptionLabel = UILabel()

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 0.043, green: 0.047, blue: 0.063, alpha: 1)
        let name = UILabel()
        name.text = "Volleya."
        name.font = .boldSystemFont(ofSize: 34)
        descriptionLabel.text = "Opening your players…"
        descriptionLabel.numberOfLines = 0
        descriptionLabel.textAlignment = .center
        descriptionLabel.textColor = .secondaryLabel
        retry.setTitle("Open players", for: .normal)
        retry.addAction(UIAction { [weak self] _ in self?.openRoster() }, for: .touchUpInside)
        retry.isHidden = true
        let content = UIStackView(arrangedSubviews: [name, descriptionLabel, retry])
        content.axis = .vertical
        content.spacing = 18
        content.alignment = .center
        content.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(content)
        NSLayoutConstraint.activate([
            content.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            content.centerYAnchor.constraint(equalTo: view.centerYAnchor),
            content.widthAnchor.constraint(equalTo: view.widthAnchor, multiplier: 0.82)
        ])
    }

    func openRoster() {
        loadViewIfNeeded()
        UIApplication.shared.open(URL(string: "volleya-courtside://players")!) { [weak self] opened in
            guard !opened else { return }
            self?.descriptionLabel.text = "Install the Volleya coach build on this simulator to open the player list."
            self?.retry.isHidden = false
        }
    }
}

class DemoController: UIViewController {
    static let index = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "Site")

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        let page = WKWebView(frame: view.bounds, configuration: config)
        page.autoresizingMask = [.flexibleHeight, .flexibleWidth]
        page.scrollView.contentInsetAdjustmentBehavior = .never
        page.scrollView.bounces = false
        page.isOpaque = false
        view.addSubview(page)
        guard let index = Self.index else { return }
        page.loadFileURL(index, allowingReadAccessTo: index.deletingLastPathComponent())
    }
}
