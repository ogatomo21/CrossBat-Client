import AppKit
import Foundation
import Network
import Security
import CryptoKit
import CrossBatCore

private func base64url(_ data: Data) -> String {
    data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
}
private func random(_ count: Int) throws -> String {
    var bytes = Data(count: count)
    let status = bytes.withUnsafeMutableBytes { SecRandomCopyBytes(kSecRandomDefault, count, $0.baseAddress!) }
    guard status == errSecSuccess else { throw CrossBatError.invalidLogin }
    return base64url(bytes)
}

private final class Loopback {
    private let queue = DispatchQueue(label: "net.ogatomo.crossbat.oauth")
    private var listener: NWListener?
    private var clients: [ObjectIdentifier: NWConnection] = [:]
    private var result: CheckedContinuation<(String, UInt16), Error>?
    private let state: String
    private var accepted = false
    private var cancelled = false
    init(state: String) { self.state = state }
    func receive(makeURL: @escaping (UInt16) -> URL?) async throws -> (String, UInt16) {
        try await withTaskCancellationHandler(operation: {
        try await withCheckedThrowingContinuation { continuation in
            queue.async {
                if self.cancelled { continuation.resume(throwing: CancellationError()); return }
                self.result = continuation
                do {
                    let params = NWParameters.tcp
                    guard let address = IPv4Address("127.0.0.1") else { throw CrossBatError.invalidLogin }
                    let local = NWEndpoint.Host.ipv4(address)
                    params.requiredLocalEndpoint = .hostPort(host: local, port: .any)
                    let listener = try NWListener(using: params)
                    self.listener = listener
                    listener.stateUpdateHandler = { [weak self] status in
                        guard let self = self else { return }
                        switch status {
                        case .ready:
                            guard let port = listener.port?.rawValue, let url = makeURL(port) else {
                                self.finish(.failure(CrossBatError.invalidLogin)); return
                            }
                            DispatchQueue.main.async {
                                guard self.queue.sync(execute: { !self.cancelled && self.result != nil }) else { return }
                                if !NSWorkspace.shared.open(url) {
                                    self.queue.async { self.finish(.failure(CrossBatError.invalidLogin)) }
                                }
                            }
                        case .failed(let error): self.finish(.failure(error))
                        default: break
                        }
                    }
                    listener.newConnectionHandler = { [weak self] connection in
                        guard let self = self, !self.accepted, self.clients.count < 8,
                              case let .hostPort(peer, _) = connection.endpoint, peer == local else { connection.cancel(); return }
                        let id = ObjectIdentifier(connection)
                        self.clients[id] = connection
                        connection.start(queue: self.queue)
                        self.read(connection, data: Data())
                        self.queue.asyncAfter(deadline: .now() + 10) {
                            if let pending = self.clients.removeValue(forKey: id) { pending.cancel() }
                        }
                    }
                    listener.start(queue: self.queue)
                    self.queue.asyncAfter(deadline: .now() + 180) { self.finish(.failure(CrossBatError.invalidLogin)) }
                } catch { self.finish(.failure(error)) }
            }
        }
        }, onCancel: {
            self.queue.async {
                self.cancelled = true
                self.finish(.failure(CancellationError()))
            }
        })
    }
    private func read(_ connection: NWConnection, data: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 8192) { [weak self] bytes, _, complete, error in
            guard let self = self, self.result != nil else { connection.cancel(); return }
            var total = data; if let bytes = bytes { total.append(bytes) }
            guard total.count <= 8192, error == nil else { self.reject(connection); return }
            if let text = String(data: total, encoding: .utf8), text.contains("\r\n\r\n") {
                guard !self.accepted, let port = self.listener?.port?.rawValue else { self.reject(connection); return }
                switch OAuthCallback.parse(request: text, state: self.state) {
                case .invalid: self.reject(connection)
                case .denied:
                    self.accepted = true
                    self.reply(connection, status: "200 OK", body: "Login cancelled. Return to CrossBat.") {
                        self.finish(.failure(CrossBatError.invalidLogin))
                    }
                case .code(let code):
                    self.accepted = true
                    self.reply(connection, status: "200 OK", body: "Return to CrossBat.") {
                        self.finish(.success((code, port)))
                    }
                }
            } else if complete { self.reject(connection) }
            else { self.read(connection, data: total) }
        }
    }
    private func reject(_ connection: NWConnection) {
        reply(connection, status: "400 Bad Request", body: "Invalid login response.") {}
    }
    private func reply(_ connection: NWConnection, status: String, body: String, completion: @escaping () -> Void) {
        let response = "HTTP/1.1 \(status)\r\nConnection: close\r\nContent-Type: text/plain; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: \(body.utf8.count)\r\n\r\n\(body)"
        connection.send(content: Data(response.utf8), completion: .contentProcessed { _ in
            self.clients.removeValue(forKey: ObjectIdentifier(connection))
            connection.cancel(); completion()
        })
    }
    private func finish(_ value: Result<(String, UInt16), Error>) {
        guard let result = result else { return }
        self.result = nil
        listener?.stateUpdateHandler = nil; listener?.newConnectionHandler = nil
        listener?.cancel(); listener = nil
        clients.values.forEach { $0.cancel() }; clients.removeAll()
        result.resume(with: value)
    }
}

enum OAuth {
    static func login(api: API) async throws -> String {
        try Task.checkCancellation()
        let config: Configuration = try await api.get("config")
        guard let id = config.macosClientId, !id.isEmpty, id.utf8.count <= 512 else { throw CrossBatError.invalidLogin }
        let nonce: AuthChallenge = try await api.post("auth/challenge", values: [:])
        guard !nonce.nonce.isEmpty, nonce.nonce.utf8.count <= 512 else { throw CrossBatError.invalidLogin }
        try Task.checkCancellation()
        let state = try random(24), verifier = try random(32)
        let challenge = base64url(Data(SHA256.hash(data: Data(verifier.utf8))))
        let loopback = Loopback(state: state)
        let (code, port) = try await loopback.receive { port in
            var url = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
            url.queryItems = [
                .init(name: "response_type", value: "code"), .init(name: "client_id", value: id),
                .init(name: "redirect_uri", value: "http://127.0.0.1:\(port)/"),
                .init(name: "scope", value: "openid email"), .init(name: "nonce", value: nonce.nonce),
                .init(name: "state", value: state), .init(name: "code_challenge", value: challenge),
                .init(name: "code_challenge_method", value: "S256")
            ]
            return url.url
        }
        try Task.checkCancellation()
        do {
            let response: AuthToken = try await api.post("auth/google/macos", values: ["code":code,"port":Int(port),"verifier":verifier,"nonce":nonce.nonce])
            try Task.checkCancellation()
            guard API.validToken(response.token) else { throw CrossBatError.invalidResponse }
            return response.token
        } catch CrossBatError.http(400) {
            throw CrossBatError.unsupported // never impersonate the Windows client
        }
    }
}