import CarPlay
import Combine
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhoneChargingTest.kt): here, the chargers the app holds, and what
/// iOS says of a whole trip planned with them.
final class VoltChargingTests: XCTestCase {
  /// Straight lines from Paris to Lyon by Auxerre and Beaune, near a motorway: every calculation finds them again.
  private final class Road: NSObject, PhoneMap {
    var charging: VoltCharging!
    var phone: VoltPhone!
    private var stops: [PhoneStop] = []

    private static let towns = [(48.8, 2.35), (48.27, 2.7), (47.8, 3.57), (47.02, 4.84), (46.3, 4.83), (45.76, 4.84)]
    /// Latitude, longitude, distance (m), time (s) at 110 km/h and altitude, every hundredth of each line.
    private static let route: [Double] = {
      var meters = 0.0
      var values = [towns[0].0, towns[0].1, 0, 0, 100]
      for (from, to) in zip(towns, towns.dropFirst()) {
        let length = CLLocation(latitude: from.0, longitude: from.1)
          .distance(from: CLLocation(latitude: to.0, longitude: to.1))
        for step in 1 ... 100 {
          let share = Double(step) / 100
          meters += length / 100
          values += [from.0 + (to.0 - from.0) * share, from.1 + (to.1 - from.1) * share, meters, meters / 30.5, 100]
        }
      }
      return values
    }()

    func points() -> [PhonePoint] {
      let middle = stops.enumerated().map { index, stop in
        point(stop.station.latitude, stop.station.longitude, PhoneCharging.companion.MARK, .stop, index)
      }
      let (start, finish) = (Self.towns[0], Self.towns[Self.towns.count - 1])
      return [point(start.0, start.1, "", .start, 0)] + middle + [point(finish.0, finish.1, "", .finish, 0)]
    }

    private func point(_ latitude: Double, _ longitude: Double, _ title: String, _ kind: PhonePointKind,
                       _ index: Int) -> PhonePoint {
      PhonePoint(latitude: latitude, longitude: longitude, title: title, kind: kind, index: Int32(index), passed: false)
    }

    func roadChoice() -> String { "" }

    func removeStop(index: Int32) { stops.remove(at: Int(index)) }

    func addStop(stop: PhoneStop) {
      stops.append(stop)
      stops.sort { $0.station.latitude > $1.station.latitude }
    }

    func addFuelStop(stop _: PhoneRefuelStop) {}

    func build() {
      DispatchQueue.main.async { [self] in
        phone.routeBuilt(flat: KotlinDoubleArray.of(Self.route.withUnsafeBytes { Data($0) }))
        charging.routeBuilt()
      }
    }

    /// The other route is 10 % longer, on the same line.
    func variants() -> KotlinDoubleArray? { figures((0 ..< variantCount).flatMap(figures)) }

    func builtRoute() -> KotlinDoubleArray? { figures(figures(0)) }

    func variantRoads() -> [[String]] { (0 ..< variantCount).map { ["A \($0 + 5)"] } }

    func variantProfile(index: Int32) -> KotlinDoubleArray? {
      let longer = Self.route.enumerated().map { [2, 3].contains($0 % 5) ? $1 * length(Int(index)) : $1 }
      return figures(longer)
    }

    func selectVariant(index _: Int32) -> Bool { false }

    var variantCount = 1

    private func length(_ index: Int) -> Double { 1 + Double(index) / 10 }

    private func figures(_ index: Int) -> [Double] {
      let count = Self.route.count
      let (meters, seconds) = (Self.route[count - 3] * length(index), Self.route[count - 2] * length(index))
      return [index == 0 ? 1 : 0, meters, seconds, 0, meters]
    }

    private func figures(_ values: [Double]) -> KotlinDoubleArray {
      KotlinDoubleArray.of(values.withUnsafeBytes { Data($0) })
    }

    func access(asked _: KotlinDoubleArray, budgetS _: Double, waitS _: Double) -> KotlinDoubleArray? { nil }

    func minuteOfWeek() -> Int32 { 600 }

    func background(work: @escaping () -> Void) { DispatchQueue.global().async(execute: work) }

    func main(work: @escaping () -> Void) { DispatchQueue.main.async(execute: work) }
  }

  private var folder: URL!
  private var road: Road!
  private var charging: VoltCharging!
  private var routesCore: PhoneRoutes!
  private var subscription: AnyCancellable?

  override func setUpWithError() throws {
    try super.setUpWithError()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    road = Road()
    road.phone = VoltPhone(folder: folder.path)
    let core = road.phone.chargingOn(map: road)
    routesCore = core.routes
    let stay = road.phone.stayOn(map: road, charging: core, places: PhonePlaces(folder: folder.path))
    charging = VoltCharging(core: core, stay: stay, session: .init(configuration: .ephemeral))
    road.charging = charging
  }

  override func tearDown() {
    road.phone.routeBuilt(flat: nil)
    road.phone.vehicles.forEach { road.phone.remove(id: $0.id) }
    subscription = nil
    road.charging = nil
    road = nil
    try? FileManager.default.removeItem(at: folder)
    super.tearDown()
  }

  private func wait(for state: PhonePlanState, file: StaticString = #filePath, line: UInt = #line) {
    let reached = expectation(description: state.name)
    reached.assertForOverFulfill = false
    subscription = charging.$plan.sink { if $0.state == state { reached.fulfill() } }
    wait(for: [reached], timeout: 60)
    subscription = nil
    XCTAssertEqual(charging.plan.state, state, file: file, line: line)
  }

