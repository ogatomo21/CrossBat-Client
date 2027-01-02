import Foundation

public let supportedFields: Set<String> = ["level", "status", "plugged"]

public struct BatterySample: Equatable, Sendable {
    public let level: Int
    public let plugged: Bool?
    public let status: String
    public init?(level: Int, plugged: Bool?, status: String) {
        guard (0...100).contains(level), ["charging","discharging","full","not_charging","unknown"].contains(status) else { return nil }
        self.level = level; self.plugged = plugged; self.status = status
    }
    public func report(fields: Set<String>, at date: Date = Date(), id: String = UUID().uuidString) -> BatteryReport? {
        guard !fields.intersection(supportedFields).isEmpty else { return nil }
        return BatteryReport(eventId: id, measuredAt: date, level: fields.contains("level") ? level : nil,
                             status: fields.contains("status") ? status : nil,
                             plugged: fields.contains("plugged") ? plugged : nil)
    }
}

public struct BatteryReport: Codable, Equatable, Sendable {
    public var eventId: String
    public var measuredAt: Date
    public var level: Int?
    public var status: String?
    public var plugged: Bool?
    public func restricted(to fields: Set<String>) -> Self? {
        guard !eventId.isEmpty, eventId.utf8.count <= 128, !eventId.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) }),
              level.map({ (0...100).contains($0) }) ?? true,
              status.map({ ["charging","discharging","full","not_charging","unknown"].contains($0) }) ?? true else { return nil }
        // The server requires a level key when level becomes enabled. Never invent a value for older rows.
        if fields.contains("level") && level == nil { return nil }
        var row = self
        if !fields.contains("level") { row.level = nil }
        if !fields.contains("status") { row.status = nil }
        if !fields.contains("plugged") { row.plugged = nil }
        return row.level == nil && row.status == nil && row.plugged == nil ? nil : row
    }
}

public struct QueueState: Codable, Equatable {
    public var device: String?
    public var fields: Set<String> = []
    public var rows: [BatteryReport] = []
    public init() {}
    public mutating func configure(device: String?, fields: Set<String>) {
        let allowed = fields.intersection(supportedFields)
        if self.device != device { rows = [] }
        else { rows = rows.compactMap { $0.restricted(to: allowed) } }
        self.device = device
        self.fields = allowed
    }
    public mutating func trim(now: Date) {
        rows = rows.filter { $0.measuredAt > now.addingTimeInterval(-86400) && $0.measuredAt <= now.addingTimeInterval(60) }
            .compactMap { $0.restricted(to: fields) }
    }
    public mutating func enqueue(_ report: BatteryReport) {
        guard device != nil, let row = report.restricted(to: fields) else { return }
        rows = Array(rows.suffix(99)); rows.append(row)
    }
}

public struct AlertState: Codable, Equatable {
    public var enabled = false
    public var after: Int64 = 0
    public var account: String?
    public var seen: [String] = []
    public init() {}
    public mutating func enable(_ enabled: Bool) { self.enabled = enabled; after = 0; account = nil; seen = [] }
}

public struct SessionState: Codable, Equatable {
    public var token: String
    // nil is a legacy session: never force it through onboarding.
    public var setupCompleted: Bool? = nil
    public var paused = false
    public var queue = QueueState()
    public var alerts = AlertState()
    public init(token: String) { self.token = token }
}

public struct DeviceInfo: Codable { public let platform: String? }
public struct Device: Codable, Identifiable {
    public let id: String
    public let name: String
    public let kind: String
    public let level: Int?
    public let status: String?
    public let measured: Int64?
    public let fields: [String]?
    public let deviceInfo: DeviceInfo?
    public var showLevel: Bool { fields?.contains("level") ?? true }
    public var showStatus: Bool { fields?.contains("status") ?? true }
    public var platform: String {
        switch kind {
        case "macos": return "macOS"
        case "windows": return "Windows"
        case "android": return "Android"
        case "webhook":
            switch deviceInfo?.platform {
            case "iphone","ios": return "iPhone"
            case "ipad","ipados": return "iPad"
            case "apple": return "Apple"
            case "macos": return "macOS"
            default: return "Webhook"
            }
        default: return "その他"
        }
    }
}
public struct Account: Codable {
    public let email: String
    public let device: String?
    public let fields: [String]?
}
public struct Configuration: Codable { public let desktopClientId: String?; public let macosClientId: String? }
public struct AuthChallenge: Codable { public let nonce: String }
public struct AuthToken: Codable { public let token: String }
public struct AlertEvent: Codable, Identifiable {
    public let id: String
    public let device: String
    public let deviceName: String
    public let level: Int?
    public let threshold: Int
    public let created: Int64
    public let kind: String
    public var valid: Bool {
        let level = self.level ?? -1
        guard !id.isEmpty, id.count <= 128, !device.isEmpty, device.count <= 128,
              !id.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) }),
              !device.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) }),
              !deviceName.isEmpty, deviceName.count <= 256, (-1...100).contains(level), (0...100).contains(threshold) else { return false }
        switch kind {
        case "low": return level >= 0 && threshold >= 1 && level <= threshold
        case "below": return level >= 0 && threshold >= 1 && level < threshold
        case "above": return level > threshold
        case "full", "connected", "disconnected": return threshold >= 1
        case "test": return device == "test" && level == -1 && threshold == 0
        default: return false
        }
    }
    public var message: String {
        let safe = deviceName.unicodeScalars.filter { scalar in
            !CharacterSet.controlCharacters.contains(scalar) && !CharacterSet.newlines.contains(scalar) &&
            scalar.properties.generalCategory != .format
        }.prefix(40).map { String($0) }.joined()
        switch kind {
        case "test": return "通知の受信を確認できました。"
        case "full": return "\(safe)：満充電になりました"
        case "connected": return "\(safe)：充電器に接続されました"
        case "disconnected": return "\(safe)：充電器から取り外されました"
        default: return "\(safe)：\(level ?? -1)%（設定 \(threshold)%）"
        }
    }
}
public struct AlertPage: Codable {
    public let account: String
    public let events: [AlertEvent]
    public let nextAfter: Int64
    public func validate(after: Int64, expectedAccount: String? = nil) -> Bool {
        guard !account.isEmpty, account.utf8.count <= 128,
              expectedAccount == nil || account == expectedAccount,
              events.count <= 100 else { return false }
        if after == 0 { return events.isEmpty && nextAfter > 0 }
        var cursor = after
        for item in events {
            guard item.valid, item.created > cursor else { return false }
            cursor = item.created
        }
        return nextAfter == cursor
    }
}
public func retryDelay(_ failures: Int) -> TimeInterval {
    min(900, 30 * pow(2, Double(max(0, min(failures, 5)))))
}
public func jsonEncoder() -> JSONEncoder {
    let encoder = JSONEncoder(); encoder.dateEncodingStrategy = .iso8601; return encoder
}
public func jsonDecoder() -> JSONDecoder {
    let decoder = JSONDecoder(); decoder.dateDecodingStrategy = .iso8601; return decoder
}