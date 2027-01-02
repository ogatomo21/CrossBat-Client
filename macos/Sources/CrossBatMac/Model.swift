import Foundation
import AppKit
import Combine
import UserNotifications
import CrossBatCore

@MainActor final class Model: ObservableObject {
    @Published private(set) var session: SessionState?
    @Published private(set) var devices: [Device] = []
    @Published private(set) var email = ""
    @Published private(set) var busy = false
    @Published private(set) var battery = Battery.read()
    @Published private(set) var message = "CrossBat"
    @Published private(set) var notificationMessage = "Web版で端末ごとの通知条件を設定できます。"
    @Published private(set) var nextUpdate: Date?
    @Published private(set) var setupStep: SetupStep? = .welcome
    @Published private(set) var setupAccountReady = false
    @Published private(set) var setupError: String?
    @Published private(set) var cancellingLogin = false
    private var loginTask: Task<Void, Never>?
    var canEnroll: Bool { signedIn && !linked && battery != nil && setupAccountReady && !busy && !storageBlocked && !selection.isEmpty && !enrollName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && enrollName.trimmingCharacters(in: .whitespacesAndNewlines).count <= 64 }

    @Published var enrollName = Host.current().localizedName ?? "Mac"
    @Published var selection = supportedFields
    private let api = API()
    private var timer: Timer?
    private var wakeObserver: NSObjectProtocol?
    private var failures = 0, alertFailures = 0
    private var nextAlert = Date.distantPast
    private var lastRefresh = Date.distantPast, lastSample = Date.distantPast
    private var previous: BatterySample?
    @Published private(set) var storageBlocked = false
    var notificationAvailable: Bool { Bundle.main.bundleIdentifier == "net.ogatomo.crossbat.macos" }
    var signedIn: Bool { session != nil }
    var linked: Bool { session?.queue.device != nil }
    var paused: Bool { session?.paused ?? false }
    var canSync: Bool { signedIn && !paused && !busy && !storageBlocked }
    var queueCount: Int { session?.queue.rows.count ?? 0 }