  private func waitForChargers() {
    let loaded = expectation(description: "chargers")
    charging.load()
    let timer = Timer.scheduledTimer(withTimeInterval: 0.2, repeats: true) { [charging] timer in
      guard charging?.sourceDate != nil else { return }
      timer.invalidate()
      loaded.fulfill()
    }
    wait(for: [loaded], timeout: 60)
    timer.invalidate()
  }

  private func addE208() throws {
    let url = try XCTUnwrap(Bundle.main.url(forResource: "vehicle_catalog", withExtension: "json"))
    let catalog = try PhoneCatalog(json: String(contentsOf: url, encoding: .utf8))
    try road.phone.add(choice: XCTUnwrap(catalog.search(query: "e-208").first), id: "e208")
  }

  private func assertWorded(_ texts: [String?], file: StaticString = #filePath, line: UInt = #line) {
    for text in texts.compactMap({ $0 }) {
      XCTAssertFalse(text.contains("volt_"), text, file: file, line: line)
    }
  }

  func testAppHoldsTheChargersOfAndroid() throws {
    waitForChargers()
    // Any charger will do: those of a street are not ours to choose, so look around the centre of Paris.
    let places = stride(from: 48.84, to: 48.88, by: 0.002).flatMap { latitude in
      stride(from: 2.32, to: 2.38, by: 0.002).map { CLLocationCoordinate2D(latitude: latitude, longitude: $0) }
    }
    let charger = try XCTUnwrap(places.lazy.compactMap { self.charging.charger(at: $0) }.first)
    let texts = [VoltTexts.title(charger), VoltTexts.power(charger), VoltTexts.hours(charger.hours),
                 VoltTexts.others(charger), VoltTexts.source(charging.sourceDate)] + VoltTexts.facts(charger.station) +
      VoltTexts.fit(charger, car: "e-208") + charger.station.connectors.map(VoltTexts.connector)
    assertWorded(texts)
    let card = ChargerCardViewController(charger: charger, car: "e-208", date: charging.sourceDate)
    card.loadViewIfNeeded()
    XCTAssertGreaterThan(card.view.systemLayoutSizeFitting(CGSize(width: 390, height: 0)).height, 100)
  }

  func testLongTripIsPlannedWithRealChargersAndShownInTheCar() throws {
    try addE208()
    waitForChargers()
    road.build()
    wait(for: .asksLevel)
    XCTAssertFalse(charging.plan.canStart, "The charges cannot be planned without a level")
    XCTAssertEqual(CarPlayEnergy.title(charging.plan), VoltString("volt_vehicle_battery"))

    road.phone.enterLevel(percent: 80)
    wait(for: .ready)
    let plan = charging.plan
    XCTAssertTrue(plan.canStart)
    XCTAssertFalse(plan.stops.isEmpty)
    XCTAssertGreaterThan(charging.chargeSeconds, 300)
    XCTAssertEqual(CarPlayEnergy.title(plan), VoltPlural("volt_trip_stops", plan.stops.count))

    var asksLevel = false
    let template = CarPlayEnergy.chargesTemplate(plan) { asksLevel = true }
    XCTAssertEqual(template.sections.map(\.items.count), [plan.stops.count, 1])
    let row = try XCTUnwrap(template.sections[0].items[0] as? CPListItem)
    XCTAssertFalse(try XCTUnwrap(row.detailText).contains("volt_"))
    let level = try XCTUnwrap(template.sections[1].items[0] as? CPListItem)
    level.handler?(level) {}
    XCTAssertTrue(asksLevel)

    let first = plan.stops[0]
    let words = [VoltTexts.summary(plan), VoltTexts.status(plan), VoltTexts.line(first), VoltTexts.charge(first)] +
      VoltTexts.beforeGoing(first)
    assertWorded(words)

    let panel = TripChargesView(charging: charging)
    XCTAssertFalse(panel.isHidden)
    try checkOtherRoutes()
  }

  private func checkOtherRoutes() throws {
    let routes = VoltRoutes(core: routesCore)
    XCTAssertNil(CarPlayRoutes.button(routes.shown) {}, "One route is no choice")
    let compared = expectation(description: "routes")
    compared.assertForOverFulfill = false
    subscription = routes.$shown.sink { if $0.routes.count == 2 { compared.fulfill() } }
    road.variantCount = 2
    routes.variantsReady()
    wait(for: [compared], timeout: 60)

    let other = try XCTUnwrap(routes.shown.routes.last)
    XCTAssertFalse(other.isShown)
    XCTAssertEqual(other.roads, ["A 6"])
    for route in routes.shown.routes {
      let shown = routes.shown.routes.first { $0.isShown }
      assertWorded([VoltTexts.title(route), VoltTexts.way(route), VoltTexts.arrival(route), VoltTexts.facts(route),
                    VoltTexts.energy(route), VoltTexts.warning(route)] + VoltTexts.changes(route).map(\.text))
      XCTAssertEqual(VoltTexts.changes(route).isEmpty, route.id == shown?.id)
    }
    XCTAssertNotNil(CarPlayRoutes.button(routes.shown) {})
    var chosen: PhoneRoute?
    let template = CarPlayRoutes.template(routes.shown) { chosen = $0 }
    let rows = template.sections.flatMap(\.items)
    XCTAssertEqual(rows.count, 2)
    let row = try XCTUnwrap(rows.last as? CPListItem)
    row.handler?(row) {}
    XCTAssertEqual(chosen?.id, other.id)
  }
}
