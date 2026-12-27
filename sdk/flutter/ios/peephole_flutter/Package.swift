// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "peephole_flutter",
    platforms: [.iOS("15.0")],
    products: [.library(name: "peephole-flutter", targets: ["peephole_flutter"])],
    dependencies: [.package(name: "FlutterFramework", path: "../FlutterFramework")],
    targets: [
        .binaryTarget(name: "PeepholeCore", path: "Frameworks/PeepholeCore.xcframework"),
        .target(
            name: "peephole_flutter",
            dependencies: ["PeepholeCore", .product(name: "FlutterFramework", package: "FlutterFramework")]
        ),
    ]
)
