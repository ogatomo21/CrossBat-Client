import SwiftUI
import AppKit
import CrossBatCore

struct MainView: View {
    @ObservedObject var model: Model
    @ObservedObject var navigation: Navigation
    @State private var columnVisibility: NavigationSplitViewVisibility = .all

    var body: some View {
        Group {
            if let step = model.setupStep { setupView(step) }
            else { dashboard }
        }.frame(minWidth: 325, minHeight: 400)
    }
    private var dashboard: some View {
        NavigationSplitView(columnVisibility: $columnVisibility) {
            List(selection: Binding<Page?>(
                get: { navigation.page },
                set: { if let page = $0 { navigation.page = page } }
            )) {
                Section("管理") {
                    Label("端末一覧", systemImage: "laptopcomputer.and.iphone").tag(Page.devices)
                    Label("設定", systemImage: "gearshape").tag(Page.settings)
                    Label("更新", systemImage: "arrow.clockwise").tag(Page.updates)
                }
            }
            .listStyle(.sidebar)
            .navigationSplitViewColumnWidth(min: 145, ideal: 174, max: 230)
            .navigationTitle("CrossBat")
        } detail: {
            VStack(spacing: 0) {
                detailHeader
                Divider()
                Group {
                    switch navigation.page {
                    case .devices: devicePage
                    case .settings: settingsPage
                    case .updates: updatesPage
                    }
                }.frame(maxWidth: .infinity, maxHeight: .infinity)
                Divider()
                statusBar
            }
            .background(Color(nsColor: .windowBackgroundColor))
            .navigationTitle(navigation.page.label)
        }
        .navigationSplitViewStyle(.balanced)
    }
    private var detailHeader: some View {
        HStack(alignment: .center, spacing: 12) {
            if columnVisibility == .detailOnly {
                Button { columnVisibility = .all } label: { Image(systemName: "sidebar.left") }
                    .help("サイドバーを表示").accessibilityLabel("サイドバーを表示")
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(navigation.page == .devices ? "端末一覧" : navigation.page.label)
                    .font(.title2.weight(.semibold)).accessibilityAddTraits(.isHeader)
                if navigation.page == .devices {
                    Text(model.signedIn ? "\(model.devices.count) 台" : "ログインが必要です")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            Spacer()
            if navigation.page == .devices && model.signedIn {
                Button { model.refreshNow() } label: { Label("更新", systemImage: "arrow.clockwise") }
                    .disabled(model.busy || model.storageBlocked)
                    .help("端末一覧を更新")
                    .accessibilityLabel("端末一覧を今すぐ更新")
                if model.linked && model.battery != nil {
                    Button { model.syncNow() } label: { Label("同期", systemImage: "arrow.triangle.2.circlepath") }
                        .disabled(!model.canSync)
                        .help("このMacを今すぐ同期")
                }
            }
        }.padding(.horizontal, 20).padding(.vertical, 12)
    }
    private var statusBar: some View {
        HStack(spacing: 8) {
            if model.busy { ProgressView().controlSize(.small).accessibilityLabel("処理中") }
            else if model.storageBlocked { Image(systemName: "exclamationmark.triangle").foregroundStyle(.orange).accessibilityHidden(true) }
            else if model.signedIn { Image(systemName: "checkmark.circle").foregroundStyle(.secondary).accessibilityHidden(true) }
            Text(model.message).font(.caption).foregroundStyle(.secondary)
                .lineLimit(2).frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityLabel(model.message)
        }.padding(.horizontal, 16).padding(.vertical, 9)
    }
    // The setup UI is separate from the dashboard. Existing linked accounts never see it again.
    private func setupView(_ step: SetupStep) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                if let url = Bundle.main.url(forResource: "CrossBat", withExtension: "png"),
                   let artwork = NSImage(contentsOf: url) {
                    Image(nsImage: artwork).resizable().scaledToFit().frame(width: 34, height: 34)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("CrossBat").font(.headline)
                    Text("初期設定").font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 5) {
                    Text(setupProgress(step)).font(.caption).foregroundStyle(.secondary)
                    ProgressView(value: setupProgressValue(step), total: 4).frame(width: 106).accessibilityLabel(setupProgress(step))
                }
            }.padding(18)
            Divider()
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    switch step {
                    case .welcome:
                        setupHeading("バッテリー情報を、ひとつに。", icon: "battery.75")
                        Text("CrossBat でスマートフォンやパソコンのバッテリー残量をまとめて確認できます。")
                            .font(.body).fixedSize(horizontal: false, vertical: true)
                        VStack(alignment: .leading, spacing: 14) {
                            setupFeature("rectangle.3.group", "登録した端末をひとつの画面で確認")
                            setupFeature("arrow.triangle.2.circlepath", "バッテリー搭載Macは自動で情報を同期")
                            setupFeature("bell", "残量通知は必要なときだけオンに")
                        }.padding(.vertical, 6)
                        secondary("Web版と同じGoogleアカウントでログインしてください。外部ブラウザが開きます。")
                        if model.message == "ログインをキャンセルしました。" { secondary(model.message) }
                    case .browser:
                        setupHeading("ブラウザでログイン", icon: "globe")
                        HStack(spacing: 12) {
                            ProgressView().controlSize(.small)
                            Text(model.cancellingLogin ? "キャンセルしています…" : "Googleログインの完了を待っています").font(.headline)
                        }
                        secondary("開いたブラウザでGoogleアカウントを選択し、ログインを完了してください。完了すると自動でここに戻ります。")
                        secondary("ブラウザが開かなかった場合や別のアカウントにしたい場合は、いったんキャンセルしてやり直してください。")
                    case .account:
                        setupHeading("端末情報を確認", icon: "person.crop.circle")
                        if !model.email.isEmpty { Text(model.email).font(.headline).textSelection(.enabled) }
                        if model.busy {
                            HStack { ProgressView().controlSize(.small); Text("端末の登録状況を確認しています…") }
                        } else {
                            secondary(model.setupAccountReady ? "アカウントの確認が完了しました。次へ進んでください。" : "端末の登録状況を確認してから初期設定を進めます。")
                        }
                        Button("別のアカウントでログイン") { model.logout() }
                            .buttonStyle(.link).disabled(model.busy || model.storageBlocked)
                    case .device:
                        if !model.setupAccountReady {
                            setupHeading("登録状況を再確認", icon: "arrow.triangle.2.circlepath")
                            secondary("通信が完了していません。重複登録を防ぐため、現在の登録状況を確認してください。")
                        } else if model.linked {
                            setupHeading("このMacの登録が完了しました", icon: "checkmark.circle")
                            if let device = model.devices.first(where: { $0.id == model.session?.queue.device }) {
                                deviceCard(device)
                            }
                            secondary(model.queueCount > 0 ? "未送信のデータは接続が回復した後に自動で再送します。" : "登録したMacのバッテリー情報を同期できます。")
                            Button("今すぐ同期") { model.syncNow() }.disabled(!model.canSync)
                        } else if model.battery == nil {
                            setupHeading("このMacは閲覧専用です", icon: "desktopcomputer")
                            Text("このMacにバッテリーが見つかりませんでした。").font(.headline)
                            secondary("このMacからバッテリー情報は送信しません。他の登録端末の残量や通知は利用できます。端末を登録する必要はありません。")
                        } else {
                            setupHeading("このMacを登録", icon: "laptopcomputer")
                            if let sample = model.battery { secondary("バッテリーを検出しました。現在の残量：\(sample.level)%") }
                            Text("端末名").font(.headline)
                            TextField("例：MacBook Air", text: $model.enrollName).textFieldStyle(.roundedBorder).disabled(model.busy)
                            Text("送信する情報").font(.headline)
                            GroupBox { fields.frame(maxWidth: .infinity, alignment: .leading).padding(3) }
                            secondary("選んだ項目だけを送信します。設定から後で変更できます。")
                            let existing = model.devices.filter { $0.kind == "macos" }
                            if !existing.isEmpty {
                                Divider()
                                Text("以前に登録したMacに再接続").font(.headline)
                                ForEach(existing) { device in
                                    HStack {
                                        Text(device.name).font(.subheadline)
                                        Spacer()
                                        Button("再接続") { model.reconnect(device) }.disabled(model.busy || model.storageBlocked || !model.setupAccountReady)
                                    }
                                }
                            }
                            Button("今は登録せず閲覧する") { model.setupContinueDevice(viewingOnly: true) }
                                .buttonStyle(.link).disabled(model.busy || model.storageBlocked)
                        }
                    case .notifications:
                        setupHeading("通知の設定（任意）", icon: "bell")
                        Text("端末のバッテリー残量が設定した値を下回ったときなどに通知を受け取れます。").fixedSize(horizontal: false, vertical: true)
                        secondary("通知を有効にする場合だけmacOSの許可画面が開きます。通知条件はWeb版で、受信のオン・オフはアプリの設定で変更できます。")
                        if model.session?.alerts.enabled == true {
                            Label("通知を有効にしています", systemImage: "checkmark.circle").foregroundStyle(.green)
                        } else if model.notificationAvailable {
                            Button("通知を有効にする") { model.toggleNotifications(true) }
                                .buttonStyle(.borderedProminent).controlSize(.large).disabled(model.busy || model.storageBlocked)
                        } else {
                            secondary("通知はCrossBat.appから起動した場合に利用できます。")
                        }
                        secondary(model.notificationMessage)
                        if model.busy { HStack { ProgressView().controlSize(.small); Text("通知の設定を確認しています…") } }
                    case .complete:
                        setupHeading("初期設定が完了しました", icon: "checkmark.circle")
                        secondary(model.linked ? "このMacの同期を開始します。他の端末を追加すると、残量をまとめて確認できます。" : "Web版や他のクライアントで登録した端末の情報をまとめて確認できます。")
                        setupFeature("menubar.rectangle", "ウィンドウを閉じてもメニューバーから再表示できます。")
                        setupFeature("gearshape", "同期や通知は設定からいつでも変更できます。")
                    }
                    if let error = model.setupError {
                        Label(error, systemImage: "exclamationmark.circle").font(.subheadline)
                            .foregroundStyle(.red).fixedSize(horizontal: false, vertical: true)
                    } else if model.storageBlocked {
                        Label("保存済みのログイン情報を読み込めません。Keychainを確認してください。", systemImage: "exclamationmark.circle")
                            .font(.subheadline).foregroundStyle(.red)
                    }
                }.frame(maxWidth: 460, alignment: .leading).padding(26).frame(maxWidth: .infinity)
            }
            Divider()
            HStack {
                if step != .browser && SetupFlow.previous(step) != nil {
                    Button("戻る") { model.setupBack() }.disabled(model.busy || model.storageBlocked)
                }
                Spacer()
                if model.signedIn && step != .complete {
                    Button("初期設定を終了") { model.finishSetup() }.disabled(model.busy || model.storageBlocked)
                        .help("端末一覧を開きます。必要な設定は後で変更できます。")
                }
                setupPrimaryAction(step)
            }.padding(14)
        }.background(Color(nsColor: .windowBackgroundColor))
    }
    // A stable footer keeps the primary action visible even when the form scrolls.
    @ViewBuilder private func setupPrimaryAction(_ step: SetupStep) -> some View {
        switch step {
        case .welcome:
            Button("Googleでログイン") { model.login() }.buttonStyle(.borderedProminent)
                .disabled(model.busy || model.storageBlocked)
        case .browser:
            Button("ログインをキャンセル") { model.cancelLogin() }.disabled(model.cancellingLogin)
        case .account:
            Button(model.setupAccountReady ? "次へ" : "もう一度確認") { model.setupContinueAccount() }
                .buttonStyle(.borderedProminent).disabled(model.busy || model.storageBlocked)
        case .device:
            if !model.setupAccountReady {
                Button("登録状況を確認") { model.refreshNow() }.buttonStyle(.borderedProminent)
                    .disabled(model.busy || model.storageBlocked)
            } else if model.linked || model.battery == nil {
                Button(model.linked ? "次へ" : "閲覧専用で進む") { model.setupContinueDevice() }
                    .buttonStyle(.borderedProminent).disabled(model.busy || model.storageBlocked)
            } else {
                Button("このMacを登録して同期") { model.enroll() }.buttonStyle(.borderedProminent)
                    .disabled(!model.canEnroll)
            }
        case .notifications:
            if model.session?.alerts.enabled == true {
                Button("次へ") { model.setupContinueNotifications() }.buttonStyle(.borderedProminent)
                    .disabled(model.busy || model.storageBlocked)
            } else {
                Button("あとで設定する") { model.setupContinueNotifications() }
                    .disabled(model.busy || model.storageBlocked)
            }
        case .complete:
            Button("端末一覧を開く") { model.finishSetup() }.buttonStyle(.borderedProminent)
                .disabled(model.busy || model.storageBlocked)
        }
    }
    private func setupProgressValue(_ step: SetupStep) -> Double {
        switch step { case .welcome, .browser, .account: return 1; case .device: return 2; case .notifications: return 3; case .complete: return 4 }
    }
    private func setupProgress(_ step: SetupStep) -> String {
        switch step {
        case .welcome, .browser, .account: return "1 / 4  ログイン"
        case .device: return "2 / 4  端末"
        case .notifications: return "3 / 4  通知"
        case .complete: return "4 / 4  完了"
        }
    }
    private func setupHeading(_ text: String, icon: String) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Image(systemName: icon).font(.system(size: 36, weight: .medium))
                .foregroundStyle(Color.accentColor).accessibilityHidden(true)
            Text(text).font(.title2.weight(.semibold)).accessibilityAddTraits(.isHeader)
        }
    }
    private func setupFeature(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: icon).frame(width: 22).foregroundStyle(.secondary).accessibilityHidden(true)
            Text(text).fixedSize(horizontal: false, vertical: true)
        }.font(.subheadline)
    }
    private func title(_ text: String) -> some View {
        Text(text).font(.title2.weight(.semibold)).accessibilityAddTraits(.isHeader)
    }
    private func section(_ text: String) -> some View {
        Text(text).font(.headline).accessibilityAddTraits(.isHeader)
    }
    private func secondary(_ text: String) -> some View {
        Text(text).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
    }
    private var devicePage: some View {
        List {
            if !model.signedIn {
                Section {
                    Text("Web版と同じGoogleアカウントでログインすると、登録した端末を確認できます。")
                        .font(.body).fixedSize(horizontal: false, vertical: true)
                    Button("Googleでログイン") { model.login() }.buttonStyle(.borderedProminent)
                        .disabled(model.busy || model.storageBlocked)
                }
            } else {
                if model.battery == nil {
                    Section {
                        Label("このMacはバッテリー非搭載・閲覧専用です。", systemImage: "desktopcomputer")
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                } else if !model.linked {
                    Section("このMac") {
                        Text("このMacを登録するとバッテリー情報を同期できます。")
                            .font(.subheadline).foregroundStyle(.secondary)
                        Button("このMacの登録を開始") { model.resumeSetup() }
                            .buttonStyle(.borderedProminent).disabled(model.busy || model.storageBlocked)
                    }
                }
                let own = model.devices.filter { $0.id == model.session?.queue.device }
                let others = model.devices.filter { $0.id != model.session?.queue.device }
                if !own.isEmpty {
                    Section("このMac") { ForEach(own) { deviceRow($0) } }
                }
                if !others.isEmpty {
                    Section(own.isEmpty ? "登録端末" : "その他の端末") {
                        ForEach(others) { deviceRow($0) }
                    }
                }
                if model.devices.isEmpty {
                    Section {
                        VStack(alignment: .leading, spacing: 6) {
                            Label("登録された端末はありません", systemImage: "rectangle.3.group")
                                .font(.headline)
                            secondary(model.battery == nil ? "他の端末にCrossBatを設定するか、Web版から端末を追加してください。" : "このMacを登録するか、Web版から端末を追加してください。")
                        }.padding(.vertical, 6)
                    }
                }
                Section {
                    Button { model.openWeb() } label: { Label("Web版で端末を管理", systemImage: "arrow.up.right.square") }
                        .buttonStyle(.link)
                }
            }
        }.listStyle(.inset)
    }
    private func deviceSymbol(_ device: Device) -> String {
        switch device.platform {
        case "macOS": return "laptopcomputer"
        case "Windows": return "desktopcomputer"
        case "Android", "iPhone": return "iphone"
        case "iPad": return "ipad"
        default: return "rectangle.connected.to.line.below"
        }
    }
    private func deviceRow(_ device: Device) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .center, spacing: 12) {
                Image(systemName: deviceSymbol(device))
                    .font(.system(size: 23, weight: .regular))
                    .foregroundStyle(.secondary)
                    .frame(width: 34).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(device.name).font(.headline).lineLimit(2)
                    Text(device.platform + (device.id == model.session?.queue.device ? "  ·  このMac" : ""))
                        .font(.subheadline).foregroundStyle(.secondary)
                    if device.showStatus {
                        Text(["charging":"充電中","discharging":"放電中","full":"満充電","not_charging":"充電停止中"][device.status ?? ""] ?? "状態不明")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
                Spacer(minLength: 6)
                if device.showLevel {
                    VStack(alignment: .trailing, spacing: 5) {
                        Text(device.level.map { "\($0)%" } ?? "—")
                            .font(.system(size: 23, weight: .semibold, design: .default)).monospacedDigit()
                            .accessibilityLabel(device.level.map { "バッテリー残量 \($0) パーセント" } ?? "バッテリー残量不明")
                        if let level = device.level {
                            ProgressView(value: Double(max(0, min(100, level))), total: 100)
                                .frame(width: 92).accessibilityHidden(true)
                        }
                    }
                }
            }
            Text(device.measured.map { Date(timeIntervalSince1970: Double($0) / 1000).formatted(date: .abbreviated, time: .shortened) } ?? "受信待ち")
                .font(.caption).foregroundStyle(.secondary)
            if device.kind == "macos" && !model.linked && model.battery != nil {
                Button("この端末に再接続") { model.reconnect(device) }
                    .disabled(model.busy || model.storageBlocked || !model.setupAccountReady)
            }
        }.padding(.vertical, 6)
    }
    private func deviceCard(_ device: Device) -> some View {
        GroupBox { deviceRow(device) }
    }
    private var fields: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(["level","status","plugged"], id: \.self) { key in
                Toggle(["level":"バッテリー残量","status":"充電状態","plugged":"外部電源"][key] ?? key,
                       isOn: Binding(get: { model.selection.contains(key) }, set: { value in
                           if value { model.selection.insert(key) } else { model.selection.remove(key) }
                       })).toggleStyle(.checkbox)
            }
        }.disabled(model.busy || model.storageBlocked)
    }
    private var settingsPage: some View {
        Form {
            if model.signedIn {
                Section("アカウント") {
                    LabeledContent("Googleアカウント") {
                        Text(model.email.isEmpty ? "ログイン中" : model.email).textSelection(.enabled)
                    }
                    Button("ログアウト") { model.logout() }.disabled(model.busy || model.storageBlocked)
                }
                if model.linked {
                    Section("このMacの同期") {
                        Toggle("バッテリー情報を送信", isOn: Binding(get: { !model.paused }, set: { model.pause(!$0) }))
                            .toggleStyle(.switch).disabled(model.busy || model.storageBlocked)
                        secondary("一時停止中も他の端末の情報を確認できます。")
                        fields
                        Button("送信項目を保存") { model.changeFields() }.disabled(model.busy || model.storageBlocked || model.selection.isEmpty)
                    }
                } else if model.battery != nil {
                    Section("このMac") {
                        Button("このMacの登録を開始") { model.resumeSetup() }.disabled(model.busy || model.storageBlocked)
                    }
                }
                Section("通知") {
                    Toggle("残量通知を受け取る", isOn: Binding(get: { model.session?.alerts.enabled ?? false }, set: { model.toggleNotifications($0) }))
                        .toggleStyle(.switch).disabled(model.busy || model.storageBlocked || !model.notificationAvailable)
                    secondary(model.notificationMessage)
                    Button { model.openWeb("/automations") } label: { Label("Webで通知条件を設定", systemImage: "arrow.up.right.square") }.buttonStyle(.link)
                }
            }
            Section("アプリ") {
                secondary("閉じるとメニューバーから再度開けます。同期を停止するにはアプリを終了してください。")
                Button("アプリを終了") { NSApp.terminate(nil) }
            }
        }
        .formStyle(.grouped)
    }
    private var updatesPage: some View {
        Form {
            Section("CrossBat") {
                LabeledContent("バージョン", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "開発版")
                secondary("最新版はダウンロードページで確認できます。macOS版は自動インストールを行いません。")
                Button { model.openWeb("/download") } label: { Label("ダウンロードページ", systemImage: "arrow.up.right.square") }
                    .buttonStyle(.link)
            }
        }.formStyle(.grouped)
    }
}
