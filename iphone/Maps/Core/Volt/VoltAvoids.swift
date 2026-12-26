import Combine
import VoltEvCore

/// What the car routes stay out of: the areas of the driver, and the small roads, Paris and the big cities of the route
/// options. The rules are in the Kotlin code shared with Android (PhoneAvoids.kt). Main thread only, as that code.
final class VoltAvoids: ObservableObject {
  /// Avoided when the detour stays reasonable, never forbidden.
  enum Choice: CaseIterable {
    case minorRoads
    case paris
    case bigCities

    var title: String {
      switch self {
      case .minorRoads: VoltString("volt_avoid_minor_roads")
      case .paris: VoltString("volt_avoid_paris")
      case .bigCities: VoltString("volt_avoid_cities")
      }
    }

    var symbol: String {
      switch self {
      case .minorRoads: "arrow.triangle.turn.up.right.diamond"
      case .paris: "building.columns"
      case .bigCities: "building.2"
      }
    }

    fileprivate var preset: PhoneAvoidPreset? {
      switch self {
      case .minorRoads: nil
      case .paris: .paris
      case .bigCities: .bigCities
      }
    }
  }

  private enum Constants {
    static let placeRadius = 1000.0
  }

  private let folder: URL?
  /// Made at the first use: the map says where the router reads the areas.
  private lazy var core = PhoneAvoids(folder: folder?.path ?? RoutingManager.routingManager.voltWritableFolder)
  /// What the last car route was asked to avoid.
  private var keyOfRoute: String?

  /// [folder]: the one of the router, unless a test gives its own.
  init(folder: URL? = nil) {
    self.folder = folder
  }

  var areas: [PhoneAvoidArea] { core.areas }

  /// How many choices are on: they count with the roads avoided.
  var count: Int { Choice.allCases.filter(isOn).count }

  /// Another answer means another choice of routes.
  var key: String { "\(isOn(.minorRoads) ? 1 : 0) \(core.key)" }

  func isOn(_ choice: Choice) -> Bool {
    choice.preset.map(core.isOn) ?? RoutingManager.routingManager.avoidsVoltMinorRoads
  }

  func set(_ choice: Choice, on: Bool) {
    guard let preset = choice.preset else {
      RoutingManager.routingManager.avoidsVoltMinorRoads = on
      return objectWillChange.send()
    }
    saved(core.set(preset: preset, on: on))
  }

  // MARK: - Areas

  /// A permanent and forbidden area around a place, unless told otherwise. [hours]: 0 for a permanent one.
  @discardableResult
  func add(at center: CLLocationCoordinate2D, name: String, radius: Double = Constants.placeRadius,
           isStrict: Bool = true, hours: Int = 0) -> Bool {
    saved(core.add(id: UUID().uuidString, latitude: center.latitude, longitude: center.longitude, radiusM: radius,
                   name: name, strict: isStrict, hours: Int32(hours)))
  }

  func setEnabled(_ area: PhoneAvoidArea, _ isEnabled: Bool) {
    saved(core.setEnabled(id: area.id, enabled: isEnabled))
  }

  func setStrict(_ area: PhoneAvoidArea, _ isStrict: Bool) {
    saved(core.setStrict(id: area.id, strict: isStrict))
  }

  @discardableResult
  func remove(_ area: PhoneAvoidArea) -> Bool {
    saved(core.remove(id: area.id))
  }

  func restore(_ area: PhoneAvoidArea, at position: Int) {
    saved(core.restore(area: area, position: Int32(position)))
  }

  // MARK: - Route

  func routeRequested() {
    keyOfRoute = key
  }

  /// A change made since the car route was asked: the map asks for another one when it is back on the screen.
  var isRouteOutdated: Bool {
    guard MWMRouter.type() == .vehicle, let keyOfRoute else { return false }
    return keyOfRoute != key
  }

  /// The forbidden areas the route built crosses all the same, told once for each destination.
  func crossedByRoute() -> [PhoneAvoidCrossed] {
    guard let finish = MWMRouter.points().last, let profile = RoutingManager.routingManager.voltEnergyProfile else {
      return []
    }
    return core.crossed(flat: .of(profile), latitude: finish.latitude, longitude: finish.longitude)
  }

  /// The phone can refuse to write: the driver is told, and the screens show what is really avoided.
  @discardableResult
  private func saved(_ isSaved: Bool) -> Bool {
    if !isSaved { Toast.show(withText: VoltString("volt_setting_not_saved")) }
    objectWillChange.send()
    return isSaved
  }
}

extension VoltTexts {
  static func crossed(_ area: PhoneAvoidCrossed) -> String {
    VoltString("volt_avoid_crossed", area.name, number(area.km))
  }

  static func detail(_ area: PhoneAvoidArea) -> String {
    let mode = VoltString(area.strict ? "volt_avoid_mode_strict" : "volt_avoid_mode_prefer")
    let duration = if let end = area.expiresAtMs?.doubleValue, !area.expired {
      VoltString("volt_avoid_until", DateFormatter.localizedString(from: Date(timeIntervalSince1970: end / 1000),
                                                                   dateStyle: .short, timeStyle: .none))
    } else {
      VoltString(area.expired ? "volt_avoid_expired" : "volt_avoid_permanent")
    }
    return "\(radius(area.radiusM)) · \(mode) · \(duration)"
  }

  static func radius(_ meters: Double) -> String {
    meters < 1000 ? "\(Int(meters)) m" : "\(number(meters / 1000)) km"
  }
}
