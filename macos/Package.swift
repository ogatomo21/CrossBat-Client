// swift-tools-version: 5.9
import PackageDescription
let package = Package(
    name: "CrossBat",
    platforms: [.macOS(.v13)],
    products: [.executable(name: "CrossBatMac", targets: ["CrossBatMac"])],
    targets: [
        .target(name: "CrossBatCore"),
        .executableTarget(name: "CrossBatMac", dependencies: ["CrossBatCore"]),
        .testTarget(name: "CrossBatCoreTests", dependencies: ["CrossBatCore"])
    ]
)