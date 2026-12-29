import Foundation

struct Demo {
    let name: String
    let run: () async throws -> String

    static let all = [
        Demo(name: "Save with SwiftData") { try await Storage.addTrip() },
        Demo(name: "Save with SQLite") { try Storage.addNote() },
        Demo(name: "GET, shared session") {
            let (data, response) = try await URLSession.shared.data(from: URL(string: "https://jsonplaceholder.typicode.com/posts/1")!)
            return "\(status(response)), \(data.count) bytes"
        },
        Demo(name: "POST JSON, own session") {
            var request = URLRequest(url: URL(string: "https://jsonplaceholder.typicode.com/posts")!)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("Bearer secret", forHTTPHeaderField: "Authorization")
            request.httpBody = Data(#"{"title":"from iOS"}"#.utf8)
            let (data, response) = try await URLSession(configuration: .ephemeral).data(for: request)
            return "\(status(response)), \(String(decoding: data, as: UTF8.self).filter { !$0.isWhitespace })"
        },
        Demo(name: "Upload task") {
            var request = URLRequest(url: URL(string: "https://jsonplaceholder.typicode.com/posts")!)
            request.httpMethod = "POST"
            let (_, response) = try await URLSession(configuration: .default).upload(for: request, from: Data("uploaded text".utf8))
            return "\(status(response))"
        },
        Demo(name: "GraphQL") {
            var request = URLRequest(url: URL(string: "https://countries.trevorblades.com/graphql")!)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = Data(#"{"operationName":"Nepal","query":"query Nepal { country(code: \"NP\") { name capital } }"}"#.utf8)
            let (data, response) = try await URLSession.shared.data(for: request)
            return "\(status(response)), \(String(decoding: data, as: UTF8.self))"
        },
        Demo(name: "Redirect") {
            let (_, response) = try await URLSession.shared.data(from: URL(string: "https://google.com/")!)
            return "\(status(response)) from \(response.url?.absoluteString ?? "?")"
        },
        Demo(name: "Unknown host") {
            _ = try await URLSession.shared.data(from: URL(string: "https://nope.invalid/")!)
            return "unexpected success"
        },
        Demo(name: "Cancelled") {
            let call = Task { try await URLSession.shared.data(from: URL(string: "https://jsonplaceholder.typicode.com/photos")!) }
            try await Task.sleep(nanoseconds: 20_000_000)
            call.cancel()
            _ = try await call.value
            return "finished before it was cancelled"
        },
        Demo(name: "Streamed upload") {
            var request = URLRequest(url: URL(string: "https://jsonplaceholder.typicode.com/posts")!)
            request.httpMethod = "POST"
            request.httpBodyStream = InputStream(data: Data(repeating: 65, count: 100_000))
            let (_, response) = try await URLSession.shared.data(for: request)
            return "\(status(response))"
        },
        Demo(name: "20 at once") {
            try await withThrowingTaskGroup(of: Int.self) { group in
                for i in 1...20 {
                    group.addTask { try await URLSession.shared.data(from: URL(string: "https://jsonplaceholder.typicode.com/todos/\(i)")!).0.count }
                }
                return "\(try await group.reduce(0) { $0 + ($1 > 0 ? 1 : 0) }) answers"
            }
        },
        Demo(name: "WebSocket") {
            let task = URLSession.shared.webSocketTask(with: URL(string: "wss://echo.websocket.org")!)
            task.resume()
            _ = try await task.receive()
            try await task.send(.string("hello from iOS"))
            let reply = try await task.receive()
            try await task.send(.data(Data([1, 2, 3])))
            _ = try await task.receive()
            task.cancel(with: .normalClosure, reason: Data("bye".utf8))
            _ = try? await task.receive()
            return "\(reply)"
        },
    ]

    private static func status(_ response: URLResponse) -> Int { (response as? HTTPURLResponse)?.statusCode ?? -1 }
}
