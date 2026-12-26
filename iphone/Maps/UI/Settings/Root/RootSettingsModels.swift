/// VoltNav: the entries of the settings of Android, in the same order and with the same names (prefs_main.xml).
/// An entry whose functions do not exist on iPhone yet is not shown: charging and costs.
enum SettingsCategory: String, CaseIterable, Hashable {
  case garage
  case navigation
  case display
  case privacy
  case about

  var title: String {
    switch self {
    case .garage: VoltString("volt_cat_garage")
    case .navigation: VoltString("volt_cat_navigation_voice")
    case .display: VoltString("volt_cat_maps_display")
    case .privacy: VoltString("volt_cat_data_privacy")
    case .about: VoltString("volt_cat_about_support")
    }
  }

  /// What the entry holds, from its own sections.
  var summary: String {
    switch self {
    case .garage: VoltString("volt_garage_summary")
    case .about: VoltString("volt_about_row_title")
    default: sections.compactMap(\.title).joined(separator: ", ")
    }
  }

  var symbolName: String {
    switch self {
    case .garage: "car.fill"
    case .navigation: "location.north.fill"
    case .display: "map.fill"
    case .privacy: "hand.raised.fill"
    case .about: "info"
    }
  }

  var sections: [RootSettingsSection] {
    switch self {
    case .navigation: [.route, .guidance, .screen, .voice, .notifications]
    case .display: [.downloads, .appearance, .labels, .layers]
    case .privacy: [.policy, .testers, .data, .diagnostics, .network]
    case .garage, .about: []
    }
  }
}

enum RootSettingsSection: String, Hashable {
  case categories
  case route
  case guidance
  case screen
  case voice
  case notifications
  case downloads
  case appearance
  case labels
  case layers
  case policy
  case testers
  case data
  case diagnostics
  case network
}

enum RootSettings: Hashable {
  case category(SettingsCategory)
  case units
  case zoomButtons
  case buildings3D
  case autoDownload
  case showDownloadedRegions
  case mobileInternet
  case powerManagement
  case bookmarksTextPlacement
  case largeFont
  case transliteration
  case appearance
  case iCloud
  case mapTiles
  case logging
  case perspectiveView
  case autoZoom
  case voiceInstructions
  case routingOptions
  case avoidAreas
  case drivingAlerts
  case searchHistory
  case mapTheme
  case manageMaps
  case nearbyMaps
  case searchPacks
  case privacyPolicy
  case deleteData
  case profile
  case testers
  case weatherOnline
}

extension RootSettingsSection {
  var title: String? {
    switch self {
    case .categories, .policy: nil
    case .route: VoltString("volt_section_route")
    case .guidance: VoltString("volt_section_guidance")
    case .screen: VoltString("volt_section_screen")
    case .voice: VoltString("volt_cat_voice")
    case .notifications: VoltString("volt_cat_notifications")
    case .downloads: VoltString("volt_section_downloads")
    case .appearance: VoltString("volt_section_appearance")
    case .labels: VoltString("volt_section_labels")
    case .layers: VoltString("volt_section_layers")
    case .testers: VoltString("volt_section_test_tools")
    case .data: VoltString("volt_section_data")
    case .diagnostics: VoltString("volt_section_diagnostics")
    case .network: VoltString("volt_section_network")
    }
  }

  var footer: String? {
    self == .diagnostics ? L("enable_logging_warning_message") : nil
  }
}

extension RootSettings {
  var title: String {
    switch self {
    case .category(let category): return category.title
    case .units: return L("measurement_units")
    case .zoomButtons: return L("pref_zoom_title")
    case .buildings3D: return L("pref_map_3d_buildings_title")
    case .autoDownload: return L("autodownload")
    case .showDownloadedRegions: return L("show_downloaded_regions")
    case .mobileInternet: return L("mobile_data")
    case .powerManagement: return L("power_managment_title")
    case .bookmarksTextPlacement: return L("bookmarks_text_placement_title")
    case .largeFont: return L("big_font")
    case .transliteration: return L("transliteration_title")
    case .appearance: return L("pref_appearance_title")
    case .iCloud: return "iCloud Synchronization (Beta)"
    case .mapTiles: return L("pref_bg_tiles_title")
    case .logging: return L("enable_logging")
    case .perspectiveView: return L("pref_map_3d_title")
    case .autoZoom: return L("pref_map_auto_zoom")
    case .voiceInstructions: return L("pref_tts_enable_title")
    case .routingOptions: return L("driving_options_title")
    case .avoidAreas: return VoltString("volt_avoid_title")
    case .drivingAlerts: return VoltString("volt_alerts_title")
    case .searchHistory: return L("search_history_title")
    case .mapTheme: return VoltString("volt_map_theme_title")
    case .manageMaps: return VoltString("volt_manage_maps_title")
    case .nearbyMaps: return VoltString("volt_nearby_title")
    case .searchPacks: return VoltString("volt_places_title")
    case .privacyPolicy: return VoltString("volt_privacy_policy_title")
    case .deleteData: return VoltString("volt_delete_data_title")
    case .profile: return VoltString("volt_profile_title")
    case .testers: return VoltString("volt_testers_title")
    case .weatherOnline: return VoltString("volt_weather_online_title")
    }
  }
}

