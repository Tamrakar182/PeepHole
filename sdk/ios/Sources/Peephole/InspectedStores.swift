#if DEBUG && !arch(x86_64)
import CoreData
import PeepholeCore

enum InspectedStores {
    static func install() { _ = installOnce }

    private static let installOnce: NSObjectProtocol = NotificationCenter.default.addObserver(
        forName: .NSPersistentStoreCoordinatorStoresDidChange, object: nil, queue: nil
    ) { change in
        guard let coordinator = change.object as? NSPersistentStoreCoordinator else { return }
        let stores = change.userInfo?[NSAddedPersistentStoresKey] as? [NSPersistentStore] ?? []
        for store in stores where store.type == NSSQLiteStoreType {
            guard let url = store.url, url.isFileURL, url.path != "/dev/null" else { continue }
            PeepholeCore.Peephole.shared.addStore(path: url.path, editor: StoreEditor(coordinator, store))
        }
    }
}

final class StoreEditor: AppleStoreEditor {
    private weak var coordinator: NSPersistentStoreCoordinator?
    private weak var store: NSPersistentStore?

    init(_ coordinator: NSPersistentStoreCoordinator, _ store: NSPersistentStore) {
        self.coordinator = coordinator
        self.store = store
    }

    var isOpen: Bool {
        guard let coordinator, let store else { return false }
        return coordinator.persistentStores.contains(store)
    }

    var readOnlyReason: String? { store?.isReadOnly == true ? "The app opened this store as read-only." : nil }

    func update(row: AppleStoreRow, column: String, value: Any?) -> String? {
        edit([row]) { objects in
            for object in objects {
                let attribute = try Self.attribute(for: column, of: object.entity)
                object.setValue(try Self.convert(value, to: attribute), forKey: attribute.name)
            }
        }
    }

    func delete(rows: [AppleStoreRow]) -> String? {
        edit(rows) { objects in objects.forEach { $0.managedObjectContext?.delete($0) } }
    }

    private func edit(_ rows: [AppleStoreRow], _ change: @escaping ([NSManagedObject]) throws -> Void) -> String? {
        guard isOpen, let coordinator, let store, let identifier = store.identifier else { return "The app closed this store." }
        let context = NSManagedObjectContext(concurrencyType: .privateQueueConcurrencyType)
        context.persistentStoreCoordinator = coordinator
        context.transactionAuthor = "Peephole"
        var problem: String?
        context.performAndWait {
            do {
                try change(try rows.map { row in
                    guard coordinator.managedObjectModel.entitiesByName[row.entity] != nil,
                          let uri = URL(string: "x-coredata://\(identifier)/\(row.entity)/p\(row.id)"),
                          let id = coordinator.managedObjectID(forURIRepresentation: uri)
                    else { throw EditProblem("\(row.entity) isn't in the app's current model.") }
                    return try context.existingObject(with: id)
                })
                try context.save()
            } catch {
                problem = Self.describe(error)
            }
        }
        return problem
    }

    private static func attribute(for column: String, of entity: NSEntityDescription) throws -> NSAttributeDescription {
        var root = entity
        while let parent = root.superentity { root = parent }
        let names = propertyNames(of: root).filter { "Z" + $0.uppercased() == column }
        guard names.count == 1, let property = entity.propertiesByName[names[0]] else {
            throw EditProblem("\(column) can't be edited here. Change it in the app.")
        }
        guard let attribute = property as? NSAttributeDescription else {
            throw EditProblem("\(property.name) is a relationship. Change it in the app.")
        }
        return attribute
    }

    private static func propertyNames(of entity: NSEntityDescription) -> [String] {
        let inherited = entity.superentity?.propertiesByName ?? [:]
        return entity.propertiesByName.keys.filter { inherited[$0] == nil } + entity.subentities.flatMap(propertyNames(of:))
    }

    private static func convert(_ value: Any?, to attribute: NSAttributeDescription) throws -> Any? {
        guard let value else {
            if attribute.isOptional { return nil }
            throw EditProblem("\(attribute.name) can't be NULL.")
        }
        let number = value as? NSNumber
        let text = value as? String
        let data = value as? Data
        let converted: Any?
        switch attribute.attributeType {
        case .integer16AttributeType: converted = whole(number).flatMap { Int16(exactly: $0) }
        case .integer32AttributeType: converted = whole(number).flatMap { Int32(exactly: $0) }
        case .integer64AttributeType: converted = whole(number)
        case .booleanAttributeType: converted = whole(number).flatMap { $0 == 0 ? false : $0 == 1 ? true : nil }
        case .doubleAttributeType: converted = number?.doubleValue
        case .floatAttributeType: converted = number?.floatValue
        case .decimalAttributeType: converted = number.map { NSDecimalNumber(string: $0.stringValue, locale: Locale(identifier: "en_US_POSIX")) }
        case .stringAttributeType: converted = text
        case .dateAttributeType: converted = number.map { Date(timeIntervalSinceReferenceDate: $0.doubleValue) } ?? text.flatMap(date(from:))
        case .binaryDataAttributeType: converted = data
        case .UUIDAttributeType: converted = data.flatMap(uuid(from:)) ?? text.flatMap(UUID.init(uuidString:))
        case .URIAttributeType: converted = text.flatMap(URL.init(string:))
        default: throw EditProblem("\(attribute.name) has a type that can't be edited here. Change it in the app.")
        }
        guard let converted else {
            let hint = attribute.attributeType == .dateAttributeType ? " Use seconds since 2001, or UTC such as 2026-01-31 18:30:00." : ""
            throw EditProblem("The value doesn't fit \(attribute.name)." + hint)
        }
        return converted
    }

    private static func whole(_ number: NSNumber?) -> Int64? {
        guard let number else { return nil }
        return CFNumberIsFloatType(number) ? Int64(exactly: number.doubleValue) : number.int64Value
    }

    private static func uuid(from data: Data) -> UUID? {
        guard data.count == 16 else { return nil }
        return data.withUnsafeBytes { UUID(uuid: $0.loadUnaligned(as: uuid_t.self)) }
    }

    private static func date(from text: String) -> Date? {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = TimeZone(identifier: "UTC")
        format.isLenient = false
        for pattern in ["yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ssXXXXX", "yyyy-MM-dd"] {
            format.dateFormat = pattern
            if let date = format.date(from: text.trimmingCharacters(in: .whitespaces)) { return date }
        }
        return nil
    }

    private static func describe(_ error: Error) -> String {
        if let problem = error as? EditProblem { return problem.message }
        let error = error as NSError
        guard error.domain == NSCocoaErrorDomain else { return error.localizedDescription }
        switch error.code {
        case NSManagedObjectReferentialIntegrityError: return "The row no longer exists. Refresh and try again."
        case NSManagedObjectMergeError: return "The app changed this row at the same time. Refresh and try again."
        default: return error.localizedDescription
        }
    }
}

private struct EditProblem: Error {
    let message: String
    init(_ message: String) { self.message = message }
}
#endif
