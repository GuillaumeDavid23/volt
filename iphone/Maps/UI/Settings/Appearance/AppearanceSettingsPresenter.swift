final class AppearanceSettingsPresenter {
  private weak var viewController: AppearanceSettingsViewController?

  private let section: AppearanceSettingsSection

  init(viewController: AppearanceSettingsViewController, section: AppearanceSettingsSection) {
    self.viewController = viewController
    self.section = section
  }

  func present(_ state: AppearanceSettingsState,
               animatingDifferences: Bool = true) {
    viewController?.display(SettingsViewModel(title: (section == .mapTheme ? RootSettings.mapTheme : .appearance).title,
                                              sections: sections(from: state),
                                              animatingDifferences: animatingDifferences))
  }

  private func sections(from state: AppearanceSettingsState) -> [AppearanceSettingsSectionViewModel] {
    let items = switch section {
    case .options: MWMTheme.settingsOptions.map { item($0, state: state) }
    case .mapTheme: VoltMapTheme.allCases.map { item($0, state: state) }
    }
    return [SettingsSectionViewModel(section: section, items: items)]
  }

  private func item(_ theme: MWMTheme, state: AppearanceSettingsState) -> AppearanceSettingsItemViewModel {
    SettingsItemViewModel(item: .theme(theme),
                          title: theme.title,
                          kind: .selectable(isSelected: theme == state.theme))
  }

  private func item(_ mapTheme: VoltMapTheme, state: AppearanceSettingsState) -> AppearanceSettingsItemViewModel {
    SettingsItemViewModel(item: .mapTheme(mapTheme),
                          title: mapTheme.title,
                          kind: .selectable(isSelected: mapTheme == state.mapTheme))
  }
}
