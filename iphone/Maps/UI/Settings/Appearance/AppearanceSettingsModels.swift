enum AppearanceSettingsSection: String {
  case options
  case mapTheme
}

/// VoltNav: the themes of Android, drawn by the core. Same values as MapTheme in libs/indexer/map_style.hpp.
enum VoltMapTheme: Int, CaseIterable {
  case clarte = 0
  case graphite = 1
  case nature = 2

  var title: String {
    switch self {
    case .clarte: "Clarté"
    case .graphite: "Graphite"
    case .nature: "Nature"
    }
  }
}

enum AppearanceSettingsItem: Hashable {
  case theme(MWMTheme)
  case mapTheme(VoltMapTheme)
}

extension MWMTheme {
  static let settingsOptions: [MWMTheme] = [.auto, .night, .day]

  var settingsTheme: MWMTheme {
    switch self {
    case .vehicleDay: return .day
    case .vehicleNight: return .night
    default: return self
    }
  }
}

struct AppearanceSettingsState {
  let theme: MWMTheme
  let mapTheme: VoltMapTheme
}

typealias AppearanceSettingsViewController = SettingsViewController<AppearanceSettingsSection, AppearanceSettingsItem>
typealias AppearanceSettingsSectionViewModel =
  SettingsSectionViewModel<AppearanceSettingsSection, AppearanceSettingsItem>
typealias AppearanceSettingsItemViewModel = SettingsItemViewModel<AppearanceSettingsItem>
