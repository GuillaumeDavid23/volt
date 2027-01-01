import UIKit
import VoltEvCore

@objc(MainSceneDelegate)
final class MainSceneDelegate: UIResponder, UIWindowSceneDelegate {
  var window: UIWindow? {
    get { MapsAppDelegate.theApp().window }
    set { MapsAppDelegate.theApp().window = newValue }
  }

  func scene(_ scene: UIScene,
             willConnectTo _: UISceneSession,
             options connectionOptions: UIScene.ConnectionOptions) {
    guard let windowScene = scene as? UIWindowScene else {
      assertionFailure("Main scene is not a UIWindowScene.")
      return
    }
    let app = MapsAppDelegate.theApp()

    // Build the window around the single shared root navigation controller. On a CarPlay-first cold
    // launch CarPlayService may have already created it (so the map could render on the head unit);
    // reusing it here keeps one MapViewController and one Drape engine across both scenes instead of
    // instantiating a second map. We create the window explicitly (no UISceneStoryboardFile) so the
    // system does not auto-load a duplicate MapViewController from the storyboard. The manifest does
    // not enable multiple scenes, so this is the only phone window; a reconnect after a disconnect
    // re-hosts the same navigation controller.
    let sceneWindow = UIWindow(windowScene: windowScene)
    window = sceneWindow
    sceneWindow.rootViewController = app.mainNavigationController

    // File URLs must be imported synchronously while their security-scoped resources are available.
    // Keep the last non-file URL before showing the window because makeKeyAndVisible() can trigger the
    // map's appearance callbacks, and MapViewController.viewDidAppear handles the pending cold-launch link.
    // In practice the set always holds a single URL: iOS delivers one link per call.
    for context in connectionOptions.urlContexts {
      if context.url.isFileURL {
        _ = DeepLinkHandler.shared.applicationDidOpenUrl(context.url, openInPlace: context.options.openInPlace)
      } else if !CarPlayService.shared.handleOpenCarPlayURL(context.url) {
        DeepLinkHandler.shared.prepareForColdLaunch(url: context.url)
      }
    }
    for userActivity in connectionOptions.userActivities
      where userActivity.activityType == NSUserActivityTypeBrowsingWeb {
      if let url = userActivity.webpageURL {
        DeepLinkHandler.shared.prepareForColdLaunch(universalLink: url)
      }
    }
#if DEBUG
    DebugScreens.open()
#endif
    // The launch-time invalidation runs before an app window exists, so refresh again to apply its style.
    ThemeManager.invalidate()
    sceneWindow.makeKeyAndVisible()

    // CarPlay may connect before the phone window. Reconcile the phone/car map placement now that the
    // device display is available.
    CarPlayService.shared.phoneSceneDidConnect()

    // Route the remaining cold-launch payloads delivered via the scene.
    for userActivity in connectionOptions.userActivities
      where userActivity.activityType != NSUserActivityTypeBrowsingWeb || userActivity.webpageURL == nil {
      self.scene(scene, continue: userActivity)
    }
    if let shortcutItem = connectionOptions.shortcutItem {
      self.windowScene(windowScene, performActionFor: shortcutItem, completionHandler: { _ in })
    }
  }

  func sceneDidDisconnect(_: UIScene) {
    // The shared navigation controller and the map outlive the window (CarPlay may still show it).
    CarPlayService.shared.phoneSceneDidDisconnect()
    window = nil
  }

  // Activation and background transitions are handled app-wide by MapsAppDelegate through the
  // UIApplication notifications; forwarding them per scene would background the framework while
  // CarPlay keeps the app in the foreground.

  // MARK: - URL / user activity / shortcut forwarding

  func scene(_: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
    for context in URLContexts where !CarPlayService.shared.handleOpenCarPlayURL(context.url) {
      _ = DeepLinkHandler.shared.applicationDidOpenUrl(context.url, openInPlace: context.options.openInPlace)
    }
  }

  func scene(_: UIScene, continue userActivity: NSUserActivity) {
    _ = MapsAppDelegate.theApp().handleUserActivity(userActivity)
  }

  func windowScene(_: UIWindowScene,
                   performActionFor shortcutItem: UIApplicationShortcutItem,
                   completionHandler: @escaping (Bool) -> Void) {
    MapsAppDelegate.theApp().handleShortcutItem(shortcutItem, completionHandler: completionHandler)
  }
}

