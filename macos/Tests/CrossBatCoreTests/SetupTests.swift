import XCTest
@testable import CrossBatCore

final class SetupTests: XCTestCase {
    func testExistingSessionNeverForcedIntoSetup() throws {
        var old = SessionState(token: "fixture")
        old.queue.configure(device: "device", fields: ["level","plugged"])
        old.paused = true; old.alerts.enable(true)
        let encoded = try JSONEncoder().encode(old)
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
        XCTAssertNil(object["setupCompleted"])
        let decoded = try JSONDecoder().decode(SessionState.self, from: encoded)
        XCTAssertNil(SetupFlow.initial(session: decoded))
        XCTAssertEqual(decoded.queue, old.queue)
        XCTAssertEqual(decoded.alerts, old.alerts)
        XCTAssertTrue(decoded.paused)
        var legacyUnlinked = decoded
        legacyUnlinked.queue.configure(device: nil, fields: [])
        XCTAssertNil(SetupFlow.initial(session: legacyUnlinked))
    }
    func testNewSetupCanResumeAndFinish() throws {
        XCTAssertEqual(SetupFlow.initial(session: nil), .welcome)
        var session = SessionState(token: "fixture")
        session.setupCompleted = false
        let pending = try JSONDecoder().decode(SessionState.self, from: JSONEncoder().encode(session))
        XCTAssertEqual(SetupFlow.initial(session: pending), .account)
        session.queue.configure(device:"new", fields:["level"])
        XCTAssertEqual(SetupFlow.initial(session: session), .account)
        session.setupCompleted = true
        XCTAssertNil(SetupFlow.initial(session: session))
    }
    func testDeviceBranchAndBackNavigation() {
        XCTAssertEqual(SetupFlow.afterAccount(ready: false), .account)
        XCTAssertEqual(SetupFlow.afterAccount(ready: true), .device)
        XCTAssertEqual(SetupFlow.afterDevice(linked: false, hasBattery: true, viewingOnly: false), .device)
        XCTAssertEqual(SetupFlow.afterDevice(linked: true, hasBattery: true, viewingOnly: false), .notifications)
        XCTAssertEqual(SetupFlow.afterDevice(linked: false, hasBattery: false, viewingOnly: false), .notifications)
        XCTAssertEqual(SetupFlow.afterDevice(linked: false, hasBattery: true, viewingOnly: true), .notifications)
        XCTAssertEqual(SetupFlow.previous(.browser), .welcome)
        XCTAssertEqual(SetupFlow.previous(.device), .account)
        XCTAssertEqual(SetupFlow.previous(.notifications), .device)
        XCTAssertEqual(SetupFlow.previous(.complete), .notifications)
        XCTAssertNil(SetupFlow.previous(.welcome))
    }
}