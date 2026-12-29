// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "Peephole",
    platforms: [.iOS(.v15)],
    products: [.library(name: "Peephole", targets: ["Peephole"])],
    targets: [
        .binaryTarget(
            name: "PeepholeCore",
            url: "https://github.com/Tamrakar182/PeepHole/releases/download/v0.4.0/PeepholeCore.xcframework.zip",
            checksum: "f1ce92c79248e39d73d2fc32bbce81290de0f37ddd9ab6ee0fc0118569f62ebf"
        ),
        .target(name: "Peephole", dependencies: ["PeepholeCore"], path: "sdk/ios/Sources/Peephole"),
    ]
)
