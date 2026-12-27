enum SettingsScreen {
  case category(SettingsCategory, highlight: RootSettings? = nil)
  case mapTheme
  case manageMaps
  case units
  case mobileInternet
  case powerManagement
  case bookmarksTextPlacement
  case appearance
  case voiceInstructions
  case mapTiles
  case drivingAlerts
}

@objcMembers
final class SettingsBuilder: NSObject {
  static func buildRoot() -> UIViewController {
    buildRoot(category: nil, highlight: nil)
  }

  @nonobjc private static func buildRoot(category: SettingsCategory?, highlight: RootSettings?) -> UIViewController {
    let viewController = RootSettingsViewController()
    let presenter = RootSettingsPresenter(viewController: viewController, category: category)
    let interactor = RootSettingsInteractor(category: category, highlight: highlight)
    interactor.presenter = presenter
    presenter.interactor = interactor
    viewController.configure(interactor: interactor)
    return viewController
  }

  /// A link can open Settings while they are already in the stack: go back to them instead of pushing a duplicate.
  static func showRoot(in navigationController: UINavigationController) {
    guard let root = navigationController.viewControllers.first(where: { $0 is RootSettingsViewController })
      as? RootSettingsViewController else {
      navigationController.pushViewController(buildRoot(), animated: true)
      return
    }
    if navigationController.topViewController === root {
      root.highlightRequestedItem()
    } else {
      // Settings highlight the requested setting when they appear.
      navigationController.popToViewController(root, animated: true)
    }
  }

  @nonobjc static func build(_ screen: SettingsScreen) -> UIViewController {
    switch screen {
    case .category(.garage, _):
      return VoltScreens.garage()
    case .category(.about, _):
      return AboutController()
    case .category(let category, let highlight):
      return buildRoot(category: category, highlight: highlight)
    case .mapTheme:
      return buildAppearance(section: .mapTheme)
    case .manageMaps:
      return buildMapDownloader()
    case .units:
      return buildUnits()
    case .mobileInternet:
      return buildMobileInternet()
    case .powerManagement:
      return buildPowerManagement()
    case .bookmarksTextPlacement:
      return buildBookmarksTextPlacement()
    case .appearance:
      return buildAppearance(section: .options)
    case .voiceInstructions:
      return buildTTSSettings()
    case .mapTiles:
      return buildMapTiles()
    case .drivingAlerts:
      return VoltScreens.drivingAlerts()
    }
  }

  static func buildMapDownloader() -> UIViewController {
    let viewController = UIStoryboard(name: "Main", bundle: nil)
      .instantiateViewController(ofType: DownloadMapsViewController.self)
    viewController.mode = .downloaded
    return viewController
  }

  static func buildMapTiles() -> UIViewController {
    let viewController = MapTilesSettingsViewController()
    let presenter = MapTilesSettingsPresenter(viewController: viewController)
    let interactor = MapTilesSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildMobileInternet() -> UIViewController {
    let viewController = MobileInternetSettingsViewController()
    let presenter = MobileInternetSettingsPresenter(viewController: viewController)
    let interactor = MobileInternetSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildUnits() -> UIViewController {
    let viewController = UnitsSettingsViewController()
    let presenter = UnitsSettingsPresenter(viewController: viewController)
    let interactor = UnitsSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildPowerManagement() -> UIViewController {
    let viewController = PowerManagementSettingsViewController()
    let presenter = PowerManagementSettingsPresenter(viewController: viewController)
    let interactor = PowerManagementSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildRoutingOptions(routerType: MWMRouterType) -> UIViewController {
    let viewController = RoutingOptionsSettingsViewController()
    let presenter = RoutingOptionsSettingsPresenter(viewController: viewController)
    let interactor = RoutingOptionsSettingsInteractor(routerType: routerType)
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildBookmarksTextPlacement() -> UIViewController {
    let viewController = BookmarksTextPlacementSettingsViewController()
    let presenter = BookmarksTextPlacementSettingsPresenter(viewController: viewController)
    let interactor = BookmarksTextPlacementSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  @nonobjc static func buildAppearance(section: AppearanceSettingsSection) -> UIViewController {
    let viewController = AppearanceSettingsViewController()
    let presenter = AppearanceSettingsPresenter(viewController: viewController, section: section)
    let interactor = AppearanceSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildTTSSettings() -> UIViewController {
    let viewController = TTSSettingsViewController()
    let presenter = TTSSettingsPresenter(viewController: viewController)
    let interactor = TTSSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildTTSLanguage() -> UIViewController {
    let viewController = TTSLanguageSettingsViewController()
    let presenter = TTSLanguageSettingsPresenter(viewController: viewController)
    let interactor = TTSLanguageSettingsInteractor()
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }

  static func buildTTSVoice(_ language: TTSLanguage) -> UIViewController {
    let viewController = TTSVoiceSettingsViewController()
    let presenter = TTSVoiceSettingsPresenter(viewController: viewController)
    let interactor = TTSVoiceSettingsInteractor(language: language)
    interactor.presenter = presenter
    viewController.configure(interactor: interactor)
    return viewController
  }
}
