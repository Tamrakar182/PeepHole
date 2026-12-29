#if DEBUG && !arch(x86_64)
import CoreData
import PeepholeCore

enum InspectedStores {
    static func install() { _ = installOnce }

    private static let installOnce: NSObjectProtocol = NotificationCenter.default.addObserver(
        forName: .NSPersistentStoreCoordinatorStoresDidChange, object: nil, queue: nil
    ) { change in
        let stores = change.userInfo?[NSAddedPersistentStoresKey] as? [NSPersistentStore] ?? []
        for url in stores.filter({ $0.type == NSSQLiteStoreType }).compactMap(\.url) where url.isFileURL && url.path != "/dev/null" {
            PeepholeCore.Peephole.shared.addDatabaseFile(path: url.path)
        }
    }
}
#endif
