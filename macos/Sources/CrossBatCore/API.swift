import Foundation

public enum CrossBatError: Error, LocalizedError {
    case invalidResponse, unsupported, http(Int), invalidLogin, noBattery, storage
    public var errorDescription: String? {
        switch self {
        case .invalidResponse: return "サーバーからの応答を確認できませんでした。"
        case .unsupported: return "macOS クライアントにサーバーがまだ対応していません。"
        case .http(let status): return "通信に失敗しました（HTTP \(status)）。"
        case .invalidLogin: return "ログインを完了できませんでした。"
        case .noBattery: return "バッテリーを搭載していないため、このMacは閲覧専用です。"
        case .storage: return "Keychainの保存情報を確認できませんでした。"
        }
    }
}

private final class NoRedirect : NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

public final class API {
    public static let host = "https://crossbat.ogatomo.net"
    private let session: URLSession
    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 18
        config.timeoutIntervalForResource = 25
        config.httpShouldSetCookies = false
        config.urlCache = nil
        session = URLSession(configuration: config, delegate: NoRedirect(), delegateQueue: nil)
    }
    public static func validToken(_ token: String) -> Bool {
        !token.isEmpty && token.utf8.count <= 8192 && token.utf8.allSatisfy { (33...126).contains($0) }
    }
    private func response(path: String, token: String?, body: Data?) async throws -> Data {
        guard let url = URL(string: Self.host + "/api/v1/" + path), url.scheme == "https",
              url.host == "crossbat.ogatomo.net", url.user == nil else { throw CrossBatError.invalidResponse }
        var request = URLRequest(url: url)
        request.httpMethod = body == nil ? "GET" : "POST"
        request.setValue("1", forHTTPHeaderField: "X-CrossBat")
        if let token = token {
            guard Self.validToken(token) else { throw CrossBatError.invalidResponse }
            request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        }
        if let body = body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let (bytes, rawResponse) = try await session.bytes(for: request)
        let limit = 2 * 1024 * 1024
        guard let response = rawResponse as? HTTPURLResponse, response.url?.scheme == "https",
              response.url?.host == "crossbat.ogatomo.net" else { throw CrossBatError.invalidResponse }
        guard (200..<300).contains(response.statusCode) else { throw CrossBatError.http(response.statusCode) }
        guard response.expectedContentLength <= Int64(limit) else { throw CrossBatError.invalidResponse }
        var data = Data()
        if response.expectedContentLength > 0 { data.reserveCapacity(Int(response.expectedContentLength)) }
        for try await byte in bytes {
            guard data.count < limit else { throw CrossBatError.invalidResponse }
            data.append(byte)
        }
        return data
    }
    public func get<T: Decodable>(_ path: String, token: String? = nil) async throws -> T {
        try jsonDecoder().decode(T.self, from: await response(path: path, token: token, body: nil))
    }
    public func post<T: Decodable>(_ path: String, token: String? = nil, values: [String: Any]) async throws -> T {
        let data = try JSONSerialization.data(withJSONObject: values)
        return try jsonDecoder().decode(T.self, from: await response(path: path, token: token, body: data))
    }
    public func postVoid(_ path: String, token: String, values: [String: Any]) async throws {
        let data = try JSONSerialization.data(withJSONObject: values)
        _ = try await response(path: path, token: token, body: data)
    }
    public func send(_ report: BatteryReport, token: String) async throws {
        _ = try await response(path: "reports", token: token, body: try jsonEncoder().encode(report))
    }
    public static func devicePath(_ id: String, action: String) throws -> String {
        guard !id.isEmpty, id.count <= 128, id.unicodeScalars.allSatisfy({
            CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_").contains($0)
        }), ["connect", "fields"].contains(action) else { throw CrossBatError.invalidResponse }
        return "devices/\(id)/\(action)"
    }
}