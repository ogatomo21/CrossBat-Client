import Foundation
import Security
import CrossBatCore

enum Keychain {
    private static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "net.ogatomo.crossbat.macos",
        kSecAttrAccount as String: "native-session-v1",
        kSecAttrSynchronizable as String: false
    ]
    static func load() throws -> SessionState? {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = result as? Data, data.count <= 128 * 1024 else { throw CrossBatError.storage }
        let state = try jsonDecoder().decode(SessionState.self, from: data)
        guard API.validToken(state.token),
              state.queue.rows.count <= 100, state.alerts.seen.count <= 256, state.alerts.after >= 0 else { throw CrossBatError.storage }
        return state
    }
    static func save(_ state: SessionState) throws {
        guard API.validToken(state.token) else { throw CrossBatError.storage }
        let data = try jsonEncoder().encode(state)
        guard data.count <= 128 * 1024 else { throw CrossBatError.storage }
        let attributes = [kSecValueData as String: data]
        let status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var item = query; item[kSecValueData as String] = data
            guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else { throw CrossBatError.storage }
        } else if status != errSecSuccess { throw CrossBatError.storage }
    }
    static func clear() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw CrossBatError.storage }
    }
}