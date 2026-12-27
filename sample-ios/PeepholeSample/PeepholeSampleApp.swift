import Peephole
import SwiftUI

@main
struct PeepholeSampleApp: App {
    init() {
        Peephole.start()
    }

    var body: some Scene {
        WindowGroup { ContentView() }
    }
}
