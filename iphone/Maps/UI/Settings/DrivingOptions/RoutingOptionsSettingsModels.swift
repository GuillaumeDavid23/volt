enum RoutingOptionsSettingsSection: String {
  case options
  case optimization
}

enum RoutingOption: String {
  case routeOptimization
  case tollRoads
  case unpavedRoads
  case ferryCrossings
  case motorways
  case steps
  case difficultTrails
  case minorRoads
  case paris
  case bigCities
}

extension RoutingOption {
  static let avoidanceOptions: [RoutingOption] = [.tollRoads, .unpavedRoads, .ferryCrossings, .motorways, .steps, .difficultTrails,
                                                  .minorRoads, .paris, .bigCities]

  func isSupported(in options: RoutingOptions) -> Bool {
    switch self {
    case .routeOptimization: return true
    case .tollRoads: return options.supportedOptions.contains(.toll)
    case .unpavedRoads: return options.supportedOptions.contains(.dirty)
    case .ferryCrossings: return options.supportedOptions.contains(.ferry)
    case .motorways: return options.supportedOptions.contains(.motorway)
    case .steps: return options.supportedOptions.contains(.steps)
    case .difficultTrails: return options.supportedOptions.contains(.difficultTrail)
    case .minorRoads, .paris, .bigCities: return options.routerType == .vehicle
    }
  }

  var title: String {
    switch self {
    case .routeOptimization: return L("route_optimization")
    case .tollRoads: return L("avoid_tolls")
    case .unpavedRoads: return L("avoid_unpaved")
    case .ferryCrossings: return L("avoid_ferry")
    case .motorways: return L("avoid_motorways")
    case .steps: return L("avoid_steps")
    case .difficultTrails: return L("avoid_difficult_trails")
    case .minorRoads: return VoltAvoids.Choice.minorRoads.title
    case .paris: return VoltAvoids.Choice.paris.title
    case .bigCities: return VoltAvoids.Choice.bigCities.title
    }
  }

  /// What VoltNav avoids besides the roads of Organic Maps.
  var voltChoice: VoltAvoids.Choice? {
    switch self {
    case .minorRoads: return .minorRoads
    case .paris: return .paris
    case .bigCities: return .bigCities
    default: return nil
    }
  }

  func isEnabled(in options: RoutingOptions) -> Bool {
    if let voltChoice { return VoltVehicles.shared.avoids.isOn(voltChoice) }
    return routingOptionsKeyPath.map { options[keyPath: $0] } ?? false
  }

  func setEnabled(_ enabled: Bool, in options: RoutingOptions) {
    if let voltChoice { return VoltVehicles.shared.avoids.set(voltChoice, on: enabled) }
    if let routingOptionsKeyPath { options[keyPath: routingOptionsKeyPath] = enabled }
  }

  private var routingOptionsKeyPath: ReferenceWritableKeyPath<RoutingOptions, Bool>? {
    switch self {
    case .routeOptimization: return \.routeOptimizationEnabled
    case .tollRoads: return \.avoidToll
    case .unpavedRoads: return \.avoidDirty
    case .ferryCrossings: return \.avoidFerry
    case .motorways: return \.avoidMotorway
    case .steps: return \.avoidSteps
    case .difficultTrails: return \.avoidDifficultTrails
    case .minorRoads, .paris, .bigCities: return nil
    }
  }
}

struct RoutingOptionsSettingsState {
  let options: RoutingOptions
  let canChangeOptimization: Bool
}

typealias RoutingOptionsSettingsViewController = SettingsViewController<RoutingOptionsSettingsSection, RoutingOption>
typealias RoutingOptionsSettingsSectionViewModel = SettingsSectionViewModel<RoutingOptionsSettingsSection, RoutingOption>
typealias RoutingOptionsSettingsItemViewModel = SettingsItemViewModel<RoutingOption>

extension MWMRouterType {
  var hasRoutingSettings: Bool {
    // Transit exposes global optimization without introducing road avoidances.
    self != .ruler
  }

  var routingOptionsTitle: String {
    switch self {
    case .vehicle: return L("routing_options_driving")
    case .bicycle: return L("routing_options_cycling")
    case .pedestrian: return L("routing_options_walking")
    default: return L("driving_options_title")
    }
  }
}
