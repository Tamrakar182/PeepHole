import SwiftData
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
                if let container = try? Storage.trips.get() { TripList().modelContainer(container) }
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

private struct TripList: View {
    @Query(sort: \Trip.start) private var trips: [Trip]

    var body: some View {
        Section("Trips") {
            ForEach(trips) { trip in
                LabeledContent(trip.name, value: trip.start.formatted())
            }
        }
    }
}
