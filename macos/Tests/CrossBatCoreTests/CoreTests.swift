import XCTest
@testable import CrossBatCore

final class CoreTests: XCTestCase {
    func testBatteryValidationAndPrivacy() throws {
        XCTAssertNil(BatterySample(level: -1, plugged: nil, status: "unknown"))
        XCTAssertNil(BatterySample(level: 101, plugged: true, status: "charging"))
        let sample = try XCTUnwrap(BatterySample(level: 64, plugged: true, status: "charging"))
        let row = try XCTUnwrap(sample.report(fields: ["level"], at: Date(timeIntervalSince1970: 1), id: "event"))
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: jsonEncoder().encode(row)) as? [String: Any])
        XCTAssertEqual(json["level"] as? Int, 64)
        XCTAssertNil(json["status"]); XCTAssertNil(json["plugged"])
        XCTAssertEqual(json["eventId"] as? String, "event")
        XCTAssertNil(sample.report(fields: ["unsupported"]))
    }
    func testQueueBoundAndReconfiguration() throws {
        var q = QueueState()
        q.configure(device: "a", fields: ["level", "status"])
        let sample = try XCTUnwrap(BatterySample(level: 64, plugged: true, status: "charging"))
        let date = Date()
        for i in 0..<105 { q.enqueue(try XCTUnwrap(sample.report(fields: q.fields, at: date, id: String(i)))) }
        XCTAssertEqual(q.rows.count, 100); XCTAssertEqual(q.rows.first?.eventId, "5")
        q.configure(device: "a", fields: ["status"]); XCTAssertNil(q.rows[0].level)
        XCTAssertNotNil(q.rows[0].status)
        q.trim(now: date.addingTimeInterval(86401)); XCTAssertTrue(q.rows.isEmpty)
        q.enqueue(try XCTUnwrap(sample.report(fields: q.fields)))
        q.configure(device: "b", fields: ["level"]); XCTAssertTrue(q.rows.isEmpty)
    }
    func testRetryAndPaths() throws {
        XCTAssertEqual(retryDelay(0), 30)
        XCTAssertEqual(retryDelay(90), 900)
        XCTAssertThrowsError(try API.devicePath("../bad", action:"connect"))
        XCTAssertEqual(try API.devicePath("a-b_1", action:"fields"), "devices/a-b_1/fields")
    }
    func testAlertCursor() throws {
        let initial = try jsonDecoder().decode(AlertPage.self, from: Data(#"{"account":"owner","events":[],"nextAfter":10}"#.utf8))
        XCTAssertTrue(initial.validate(after: 0)); XCTAssertFalse(initial.validate(after: 9))
        let page = try jsonDecoder().decode(AlertPage.self, from: Data(#"{"account":"owner","events":[{"id":"a","device":"d","deviceName":"Mac","level":10,"threshold":20,"created":11,"kind":"below"}],"nextAfter":11}"#.utf8))
        XCTAssertTrue(page.validate(after: 10, expectedAccount: "owner")); XCTAssertFalse(page.validate(after: 11))
        XCTAssertFalse(page.validate(after: 10, expectedAccount: "other"))
        XCTAssertEqual(page.events[0].message, "Mac：10%（設定 20%）")
    }
    func testOAuthCallbackAndToken() {
        func request(_ target: String) -> String { "GET \(target) HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n" }
        XCTAssertEqual(OAuthCallback.parse(request: request("/?state=nonce&code=abc%2Fxyz"), state: "nonce"), .code("abc/xyz"))
        XCTAssertEqual(OAuthCallback.parse(request: request("/?state=wrong&code=x"), state: "nonce"), .invalid)
        XCTAssertEqual(OAuthCallback.parse(request: request("/?state=nonce&state=nonce&code=x"), state: "nonce"), .invalid)
        XCTAssertEqual(OAuthCallback.parse(request: request("/?state=nonce&code=x&code=y"), state: "nonce"), .invalid)
        XCTAssertEqual(OAuthCallback.parse(request: request("/?state=nonce&code=x&error=access_denied"), state: "nonce"), .invalid)
        XCTAssertEqual(OAuthCallback.parse(request: request("/?state=nonce&error=access_denied"), state: "nonce"), .denied)
        XCTAssertEqual(OAuthCallback.parse(request: request("/other?state=nonce&code=x"), state: "nonce"), .invalid)
        XCTAssertFalse(API.validToken("bad\r\nInjected"))
        XCTAssertTrue(API.validToken("opaque-123_"))
        XCTAssertFalse(API.validToken(""))
    }
    func testNewLevelFieldDoesNotPoisonQueue() throws {
        var queue = QueueState()
        queue.configure(device: "a", fields: ["status"])
        let sample = try XCTUnwrap(BatterySample(level: 64, plugged: true, status: "charging"))
        queue.enqueue(try XCTUnwrap(sample.report(fields: ["status"])))
        XCTAssertEqual(queue.rows.count, 1)
        queue.configure(device: "a", fields: ["status","level"])
        XCTAssertTrue(queue.rows.isEmpty)
        queue.enqueue(try XCTUnwrap(sample.report(fields: queue.fields)))
        XCTAssertEqual(queue.rows.first?.level, 64)
    }
    func testNullLevelForSampleNotification() throws {
        let page = try jsonDecoder().decode(AlertPage.self, from: Data(#"{"account":"owner","events":[{"id":"sample","device":"test","deviceName":"CrossBat","level":null,"threshold":0,"created":11,"kind":"test"}],"nextAfter":11}"#.utf8))
        XCTAssertTrue(page.validate(after: 10, expectedAccount: "owner"))
        XCTAssertEqual(page.events[0].message, "通知の受信を確認できました。")
    }
}