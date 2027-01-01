final class RootSettingsPresenter {
  private weak var viewController: RootSettingsViewController?
  /// None on the first screen, which lists the categories.
  private let category: SettingsCategory?
  weak var interactor: RootSettingsInteractor?

  init(viewController: RootSettingsViewController, category: SettingsCategory? = nil) {
    self.viewController = viewController
    self.category = category
  }

  func presentSettings(_ state: RootSettingsState,
                       reconfiguredItems: [RootSettings] = [],
                       animatingDifferences: Bool = true) {
    viewController?.display(SettingsViewModel(title: category?.title ?? L("settings"),
                                              sections: buildSections(from: state),
                                              reconfiguredItems: reconfiguredItems,
                                              animatingDifferences: animatingDifferences))
  }

  func present(_ screen: SettingsScreen) {
    viewController?.display(screen)
  }

  func presentPrivacyPolicy() {
    viewController?.openUrl(AppConstants.siteURL + "confidentialite/")
  }

  func presentRoutingProfiles() {
    let alert = UIAlertController(title: L("driving_options_title"), message: nil, preferredStyle: .alert)
    for type in MWMRouterType.allCases where !RoutingOptions(routerType: type).supportedOptions.isEmpty {
      alert.addAction(UIAlertAction(title: type.routingOptionsTitle, style: .default) { [weak self] _ in
        let controller = SettingsBuilder.buildRoutingOptions(routerType: type)
        self?.viewController?.navigationController?.pushViewController(controller, animated: true)
      })
    }
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    viewController?.display(alert)
  }

  func present3dBuildingsDisabledAlert() {
    let alert = UIAlertController(title: L("pref_map_3d_buildings_title"),
                                  message: L("pref_map_3d_buildings_disabled_summary"),
                                  preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: "OK", style: .default))
    viewController?.display(alert)
  }

  func presentICloudSynchronizationEnablingAlert(canBackup: Bool) {
    let alert = UIAlertController(title: L("enable_icloud_synchronization_title"),
                                  message: L("enable_icloud_synchronization_message"),
                                  preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel) { [weak self] _ in
      self?.interactor?.cancelICloudSynchronization()
    })
    if canBackup {
      alert.addAction(UIAlertAction(title: L("backup"), style: .default) { [weak self] _ in
        self?.interactor?.backupBeforeICloudSynchronization()
      })
    }
    alert.addAction(UIAlertAction(title: L("enable"), style: .default) { [weak self] _ in
      self?.interactor?.confirmICloudSynchronization()
    })
    viewController?.display(alert)
  }

  func presentICloudDisabledAlert() {
    let alert = UIAlertController(title: L("icloud_disabled_title"),
                                  message: L("icloud_disabled_message"),
                                  preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: L("ok"), style: .cancel))
    viewController?.display(alert)
  }

  func presentBookmarkBackupShare(url: URL) {
    viewController?.displayBookmarkBackupShare(message: L("share_bookmarks_email_body"),
                                               url: url)
  }

  func presentBookmarkBackupEmptyError() {
    let alert = UIAlertController(title: L("bookmarks_error_title_share_empty"),
                                  message: nil,
                                  preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: L("ok"), style: .default))
    viewController?.display(alert)
  }

  func presentBookmarkBackupError() {
    let alert = UIAlertController(title: L("dialog_routing_system_error"),
                                  message: nil,
                                  preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: L("ok"), style: .default))
    viewController?.display(alert)
  }

  func presentHighlight(_ setting: RootSettings) {
    viewController?.displayHighlight(setting)
  }

  private func buildSections(from state: RootSettingsState) -> [RootSettingsSectionViewModel] {
    guard let category else {
      let items = SettingsCategory.allCases.map { category in
        RootSettingsItemViewModel(setting: .category(category),
                                  detail: category.summary,
                                  kind: .category(symbolName: category.symbolName))
      }
      return [SettingsSectionViewModel(section: .categories, items: items)]
    }
    return category.sections.map { SettingsSectionViewModel(section: $0, items: items($0, state)) }
  }

  private func items(_ section: RootSettingsSection, _ state: RootSettingsState) -> [RootSettingsItemViewModel] {
    switch section {
    case .categories:
      return []
    case .route:
      return [link(.routingOptions),
              link(.avoidAreas, detail: VoltString("volt_avoid_summary"))]
    case .guidance:
      return [switcher(.autoZoom, isOn: state.autoZoomEnabled),
              switcher(.perspectiveView, isOn: state.map3DEnabled)]
    case .screen:
      return [link(.powerManagement, detail: state.powerManagement.title)]
    case .voice:
      return [link(.voiceInstructions, detail: state.ttsEnabled ? L("on") : L("off"))]
    case .notifications:
      return [link(.drivingAlerts, detail: VoltString("volt_alerts_enabled_summary"))]
    case .downloads:
      return [link(.manageMaps),
              link(.nearbyMaps, detail: VoltString("volt_nearby_summary")),
              link(.searchPacks, detail: VoltString("volt_places_summary")),
              switcher(.autoDownload, isOn: state.autoDownloadEnabled),
              switcher(.showDownloadedRegions, isOn: state.showDownloadedRegions)]
    case .appearance:
      return [link(.mapTheme, detail: state.mapTheme.title),
              link(.appearance, detail: state.theme.title),
              switcher(.buildings3D,
                       isOn: state.buildings3DEditable && state.buildings3DEnabled,
                       isEnabled: state.buildings3DEditable),
              switcher(.zoomButtons, isOn: state.zoomButtonsEnabled)]
    case .labels:
      return [link(.units, detail: state.measurementUnits.title),
              switcher(.largeFont, isOn: state.largeFontSize),
              switcher(.transliteration, isOn: state.transliteration),
              link(.bookmarksTextPlacement, detail: state.bookmarksTextPlacement.title)]
    case .layers:
      return [link(.mapTiles)]
    case .policy:
      return [link(.privacyPolicy), link(.deleteData, detail: VoltString("volt_delete_data_summary"))]
    case .testers:
      return [link(.profile, detail: state.profile), link(.testers, detail: state.testers)]
    case .data:
      return [switcher(.searchHistory, isOn: state.searchHistoryEnabled),
              SettingsItemViewModel(setting: .iCloud, kind: iCloudItemKind(state))]
    case .diagnostics:
      return [switcher(.logging, detail: logFileDetail(state.logFileSize), isOn: state.fileLoggingEnabled)]
    case .network:
      return [link(.mobileInternet, detail: MobileInternetSetting(permission: state.mobileInternetPermission).title),
              switcher(.weatherOnline, detail: VoltString("volt_weather_online_summary"), isOn: state.weatherOnline)]
    }
  }

  private func link(_ setting: RootSettings, detail: String? = nil) -> RootSettingsItemViewModel {
    SettingsItemViewModel(setting: setting, detail: detail, kind: .link)
  }

  private func switcher(_ setting: RootSettings, detail: String? = nil, isOn: Bool,
                        isEnabled: Bool = true) -> RootSettingsItemViewModel {
    SettingsItemViewModel(setting: setting, detail: detail, kind: .switcher(isOn: isOn, isEnabled: isEnabled))
  }

  private func iCloudItemKind(_ state: RootSettingsState) -> SettingsItemKind {
    .iCloudSwitcher(isOn: state.iCloudSynchronizationEnabled,
                    isAvailable: state.iCloudSynchronizationState?.isAvailable ?? true,
                    errorDescription: state.iCloudSynchronizationState?.error?.localizedDescription)
  }

  private func logFileDetail(_ size: UInt64) -> String? {
    size == 0 ? nil : String(format: L("log_file_size"), formattedSize(size))
  }
}
