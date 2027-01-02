import XCTest
@testable import CrossBatCore

final class MacOAuthConfigurationTests: XCTestCase {
    func testDedicatedClientIDAndLegacyCompatibility() throws {
        let old = Data(#"{"desktopClientId":"old-desktop"}"#.utf8)
        let current = Data(#"{"desktopClientId":"old-desktop","macosClientId":"dedicated-mac"}"#.utf8)
        let disabled = Data(#"{"desktopClientId":"old-desktop","macosClientId":null}"#.utf8)
        let decoder = JSONDecoder()
        XCTAssertNil(try decoder.decode(Configuration.self, from: old).macosClientId)
        XCTAssertEqual(try decoder.decode(Configuration.self, from: current).macosClientId, "dedicated-mac")
        XCTAssertNil(try decoder.decode(Configuration.self, from: disabled).macosClientId)
    }
}
