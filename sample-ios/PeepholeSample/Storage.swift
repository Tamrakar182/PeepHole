import Foundation
import SQLite3
import SwiftData

@Model
final class Trip {
    var name: String
    var start: Date
    @Relationship(deleteRule: .cascade) var stops: [Stop] = []

    init(name: String, start: Date) {
        self.name = name
        self.start = start
    }
}

@Model
final class Stop {
    var place: String

    init(place: String) { self.place = place }
}

enum Storage {
    private static let trips = Result { try ModelContainer(for: Trip.self) }

    @MainActor
    static func addTrip() throws -> String {
        let context = try trips.get().mainContext
        let trip = Trip(name: "Annapurna", start: .now)
        context.insert(trip)
        trip.stops = [Stop(place: "Pokhara"), Stop(place: "Ghandruk")]
        try context.save()
        return "\(try context.fetchCount(FetchDescriptor<Trip>())) trips"
    }

    static func addNote() throws -> String {
        let file = URL.documentsDirectory.appending(path: "notes.db")
        var db: OpaquePointer?
        defer { sqlite3_close(db) }
        let sql = "CREATE TABLE IF NOT EXISTS notes (id INTEGER PRIMARY KEY, text TEXT NOT NULL); INSERT INTO notes (text) VALUES ('Buy maps')"
        guard sqlite3_open(file.path, &db) == SQLITE_OK, sqlite3_exec(db, sql, nil, nil, nil) == SQLITE_OK else {
            throw CocoaError(.fileWriteUnknown)
        }
        return "note \(sqlite3_last_insert_rowid(db))"
    }
}
