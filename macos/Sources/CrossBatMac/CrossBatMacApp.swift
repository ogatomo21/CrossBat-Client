import SwiftUI
import AppKit
import Combine
import UserNotifications
import CrossBatCore

@main struct CrossBatMacApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    var body: some Scene {
        Settings { EmptyView() }
            .commands {
                CommandGroup(replacing: .appSettings) {
                    Button("設定…") { delegate.openSettings() }
                        .keyboardShortcut(",", modifiers: .command)
                }
                SidebarCommands()
            }
    }
}

enum Page: String, CaseIterable, Hashable {
    case devices, updates, settings
    var label: String {
        switch self { case .devices: return "端末"; case .updates: return "更新"; case .settings: return "設定" }
    }
    var icon: String {
        switch self { case .devices: return "house"; case .updates: return "arrow.clockwise"; case .settings: return "gearshape" }
    }
}
@MainActor final class Navigation: ObservableObject {
    @Published var page: Page = .devices
}

@MainActor final class AppDelegate: NSObject, NSApplicationDelegate, NSWindowDelegate, NSMenuDelegate, UNUserNotificationCenterDelegate {
    private let model = Model()
    private let navigation = Navigation()
    private var window: NSWindow?
    private var status: NSStatusItem?
    private var menu: NSMenu?
    private var syncItem: NSMenuItem?
    private var setupObserver: AnyCancellable?
    private var setupWindowMode: Bool?

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.regular)
        if model.notificationAvailable { UNUserNotificationCenter.current().delegate = self }
        let controller = NSHostingController(rootView: MainView(model: model, navigation: navigation))
        let window = NSWindow(contentViewController: controller)
        window.title = "CrossBat"
        window.styleMask = [.titled,.closable,.miniaturizable,.resizable]
        window.setContentSize(NSSize(width: 540, height: 520))
        window.minSize = NSSize(width: 410, height: 440)
        window.isReleasedWhenClosed = false; window.delegate = self
        window.center(); self.window = window
        setupStatusItem()
        model.start()
        observeSetupWindow()
        show()
    }
    private func observeSetupWindow() {
        setupObserver = model.$setupStep.map { $0 != nil }.removeDuplicates().sink { [weak self] setup in
            self?.resizeForSetup(setup)
        }
    }
    private func resizeForSetup(_ setup: Bool) {
        guard setupWindowMode != setup, let window else { return }
        setupWindowMode = setup
        window.title = setup ? "CrossBat 初期設定" : "CrossBat"
        window.minSize = setup ? NSSize(width: 410, height: 420) : NSSize(width: 520, height: 440)
        window.setContentSize(setup ? NSSize(width: 540, height: 520) : NSSize(width: 760, height: 620))
        window.center()
    }
    private func setupStatusItem() {
        let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        status = item
        guard let button = item.button else { return }
        // Use the exact official brand artwork; never recolor or redraw it.
        let url = Bundle.main.url(forResource: "CrossBat", withExtension: "png")
        if let url = url, let image = NSImage(contentsOf: url) {
            image.size = NSSize(width: 20, height: 20); image.isTemplate = false; button.image = image
        } else if let icon = Bundle.main.url(forResource: "CrossBat", withExtension: "icns"), let image = NSImage(contentsOf: icon) {
            image.size = NSSize(width: 20, height: 20); image.isTemplate = false; button.image = image
        } else { button.title = "CB" }
        button.toolTip = "CrossBat"
        button.setAccessibilityLabel("CrossBat")
        button.target = self; button.action = #selector(statusClicked)
        button.sendAction(on: [.leftMouseUp, .rightMouseUp])
        let menu = NSMenu()
        menu.delegate = self
        func entry(_ title: String, _ action: Selector) -> NSMenuItem {
            let entry = NSMenuItem(title: title, action: action, keyEquivalent: "")
            entry.target = self; menu.addItem(entry); return entry
        }
        _ = entry("CrossBat を開く", #selector(show))
        syncItem = entry("今すぐ同期", #selector(sync))
        _ = entry("設定", #selector(settings))
        menu.addItem(.separator())
        _ = entry("終了（同期を停止）", #selector(quit))
        self.menu = menu
    }
    func menuNeedsUpdate(_ menu: NSMenu) { syncItem?.isEnabled = model.canSync }
    @objc private func statusClicked() {
        if NSApp.currentEvent?.type == .rightMouseUp, let button = status?.button, let menu = menu {
            menu.autoenablesItems = false
            menuNeedsUpdate(menu)
            menu.popUp(positioning: nil, at: NSPoint(x: 0, y: button.bounds.minY), in: button)
        } else { show() }
    }
    @objc private func show() {
        window?.makeKeyAndOrderFront(nil); NSApp.activate(ignoringOtherApps: true)
    }
    func openSettings() { navigation.page = .settings; show() }
    @objc private func settings() { openSettings() }
    @objc private func sync() { model.syncNow() }
    @objc private func quit() { NSApp.terminate(nil) }
    func windowShouldClose(_ sender: NSWindow) -> Bool { sender.orderOut(nil); return false }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }
    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool { show(); return true }
    func applicationWillTerminate(_ notification: Notification) {
        model.stop()
        if let status = status { NSStatusBar.system.removeStatusItem(status) }
    }
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                           withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .sound])
    }
}