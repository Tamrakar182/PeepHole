import SwiftUI

struct ContentView: View {
    @State private var log: [String] = []

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(Demo.all, id: \.name) { demo in
                        Button(demo.name) { Task { await run(demo) } }
                    }
                }
                Section("What the app received") {
                    ForEach(Array(log.enumerated()), id: \.offset) { Text($0.element).font(.footnote.monospaced()) }
                }
            }
            .navigationTitle("Peephole Sample")
        }
        .task {
            guard ProcessInfo.processInfo.arguments.contains("--autorun") else { return }
            for demo in Demo.all { await run(demo) }
            print("DEMOS DONE")
        }
    }

    private func run(_ demo: Demo) async {
        let result: String
        do { result = try await demo.run() } catch { result = "failed: \(error.localizedDescription)" }
        print("\(demo.name): \(result)")
        log.insert("\(demo.name): \(result)", at: 0)
    }
}
