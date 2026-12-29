import CoreData
import PeepholeCore
import SwiftData
import XCTest
@testable import Peephole

final class StoreEditorTests: XCTestCase {
    private let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    private var editors: [StoreEditor] = []
    private var observer: NSObjectProtocol?

    override func setUpWithError() throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        observer = NotificationCenter.default.addObserver(forName: .NSPersistentStoreCoordinatorStoresDidChange, object: nil, queue: nil) { [weak self] change in
            let stores = change.userInfo?[NSAddedPersistentStoresKey] as? [NSPersistentStore] ?? []
            self?.editors += stores.map { StoreEditor(change.object as! NSPersistentStoreCoordinator, $0) }
        }
    }

    override func tearDownWithError() throws {
        observer.map(NotificationCenter.default.removeObserver)
        try FileManager.default.removeItem(at: folder)
    }

    private func row(_ entity: String, _ id: Int64 = 1) -> AppleStoreRow { AppleStoreRow(entity: entity, id: id) }

    private func attribute(_ name: String, _ type: NSAttributeType, optional: Bool = true) -> NSAttributeDescription {
        let attribute = NSAttributeDescription()
        attribute.name = name
        attribute.attributeType = type
        attribute.isOptional = optional
        return attribute
    }

    private func entity(_ name: String, _ properties: [NSPropertyDescription]) -> NSEntityDescription {
        let entity = NSEntityDescription()
        entity.name = name
        entity.properties = properties
        return entity
    }

    private func open(_ entities: [NSEntityDescription], readOnly: Bool = false) throws -> NSPersistentContainer {
        let model = NSManagedObjectModel()
        model.entities = entities
        let container = NSPersistentContainer(name: "Test", managedObjectModel: model)
        let description = NSPersistentStoreDescription(url: folder.appendingPathComponent("test.sqlite"))
        description.isReadOnly = readOnly
        container.persistentStoreDescriptions = [description]
        var problem: Error?
        container.loadPersistentStores { problem = $1 }
        if let problem { throw problem }
        return container
    }

    func testEditsEveryKindOfCoreDataAttribute() throws {
        let container = try open([entity("Place", [
            attribute("name", .stringAttributeType, optional: false), attribute("small", .integer16AttributeType), attribute("big", .integer64AttributeType),
            attribute("open", .booleanAttributeType), attribute("height", .doubleAttributeType), attribute("price", .decimalAttributeType),
            attribute("visited", .dateAttributeType), attribute("photo", .binaryDataAttributeType), attribute("key", .UUIDAttributeType),
            attribute("link", .URIAttributeType),
        ])])
        let context = container.viewContext
        let place = NSEntityDescription.insertNewObject(forEntityName: "Place", into: context)
        place.setValue("Pokhara", forKey: "name")
        try context.save()
        let editor = try XCTUnwrap(editors.last)
        let key = UUID()
        let keyBytes = withUnsafeBytes(of: key.uuid) { Data($0) }
        let edits: [(String, Any, NSObject)] = [
            ("name", "Jomsom", "Jomsom" as NSString), ("small", NSNumber(value: Int64(7)), 7 as NSNumber), ("big", NSNumber(value: Int64.max), NSNumber(value: Int64.max)),
            ("open", NSNumber(value: Int64(1)), true as NSNumber), ("height", NSNumber(value: 1.5), 1.5 as NSNumber),
            ("price", NSNumber(value: 9.99), NSDecimalNumber(string: "9.99")),
            ("visited", "2001-01-02 00:00:00", Date(timeIntervalSinceReferenceDate: 86400) as NSDate), ("visited", NSNumber(value: 60.0), Date(timeIntervalSinceReferenceDate: 60) as NSDate),
            ("photo", Data([1, 2]), Data([1, 2]) as NSData), ("key", keyBytes, key as NSUUID), ("link", "https://a.test", URL(string: "https://a.test")! as NSURL),
        ]
        for (name, value, expected) in edits {
            XCTAssertNil(editor.update(row: row("Place"), column: "Z" + name.uppercased(), value: value), name)
            context.refreshAllObjects()
            XCTAssertEqual(place.value(forKey: name) as? NSObject, expected, name)
        }
        XCTAssertNil(editor.update(row: row("Place"), column: "ZPHOTO", value: nil))
        for (column, value) in [("ZNAME", nil), ("ZSMALL", NSNumber(value: Int64(70000))), ("ZOPEN", NSNumber(value: Int64(2))), ("ZVISITED", "soon"), ("Z_OPT", NSNumber(value: Int64(1))), ("ZKEY", Data([1]))] as [(String, Any?)] {
            XCTAssertNotNil(editor.update(row: row("Place"), column: column, value: value), column)
        }
        XCTAssertNotNil(editor.update(row: row("Place", 99), column: "ZNAME", value: "x"))
        XCTAssertNotNil(editor.update(row: row("Gone"), column: "ZNAME", value: "x"))
        context.refreshAllObjects()
        XCTAssertEqual(place.value(forKey: "name") as? String, "Jomsom")
    }

    func testRefusesColumnsSharedBySubentities() throws {
        let parent = entity("Animal", [attribute("name", .stringAttributeType)])
        let cat = entity("Cat", [attribute("sound", .stringAttributeType)])
        let dog = entity("Dog", [attribute("sound", .stringAttributeType)])
        parent.subentities = [cat, dog]
        let container = try open([parent, cat, dog])
        let object = NSEntityDescription.insertNewObject(forEntityName: "Dog", into: container.viewContext)
        try container.viewContext.save()
        let editor = try XCTUnwrap(editors.last)
        XCTAssertNotNil(editor.update(row: row("Dog"), column: "ZSOUND", value: "x"))
        XCTAssertNil(editor.update(row: row("Dog"), column: "ZNAME", value: "Kaale"))
        container.viewContext.refreshAllObjects()
        XCTAssertEqual(object.value(forKey: "name") as? String, "Kaale")
    }

    func testRespectsReadOnlyAndClosedStores() throws {
        let place = { self.entity("Place", [self.attribute("name", .stringAttributeType)]) }
        let first = try open([place()])
        let editor = try XCTUnwrap(editors.last)
        XCTAssertTrue(editor.isOpen)
        try first.persistentStoreCoordinator.remove(first.persistentStoreCoordinator.persistentStores[0])
        XCTAssertFalse(editor.isOpen)
        XCTAssertNotNil(editor.delete(rows: [row("Place")]))
        let second = try open([place()], readOnly: true)
        XCTAssertNotNil(try XCTUnwrap(editors.last).readOnlyReason)
        withExtendedLifetime(second) {}
    }

    @available(iOS 17, *)
    @MainActor
    func testEditsSwiftDataModels() throws {
        let container = try ModelContainer(for: Journey.self, configurations: ModelConfiguration(url: folder.appendingPathComponent("swift.store")))
        let context = container.mainContext
        context.autosaveEnabled = false
        let journey = Journey(name: "Annapurna", start: .now)
        context.insert(journey)
        journey.legs = [Leg(place: "Pokhara"), Leg(place: "Ghandruk")]
        try context.save()
        let editor = try XCTUnwrap(editors.last(where: { $0.isOpen }))

        XCTAssertNil(editor.update(row: row("Journey"), column: "ZNAME", value: "Mustang"))
        XCTAssertNil(editor.update(row: row("Journey"), column: "ZSTART", value: "2026-01-31"))
        XCTAssertNotNil(editor.update(row: row("Journey"), column: "ZNAME", value: nil))
        let fresh = try ModelContext(container).fetch(FetchDescriptor<Journey>())[0]
        XCTAssertEqual(fresh.name, "Mustang")
        XCTAssertEqual(fresh.start.timeIntervalSince1970, 1_769_817_600)
        XCTAssertEqual(try context.fetch(FetchDescriptor<Journey>())[0].name, "Mustang")

        journey.start = .distantPast
        XCTAssertNil(editor.update(row: row("Journey"), column: "ZNAME", value: "Dolpo"))
        XCTAssertNoThrow(try context.save())
        XCTAssertEqual(try ModelContext(container).fetch(FetchDescriptor<Journey>())[0].start, .distantPast)

        XCTAssertNil(editor.delete(rows: [row("Journey")]))
        XCTAssertEqual(try ModelContext(container).fetchCount(FetchDescriptor<Journey>()), 0)
        XCTAssertEqual(try ModelContext(container).fetchCount(FetchDescriptor<Leg>()), 0)
        XCTAssertEqual(try context.fetchCount(FetchDescriptor<Journey>()), 0)
    }
}

@available(iOS 17, *)
@Model
final class Journey {
    var name: String
    var start: Date
    @Relationship(deleteRule: .cascade) var legs: [Leg] = []

    init(name: String, start: Date) {
        self.name = name
        self.start = start
    }
}

@available(iOS 17, *)
@Model
final class Leg {
    var place: String

    init(place: String) { self.place = place }
}