    func start() {
        if !notificationAvailable { notificationMessage = "通知はCrossBat.appから起動した場合に利用できます。" }
        do {
            session = try Keychain.load()
            setupStep = SetupFlow.initial(session: session)
            if let saved = session { selection = saved.queue.fields.isEmpty ? supportedFields : saved.queue.fields }
        } catch {
            storageBlocked = true
            message = "保存済みのログイン情報を読み込めません。Keychainを確認してください。"
        }
        timer = Timer.scheduledTimer(withTimeInterval: 30, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
        wakeObserver = NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.didWakeNotification,
            object: nil, queue: .main) { [weak self] _ in Task { @MainActor in self?.tick() } }
        if signedIn { begin { try await self.refresh(send: true) } }
    }
    func stop() {
        loginTask?.cancel()
        timer?.invalidate(); timer = nil
        if let observer = wakeObserver { NSWorkspace.shared.notificationCenter.removeObserver(observer) }
        wakeObserver = nil
    }
    private func begin(_ work: @escaping @MainActor () async throws -> Void) {
        guard !busy, !storageBlocked else { return }
        busy = true
        setupError = nil
        Task { @MainActor in
            defer { busy = false }
            do { try await work(); failures = 0; nextUpdate = nil }
            catch CrossBatError.http(401) {
                do { try clearSession(); message = "もう一度ログインしてください。" }
                catch { storageBlocked = true; message = "Keychainのログイン情報を削除できませんでした。" }
            } catch {
                if let failure = error as? CrossBatError, case .storage = failure { storageBlocked = true }
                failures = min(5, failures + 1); nextUpdate = Date().addingTimeInterval(retryDelay(failures))
                message = (error as? CrossBatError)?.localizedDescription ?? "通信できません。少し時間をおいて再試行します。"
                if queueCount > 0 { message += " 未送信 \(queueCount) 件" }
                if setupStep != nil { setupError = message }
            }
        }
    }
    private func save(_ next: SessionState) throws {
        guard session != next else { return }
        do { try Keychain.save(next); session = next }
        catch { throw CrossBatError.storage }
    }
    private func clearSession() throws {
        session = nil; devices = []; email = ""; previous = nil
        setupStep = .welcome; setupAccountReady = false; setupError = nil
        lastSample = .distantPast; lastRefresh = .distantPast; nextAlert = .distantPast; alertFailures = 0
        try Keychain.clear()
        if notificationAvailable {
            UNUserNotificationCenter.current().removeAllPendingNotificationRequests()
            UNUserNotificationCenter.current().removeAllDeliveredNotifications()
        }
    }
    func login() {
        guard !signedIn, !busy, !storageBlocked, loginTask == nil else { return }
        setupStep = .browser; setupError = nil; cancellingLogin = false; busy = true
        message = "ブラウザでGoogleログインを完了してください。"
        loginTask = Task { @MainActor in
            defer { self.busy = false; self.cancellingLogin = false; self.loginTask = nil }
            do {
                let token = try await OAuth.login(api: self.api)
                try Task.checkCancellation()
                var next = SessionState(token: token); next.setupCompleted = false
                try self.save(next)
                self.setupStep = .account
                try await self.refresh(send: true)
                self.failures = 0; self.nextUpdate = nil
            } catch is CancellationError {
                self.setupStep = self.signedIn ? .account : .welcome
                self.message = "ログインをキャンセルしました。"
            } catch {
                if Task.isCancelled {
                    self.setupStep = self.signedIn ? .account : .welcome
                    self.message = "ログインをキャンセルしました。"
                    return
                }
                if let failure = error as? CrossBatError, case .http(401) = failure {
                    do { try self.clearSession() } catch { self.storageBlocked = true }
                }
                if let failure = error as? CrossBatError, case .storage = failure { self.storageBlocked = true }
                self.setupStep = self.signedIn ? .account : .welcome
                self.message = (error as? CrossBatError)?.localizedDescription ?? "ログインできませんでした。接続を確認して再試行してください。"
                self.setupError = self.message
            }
        }
    }
    func cancelLogin() {
        guard let loginTask, !signedIn else { return }
        cancellingLogin = true
        message = "ログインをキャンセルしています。"
        loginTask.cancel()
    }
    func setupBack() {
        guard !busy, let current = setupStep, let previous = SetupFlow.previous(current) else { return }
        setupError = nil; setupStep = previous
    }
    func setupContinueAccount() {
        guard signedIn, !busy else { return }
        if setupAccountReady { setupStep = SetupFlow.afterAccount(ready: true); setupError = nil }
        else { refreshNow() }
    }
    func setupContinueDevice(viewingOnly: Bool = false) {
        guard signedIn, !busy, setupAccountReady else { return }
        setupStep = SetupFlow.afterDevice(linked: linked, hasBattery: battery != nil, viewingOnly: viewingOnly)
        setupError = nil
    }
    func setupContinueNotifications() {
        guard !busy else { return }
        setupError = nil; setupStep = .complete
    }
    func finishSetup() {
        guard var current = session, !busy, !storageBlocked else { return }
        current.setupCompleted = true
        do {
            try save(current); setupStep = nil; setupError = nil
        } catch {
            storageBlocked = true; setupError = "設定を保存できませんでした。Keychainを確認してください。"
        }
    }
    func resumeSetup() {
        guard var current = session, !linked, !busy, !storageBlocked else { return }
        current.setupCompleted = false
        do {
            try save(current); setupError = nil
            setupStep = setupAccountReady ? .device : .account
            if !setupAccountReady { refreshNow() }
        } catch {
            storageBlocked = true; message = "設定を保存できませんでした。Keychainを確認してください。"
        }
    }
    func logout() {
        guard let token = session?.token else { return }
        begin {
            var revoked = true
            do { try await self.api.postVoid("auth/logout", token: token, values: [:]) }
            catch CrossBatError.http(401) { }
            catch { revoked = false }
            try self.clearSession()
            self.message = revoked ? "ログアウトしました。" : "このMacからログアウトしました。サーバー側セッション終了は確認できませんでした。"
        }
    }
    func syncNow() {
        guard canSync else { return }
        begin { try await self.refresh(send: true) }
    }
    func refreshNow() {
        guard signedIn else { return }
        begin { try await self.refresh(send: !self.paused) }
    }
    func tick() {
        battery = Battery.read()
        guard signedIn, !busy, !storageBlocked, nextUpdate.map({ Date() >= $0 }) ?? true else { return }
        let now = Date()
        let due = now.timeIntervalSince(lastSample) >= 900
        let changed = battery != previous
        let canReport = linked && battery != nil && !paused
        if (canReport && (changed || due)) || now.timeIntervalSince(lastRefresh) >= 60 {
            begin { try await self.refresh(send: changed || due) }
        }
    }
    func pause(_ value: Bool) {
        guard var current = session, !busy, !storageBlocked else { return }
        do { current.paused = value; try save(current); message = value ? "同期を一時停止しました。" : "同期を再開しました。" }
        catch { storageBlocked = true; message = error.localizedDescription; return }
        if !value { syncNow() }
    }
    func enroll() {
        guard canEnroll, let token = session?.token else { return }
        let name = enrollName.trimmingCharacters(in: .whitespacesAndNewlines)
        let fields = Array(selection.intersection(supportedFields)).sorted()
        guard !name.isEmpty, name.count <= 64, !fields.isEmpty else { message = "端末名と送信項目を選んでください。"; return }
        begin {
            // A POST may have succeeded even if its response or refresh fails. Recheck before retrying.
            self.setupAccountReady = false
            try await self.api.postVoid("devices", token: token, values: ["name":name,"fields":fields])
            try await self.refresh(send: true)
        }
    }
    func reconnect(_ device: Device) {
        guard device.kind == "macos", !linked, battery != nil, setupAccountReady, let token = session?.token else { return }
        begin {
            self.setupAccountReady = false
            try await self.api.postVoid(API.devicePath(device.id, action: "connect"), token: token, values: [:])
            try await self.refresh(send: true)
        }
    }
    func changeFields() {
        guard let current = session, let id = current.queue.device else { return }
        let fields = Array(selection.intersection(supportedFields)).sorted()
        guard !fields.isEmpty else { message = "送信項目を1つ以上選んでください。"; return }
        begin {
            try await self.api.postVoid(API.devicePath(id, action: "fields"), token: current.token, values: ["fields":fields])
            try await self.refresh(send: true)
        }
    }
    private func refresh(send: Bool) async throws {
        guard var current = session else { return }
        let now = Date(), currentBattery = Battery.read()
        battery = currentBattery
        // Capture before requesting the server, so transient outages do not lose observations.
        current.queue.trim(now: now)
        let capture = send && !current.paused && currentBattery != nil
        var capturedId: String?
        if capture, current.queue.device != nil, let report = currentBattery?.report(fields: current.queue.fields, at: now) {
            current.queue.enqueue(report); capturedId = report.eventId; lastSample = now; previous = currentBattery
        }
        try save(current)
        let me: Account = try await api.get("me", token: current.token)
        email = me.email
        let fields = Set(me.fields ?? []).intersection(supportedFields)
        let changed = current.queue.device != me.device || current.queue.fields != fields
        if changed {
            current.queue.configure(device: me.device, fields: fields)
            if let id = capturedId { current.queue.rows.removeAll { $0.eventId == id } }
            if me.device != nil || current.queue.device != nil { selection = fields.isEmpty ? supportedFields : fields }
            if capture && me.device != nil, let report = currentBattery?.report(fields: fields, at: now) {
                current.queue.enqueue(report); lastSample = now; previous = currentBattery
            }
        }
        try save(current)
        if !current.paused {
            for _ in 0..<10 {
                guard let row = current.queue.rows.first else { break }
                try await api.send(row, token: current.token)
                current.queue.rows.removeFirst(); try save(current)
            }
        }
        let list: [Device] = try await api.get("devices", token: current.token)
        devices = list; lastRefresh = now
        setupAccountReady = true
        if setupStep == .account { setupStep = SetupFlow.afterAccount(ready: true) }
        await pollAlerts()
        let prefix = currentBattery == nil ? "バッテリー非搭載・閲覧専用　" : current.queue.device == nil ? "閲覧中　" : ""
        message = prefix + now.formatted(date: .omitted, time: .shortened) + " 更新" + (queueCount > 0 ? "　未送信 \(queueCount) 件" : "")
    }
    func toggleNotifications(_ enabled: Bool) {
        guard notificationAvailable, var current = session, !busy, !storageBlocked else { return }
        if !enabled {
            do {
                current.alerts.enable(false); try save(current)
                UNUserNotificationCenter.current().removeAllPendingNotificationRequests()
                UNUserNotificationCenter.current().removeAllDeliveredNotifications()
                notificationMessage = "通知を停止しました。"
            } catch { notificationMessage = "通知設定を保存できませんでした。"; storageBlocked = true }
            return
        }
        begin {
            let allowed = try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert,.sound])
            guard allowed else { self.notificationMessage = "macOSの通知設定でCrossBatを許可してください。"; return }
            current.alerts.enable(true); try self.save(current); self.nextAlert = .distantPast
            await self.pollAlerts()
        }
    }
    private func pollAlerts() async {
        guard notificationAvailable, var current = session, current.alerts.enabled, Date() >= nextAlert else { return }
        nextAlert = Date().addingTimeInterval(60)
        let center = UNUserNotificationCenter.current()
        let settings = await center.notificationSettings()
        guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else {
            notificationMessage = "macOSの通知許可を確認してください。"; return
        }
        do {
            let cursor = current.alerts.after == 0 ? "now" : String(current.alerts.after)
            let page: AlertPage = try await api.get("automation-events?after=\(cursor)&channel=macos&v=3", token: current.token)
            guard page.validate(after: current.alerts.after, expectedAccount: current.alerts.account) else { throw CrossBatError.invalidResponse }
            let prior = current
            var seen = Set(current.alerts.seen)
            let fresh = page.events.filter { seen.insert($0.id).inserted }
            current.alerts.account = page.account
            current.alerts.after = page.nextAfter
            current.alerts.seen = Array((current.alerts.seen + fresh.map(\.id)).suffix(256))
            try save(current) // persist before handing notifications to OS
            if !fresh.isEmpty {
                let content = UNMutableNotificationContent()
                content.title = "CrossBat オートメーション"
                content.body = fresh.prefix(3).map(\.message).joined(separator: "\n") + (fresh.count > 3 ? "\nほか \(fresh.count - 3) 件" : "")
                content.sound = .default
                do { try await center.add(UNNotificationRequest(identifier: fresh[0].id, content: content, trigger: nil)) }
                catch { try save(prior); throw error }
            }
            alertFailures = 0
            notificationMessage = "受信中（macOSの通知設定に従います）"
        } catch {
            alertFailures = min(5, alertFailures + 1); nextAlert = Date().addingTimeInterval(retryDelay(alertFailures))
            if let failure = error as? CrossBatError, case .http(let status) = failure, [400, 403, 404].contains(status) {
                notificationMessage = "サーバーのmacOS通知対応をお待ちください。"
            } else if let failure = error as? CrossBatError, case .storage = failure {
                storageBlocked = true
                notificationMessage = "通知設定を保存できませんでした。"
            } else { notificationMessage = "通知の取得に失敗しました。後で再試行します。" }
        }
    }
    func openWeb(_ path: String = "") { if let url = URL(string: API.host + path) { NSWorkspace.shared.open(url) } }
}