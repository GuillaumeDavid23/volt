import CarPlay
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhoneAvoidsTest.kt): here, the options of the route and the words.
final class VoltAvoidsTests: XCTestCase {
  private let center = CLLocationCoordinate2D(latitude: 48.0, longitude: 2.0)
  private var folder: URL!
  private var avoids: VoltAvoids!

  override func setUpWithError() throws {
    try super.setUpWithError()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    avoids = VoltAvoids(folder: folder)
  }

  override func tearDown() {
    try? FileManager.default.removeItem(at: folder)
    super.tearDown()
  }

  func testAreaIsKeptWordedAndPutBack() {
    XCTAssertTrue(avoids.add(at: center, name: "Centre"))
    XCTAssertTrue(avoids.add(at: center, name: "Travaux", radius: 500, isStrict: false, hours: 24))
    let areas = VoltAvoids(folder: folder).areas
    XCTAssertEqual(areas.map(\.name), ["Centre", "Travaux"])
    XCTAssertTrue(areas[0].strict)
    XCTAssertTrue(VoltTexts.detail(areas[0]).hasPrefix("1 km · "), VoltTexts.detail(areas[0]))
    XCTAssertTrue(VoltTexts.detail(areas[1]).hasPrefix("500 m · "), VoltTexts.detail(areas[1]))
    for area in areas {
      XCTAssertFalse(VoltTexts.detail(area).contains("volt_"), "Every text must exist: \(VoltTexts.detail(area))")
    }
    XCTAssertTrue(VoltString("volt_avoid_default_name", center.latitude, center.longitude).contains("0000"))
    avoids.remove(areas[0])
    XCTAssertEqual(avoids.areas.count, 1)
    avoids.restore(areas[0], at: 0)
    XCTAssertEqual(avoids.areas.map(\.name), ["Centre", "Travaux"])
  }

  func testChoicesCountAndChangeTheKeyOfTheRoutes() {
    let routing = RoutingManager.routingManager
    let saved = routing.avoidsVoltMinorRoads
    defer { routing.avoidsVoltMinorRoads = saved }
    routing.avoidsVoltMinorRoads = false
    var keys = [avoids.key]
    for (index, choice) in VoltAvoids.Choice.allCases.enumerated() {
      XCTAssertFalse(avoids.isOn(choice))
      avoids.set(choice, on: true)
      XCTAssertTrue(avoids.isOn(choice))
      XCTAssertEqual(avoids.count, index + 1)
      XCTAssertFalse(keys.contains(avoids.key))
      keys.append(avoids.key)
      XCTAssertFalse(choice.title.contains("volt_"))
      XCTAssertNotNil(UIImage(systemName: choice.symbol))
      XCTAssertNotNil(UIImage(systemName: choice.symbol + ".fill"))
    }
    XCTAssertTrue(avoids.areas.isEmpty, "The ready-made areas are options of the route")
  }

  func testRouteIsOutdatedOnlyAfterAChange() {
    let type = MWMRouter.type()
    defer { MWMRouter.setType(type) }
    MWMRouter.setType(.vehicle)
    XCTAssertFalse(avoids.isRouteOutdated, "No route was asked")
    avoids.routeRequested()
    XCTAssertFalse(avoids.isRouteOutdated)
    avoids.set(.paris, on: true)
    XCTAssertTrue(avoids.isRouteOutdated)
    MWMRouter.setType(.pedestrian)
    XCTAssertFalse(avoids.isRouteOutdated, "Only the car avoids them")
    MWMRouter.setType(.vehicle)
    avoids.set(.paris, on: false)
    XCTAssertFalse(avoids.isRouteOutdated)
  }

  func testOptionsAreForTheCarOnly() {
    let choices: [RoutingOption] = [.minorRoads, .paris, .bigCities]
    for type in [MWMRouterType.vehicle, .pedestrian, .bicycle, .publicTransport] {
      let options = RoutingOptions(routerType: type)
      XCTAssertEqual(choices.filter { $0.isSupported(in: options) }, type == .vehicle ? choices : [])
    }
  }

  func testCarPlayHasRoomForEveryOption() {
    let buttons = SettingsTemplateBuilder.buildGridTemplate().gridButtons
    XCTAssertEqual(buttons.count, 7)
    XCTAssertLessThanOrEqual(buttons.count, CPGridTemplateMaximumItems)
  }
}
