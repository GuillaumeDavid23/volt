final class AppearanceSettingsInteractor {
  var presenter: AppearanceSettingsPresenter?

  private let settings: Settings.Type

  init(settings: Settings.Type = Settings.self) {
    self.settings = settings
  }

  func loadSettings() {
    present(AppearanceSettingsState(theme: settings.theme().settingsTheme,
                                    mapTheme: VoltMapTheme(rawValue: settings.mapTheme()) ?? .clarte),
            animatingDifferences: false)
  }

  private func select(_ item: AppearanceSettingsItem) {
    switch item {
    case .theme(let theme): settings.setTheme(theme)
    case .mapTheme(let mapTheme): settings.setMapTheme(mapTheme.rawValue)
    }
    loadSettings()
  }

  private func present(_ state: AppearanceSettingsState, animatingDifferences: Bool = true) {
    presenter?.present(state, animatingDifferences: animatingDifferences)
  }
}

extension AppearanceSettingsInteractor: SettingsViewControllerInteractor {
  typealias Section = AppearanceSettingsSection
  typealias Item = AppearanceSettingsItem

  func handle(_ action: SettingsViewControllerAction<AppearanceSettingsItem>) {
    switch action {
    case .didLoad:
      loadSettings()
    case .didSelect(let item):
      select(item)
    default:
      break
    }
  }
}