#if DEBUG
/// Opens the screens photographed by the iOS workflow (tools/volt/ios_screens.sh), from variables of the environment.
private enum DebugScreens {
  static func open() {
    let environment = ProcessInfo.processInfo.environment
    // The screen of the first run to show, from 1; else the map.
    let run = VoltVehicles.shared.firstRun
    if let page = environment["VOLT_FIRST_RUN"].flatMap(Int.init) {
      DispatchQueue.main.asyncAfter(deadline: .now() + 10) { (1 ..< page).forEach { _ in run.next() } }
    } else {
      run.finish()
    }
    if let url = environment["VOLT_OPEN_URL"].flatMap(URL.init(string:)) {
      DeepLinkHandler.shared.prepareForColdLaunch(url: url)
    }
    // "model,battery level": a car of the catalogue, unless the garage already has one.
    let car = environment["VOLT_GARAGE"]?.split(separator: ",").map(String.init) ?? []
    if car.count == 2, let percent = Int(car[1]) {
      Task { @MainActor in
        let garage = VoltVehicles.shared
        if garage.vehicles.isEmpty, let choice = await garage.catalog.value?.search(query: car[0]).first {
          garage.add(choice)
        }
        garage.enterLevel(percent)
      }
    }
    // A category of the settings, or the choice of the map theme.
    let settings = environment["VOLT_OPEN_SETTINGS"]
    let settingsScreen: SettingsScreen? = settings == "theme" ? .mapTheme : settings == "alerts" ? .drivingAlerts :
      settings.flatMap(SettingsCategory.init(rawValue:)).map { SettingsScreen.category($0) }
    if let settingsScreen {
      DispatchQueue.main.asyncAfter(deadline: .now() + 10) {
        MapsAppDelegate.theApp().mainNavigationController
          .pushViewController(SettingsBuilder.build(settingsScreen), animated: false)
      }
    }
    if let screen = environment["VOLT_OPEN_SCREEN"] {
      DispatchQueue.main.asyncAfter(deadline: .now() + 10) {
        switch screen {
        case "search": MapViewController.shared()?.searchManager.startSearching(isRouting: false)
        case "level": VoltScreens.openLevel()
        case "nearest": VoltScreens.openNearest(.charger)
        case "picker": VoltScreens.openPicker()
        // Once the route and its charges are there.
        case "trip": DispatchQueue.main.asyncAfter(deadline: .now() + 25) { VoltScreens.openTripPlan() }
        case "vehicle": VoltVehicles.shared.activeVehicle.map(VoltScreens.openForm)
        case "profile": VoltScreens.openProfile()
        case "testers": VoltScreens.openTesters()
        case "report": VoltScreens.openReport(nil)
        case "nearby": VoltScreens.openNearbyMaps()
        case "packs": VoltScreens.openSearchPacks()
        case "avoid": VoltScreens.openAvoidAreas()
        case "avoidform": VoltScreens.openAvoidForm()
        case "stay": DispatchQueue.main.asyncAfter(deadline: .now() + 25) { VoltScreens.openStay() }
        case "charge": VoltScreens.openCharge()
        case "note": VoltScreens.openTripNote(PhoneEndedTrip(id: nil, endMs: Int64(Date().timeIntervalSince1970 * 1000),
                                                             minutes: 42, km: 38, recalculations: 1, marks: 0))
        case "notes": VoltScreens.openTripNotes()
        case "charging":
          _ = VoltVehicles.shared.charge.start(PhoneChargePower(isFast: true, kw: 100), target: 80)
          VoltScreens.openCharge()
        case "options": MapViewController.shared()?.openDrivingOptions()
        case "places": MapViewController.shared()?.bookmarksCoordinator.open()
        default: MapsAppDelegate.theApp().mainNavigationController
          .pushViewController(SettingsBuilder.build(.manageMaps), animated: false)
        }
      }
    }
    // "latitude,longitude": guidance from the simulated position.
    let guideTo = environment["VOLT_GUIDE_TO"]?.split(separator: ",").compactMap { Double($0) } ?? []
    if guideTo.count == 2 {
      let mercatorY = log(tan(.pi / 4 + guideTo[0] * .pi / 360)) * 180 / .pi
      DispatchQueue.main.asyncAfter(deadline: .now() + 15) {
        Settings.setRoutingDisclaimerApproved()
        MWMRouter.build(to: MWMRoutePoint(cgPoint: CGPoint(x: guideTo[1], y: mercatorY),
                                          title: "Destination", subtitle: nil, type: .finish, intermediateIndex: 0),
                        bestRouter: false)
      }
      DispatchQueue.main.asyncAfter(deadline: .now() + 35) { MWMRouter.startRouting() }
    }
  }
}
#endif