extension RootSettings {
  var screen: SettingsScreen? {
    switch self {
    case .category(let category): return .category(category)
    case .mapTheme: return .mapTheme
    case .manageMaps: return .manageMaps
    case .units: return .units
    case .mobileInternet: return .mobileInternet
    case .powerManagement: return .powerManagement
    case .bookmarksTextPlacement: return .bookmarksTextPlacement
    case .appearance: return .appearance
    case .voiceInstructions: return .voiceInstructions
    case .mapTiles: return .mapTiles
    case .drivingAlerts: return .drivingAlerts
    case .routingOptions,
         .avoidAreas,
         .nearbyMaps,
         .searchPacks,
         .privacyPolicy,
         .deleteData,
         .profile,
         .testers,
         .weatherOnline,
         .zoomButtons,
         .buildings3D,
         .autoDownload,
         .showDownloadedRegions,
         .largeFont,
         .transliteration,
         .iCloud,
         .logging,
         .perspectiveView,
         .autoZoom,
         .searchHistory:
      return nil
    }
  }
}

extension Placement {
  var title: String {
    switch self {
    case .none: return L("hide")
    case .right: return L("show_to_the_right")
    case .bottom: return L("show_at_the_bottom")
    @unknown default: return ""
    }
  }
}

extension MWMTheme {
  var title: String {
    switch self {
    case .vehicleDay, .day: return L("pref_appearance_light")
    case .vehicleNight, .night: return L("pref_appearance_dark")
    case .auto: return L("auto")
    @unknown default: return ""
    }
  }
}

extension Units {
  var title: String {
    switch self {
    case .metric: return L("kilometres")
    case .imperial: return L("miles")
    @unknown default: return ""
    }
  }
}

extension MWMSettingsPowerManagement {
  var title: String? {
    switch self {
    case .normal: return L("power_managment_setting_never")
    case .economyMaximum: return L("power_managment_setting_manual_max")
    case .auto: return L("power_managment_setting_auto")
    case .none, .economyMedium: return nil
    @unknown default: return nil
    }
  }
}

extension SettingsItemViewModel where Item == RootSettings {
  init(setting: RootSettings, detail: String? = nil, kind: SettingsItemKind) {
    item = setting
    title = setting.title
    self.detail = detail
    self.kind = kind
  }
}

extension SettingsSectionViewModel where Section == RootSettingsSection, Item == RootSettings {
  init(section: RootSettingsSection, items: [SettingsItemViewModel<RootSettings>]) {
    self.section = section
    header = section.title
    footer = section.footer
    self.items = items
  }
}

struct RootSettingsState {
  let measurementUnits: Units
  let zoomButtonsEnabled: Bool
  let buildings3DEnabled: Bool
  let buildings3DEditable: Bool
  let autoDownloadEnabled: Bool
  let showDownloadedRegions: Bool
  let mobileInternetPermission: MWMNetworkPolicyPermission
  let powerManagement: MWMSettingsPowerManagement
  let bookmarksTextPlacement: Placement
  let largeFontSize: Bool
  let transliteration: Bool
  let theme: MWMTheme
  let mapTheme: VoltMapTheme
  let iCloudSynchronizationEnabled: Bool
  let iCloudSynchronizationState: SynchronizationManagerState?
  let map3DEnabled: Bool
  let autoZoomEnabled: Bool
  let ttsEnabled: Bool
  let fileLoggingEnabled: Bool
  let logFileSize: UInt64
  let searchHistoryEnabled: Bool
  let weatherOnline: Bool
  /// What the rows of the profile and of the tester programme say.
  let profile: String
  let testers: String
}

typealias RootSettingsViewController = SettingsViewController<RootSettingsSection, RootSettings>
typealias RootSettingsSectionViewModel = SettingsSectionViewModel<RootSettingsSection, RootSettings>
typealias RootSettingsItemViewModel = SettingsItemViewModel<RootSettings>
