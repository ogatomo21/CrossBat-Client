import SwiftUI
import AppKit
import CrossBatCore

struct MainView: View {
    @ObservedObject var model: Model
    @ObservedObject var navigation: Navigation
    @State private var expanded = false

    var body: some View {
        HStack(spacing: 0) {
            sidebar
            Divider()
            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        switch navigation.page {
                        case .devices: devicePage
                        case .settings: settingsPage
                        case .updates: updatesPage
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(16)
                }
                Divider()
                HStack(spacing: 8) {
                    if model.busy { ProgressView().controlSize(.small).accessibilityLabel("処理中") }
                    Text(model.message).font(.caption).foregroundStyle(.secondary)
                        .lineLimit(3).frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityLabel(model.message)
                }.padding(10)
            }.frame(maxWidth: .infinity, maxHeight: .infinity)
        }.frame(minWidth: 325, minHeight: 400)
    }
    private var sidebar: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button { expanded.toggle() } label: {
                HStack {
                    Image(systemName: "line.3.horizontal").frame(width: 26)
                    if expanded { Text("メニュー") }
                }.frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
            }.buttonStyle(.plain).help(expanded ? "メニューを閉じる" : "メニューを展開")
                .accessibilityLabel(expanded ? "メニューを閉じる" : "メニューを展開")
            nav(.devices)
            Spacer(minLength: 8)
            nav(.updates); nav(.settings)
        }.padding(6).frame(width: expanded ? 156 : 48).background(.regularMaterial)
    }
    private func nav(_ page: Page) -> some View {
        let active = navigation.page == page
        return Button {
            navigation.page = page; expanded = false
        } label: {
            HStack(spacing: 6) {
                RoundedRectangle(cornerRadius: 2).fill(active ? Color.accentColor : .clear).frame(width: 3, height: 20)
                Image(systemName: page.icon).frame(width: 20)
                if expanded { Text(page.label).lineLimit(1) }
            }.frame(maxWidth: .infinity, minHeight: 34, alignment: .leading)
                .background(active ? Color.accentColor.opacity(0.13) : Color.clear, in: RoundedRectangle(cornerRadius: 6))
        }.buttonStyle(.plain).help(page.label).accessibilityLabel(page.label)
            .accessibilityAddTraits(active ? .isSelected : [])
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
    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 9, content: content)
            .padding(12).frame(maxWidth: .infinity, alignment: .leading)
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 8))
            .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Color.secondary.opacity(0.2)))
    }
    private var devicePage: some View {
        Group {
            if !model.signedIn {
                title("バッテリーをまとめて確認")
                secondary("Web版と同じGoogleアカウントでログインすると、登録した端末を確認できます。")
                Button("Googleでログイン") { model.login() }.buttonStyle(.borderedProminent).disabled(model.busy || model.storageBlocked)
            } else {
                HStack {
                    VStack(alignment: .leading, spacing: 3) {
                        title("端末一覧")
                        secondary("\(model.devices.count) 台")
                    }
                    Spacer()
                    Button("更新") { model.refreshNow() }.disabled(model.busy || model.storageBlocked)
                        .accessibilityLabel("端末一覧を今すぐ更新")
                }
                if model.battery == nil { secondary("このMacはバッテリー非搭載・閲覧専用です。") }
                if !model.linked && model.battery != nil {
                    card {
                        section("このMacを登録")
                        TextField("端末名", text: $model.enrollName)
                        secondary("送信する項目を1つ以上選択")
                        fields
                        Button("このMacを登録して同期") { model.enroll() }
                            .buttonStyle(.borderedProminent).disabled(model.busy || model.storageBlocked || model.selection.isEmpty)
                    }
                }
                if model.devices.isEmpty {
                    card {
                        section("登録された端末はありません")
                        secondary("このMacを登録するか、Web版から端末を追加してください。")
                    }
                }
                ForEach(model.devices) { device in deviceCard(device) }
                Button("Web版で端末を管理") { model.openWeb() }.buttonStyle(.link)
            }
        }
    }
    private func deviceCard(_ device: Device) -> some View {
        card {
            HStack(alignment: .center) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(device.name).font(.headline).fixedSize(horizontal: false, vertical: true)
                    secondary(device.platform + (device.id == model.session?.queue.device ? "  ·  このMac" : ""))
                }
                Spacer()
                if device.showLevel {
                    Text(device.level.map { "\($0)%" } ?? "—").font(.system(size: 28, weight: .semibold, design: .default))
                        .accessibilityLabel(device.level.map { "バッテリー残量 \($0) パーセント" } ?? "バッテリー残量不明")
                }
            }
            if device.showLevel, let level = device.level {
                ProgressView(value: Double(max(0, min(100, level))), total: 100).accessibilityHidden(true)
            }
            if device.showStatus {
                Text(["charging":"充電中","discharging":"放電中","full":"満充電","not_charging":"充電停止中"][device.status ?? ""] ?? "状態不明")
                    .font(.subheadline)
            }
            secondary(device.measured.map { Date(timeIntervalSince1970: Double($0) / 1000).formatted(date: .abbreviated, time: .shortened) } ?? "受信待ち")
            if device.kind == "macos" && !model.linked && model.battery != nil {
                Button("この端末に再接続") { model.reconnect(device) }.disabled(model.busy || model.storageBlocked)
            }
        }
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
        Group {
            title("設定")
            if model.signedIn {
                card {
                    section("アカウント")
                    Text(model.email.isEmpty ? "ログイン中" : model.email).textSelection(.enabled)
                    Button("ログアウト") { model.logout() }.disabled(model.busy || model.storageBlocked)
                }
                if model.linked {
                    card {
                        section("このMacの同期")
                        Toggle("バッテリー情報を送信", isOn: Binding(get: { !model.paused }, set: { model.pause(!$0) }))
                            .toggleStyle(.switch).disabled(model.busy || model.storageBlocked)
                        secondary("一時停止中も他の端末の情報を確認できます。")
                        fields
                        Button("送信項目を保存") { model.changeFields() }.disabled(model.busy || model.storageBlocked || model.selection.isEmpty)
                    }
                }
                card {
                    section("通知")
                    Toggle("残量通知を受け取る", isOn: Binding(get: { model.session?.alerts.enabled ?? false }, set: { model.toggleNotifications($0) }))
                        .toggleStyle(.switch).disabled(model.busy || model.storageBlocked || !model.notificationAvailable)
                    secondary(model.notificationMessage)
                    Button("Webで通知条件を設定") { model.openWeb("/automations") }.buttonStyle(.link)
                }
            }
            card {
                section("アプリ")
                secondary("閉じるとメニューバーから再度開けます。同期を停止するにはアプリを終了してください。")
                Button("アプリを終了") { NSApp.terminate(nil) }
            }
        }
    }
    private var updatesPage: some View {
        Group {
            title("更新")
            card {
                section("CrossBat")
                secondary("バージョン " + (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "開発版"))
                secondary("最新版はダウンロードページで確認できます。macOS版は自動インストールを行いません。")
                Button("ダウンロードページ") { model.openWeb("/download") }.buttonStyle(.link)
            }
        }
    }
}