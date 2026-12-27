// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "Peephole",
    platforms: [.iOS(.v15)],
    products: [.library(name: "Peephole", targets: ["Peephole"])],
    targets: [
        .binaryTarget(name: "PeepholeCore", path: "sdk/ios/Frameworks/PeepholeCore.xcframework"),
        .target(name: "Peephole", dependencies: ["PeepholeCore"], path: "sdk/ios/Sources/Peephole"),
    ]
)
