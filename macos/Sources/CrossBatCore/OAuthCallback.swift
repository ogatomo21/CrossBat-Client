import Foundation

public enum OAuthCallback: Equatable {
    case code(String), denied, invalid

    public static func parse(request: String, state: String) -> Self {
        guard request.utf8.count <= 8192, request.contains("\r\n\r\n") else { return .invalid }
        let first = request.components(separatedBy: "\r\n").first?.split(separator: " ", omittingEmptySubsequences: false) ?? []
        guard first.count == 3, first[0] == "GET", first[1].hasPrefix("/?"),
              first[2] == "HTTP/1.1" || first[2] == "HTTP/1.0",
              let parsed = URLComponents(string: "http://127.0.0.1" + String(first[1])),
              parsed.scheme == "http", parsed.host == "127.0.0.1", parsed.path == "/",
              parsed.user == nil, parsed.password == nil, parsed.fragment == nil,
              let query = parsed.queryItems,
              query.filter({ $0.name == "state" }).count == 1,
              query.first(where: { $0.name == "state" })?.value == state else { return .invalid }
        let codes = query.filter { $0.name == "code" }
        let errors = query.filter { $0.name == "error" }
        if codes.isEmpty, errors.count == 1, let reason = errors[0].value, !reason.isEmpty { return .denied }
        guard errors.isEmpty, codes.count == 1, let code = codes[0].value,
              !code.isEmpty, code.utf8.count <= 4096,
              !code.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) }) else { return .invalid }
        return .code(code)
    }
}