import Combine
import SwiftUI
import VoltEvCore

/// Opens the VoltNav screens written with SwiftUI from the map, the settings and each other.
enum VoltScreens {
  static func garage() -> UIViewController {
    host(GarageView(garage: .shared), title: VoltString("volt_garage_title"))
  }

  static func drivingAlerts() -> UIViewController {
    host(DrivingAlertsView(garage: .shared), title: VoltString("volt_alerts_title"))
  }

  static func openGarage() {
    push(garage())
  }

  static func openPicker() {
    push(host(VehiclePickerView(garage: .shared), title: VoltString("volt_garage_add_title")))
  }

  static func openManualForm() {
    push(host(VehicleFormView(garage: .shared, vehicle: nil), title: VoltString("volt_garage_other")))
  }

  static func openForm(_ vehicle: PhoneVehicle) {
    push(host(VehicleFormView(garage: .shared, vehicle: vehicle), title: vehicle.name))
  }

  /// Asks for the energy left in the active car: its battery, or the tank of a car without one.
  static func openLevel() {
    guard let vehicle = VoltVehicles.shared.activeVehicle else { return openPicker() }
    if vehicle.powertrain.hasBattery {
      let title = "\(VoltString("volt_vehicle_battery")) · \(vehicle.name)"
      presentSheet(host(BatteryLevelView(garage: .shared), title: title))
    } else {
      openFuel(vehicle)
    }
  }

  // MARK: - Charge

  /// With what the plan says of the charger where the car stands.
  static func openCharge() {
    guard let navigation, navigation.view.window != nil, navigation.presentedViewController == nil else {
      return DispatchQueue.main.asyncAfter(deadline: .now() + 0.5, execute: openCharge)
    }
    let garage = VoltVehicles.shared
    let view = ChargeView(garage: garage, offer: garage.charge.offer)
    presentSheet(host(view, title: VoltString("volt_charge_title")))
  }

  /// What the rest of the guidance becomes after a charge. Its stops only change when the driver says so.
  static func tell(_ replan: PhoneReplan, chargeMore: @escaping () -> Void) {
    guard let navigation, navigation.view.window != nil, navigation.presentedViewController == nil else {
      return DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { tell(replan, chargeMore: chargeMore) }
    }
    let alert = UIAlertController(title: VoltString("volt_replan_title"), message: VoltTexts.rest(replan),
                                  preferredStyle: .alert)
    if replan.changesStops, !CarPlayService.shared.isCarPlayRoutingActive {
      let title = VoltString(replan.kind == .fewerStops ? "volt_replan_remove" : "volt_replan_update")
      alert.addAction(UIAlertAction(title: title, style: .default) { _ in
        VoltVehicles.shared.prepareAgain()
        Toast.show(withText: VoltString("volt_replan_check_trip"))
      })
      alert.addAction(UIAlertAction(title: VoltString("volt_replan_keep"), style: .cancel))
    } else if replan.kind == .infeasible {
      alert.addAction(UIAlertAction(title: VoltString("volt_replan_charge_more"), style: .default) { _ in
        chargeMore()
        openCharge()
      })
      alert.addAction(UIAlertAction(title: VoltString("volt_replan_close"), style: .cancel))
    } else {
      alert.addAction(UIAlertAction(title: VoltString("volt_replan_ok"), style: .cancel))
    }
    navigation.present(alert, animated: true)
  }

  private static var questions: AnyCancellable?
  private weak static var questionAlert: UIAlertController?

  /// The level after a stop. During a guidance shown in the car, it is asked there.
  static func followQuestions(of charge: VoltCharge) {
    questions = charge.$question.receive(on: DispatchQueue.main).sink { question in
      questionAlert?.dismiss(animated: true)
      questionAlert = nil
      if let question { ask(question, charge) }
    }
  }

  private static func ask(_ question: PhoneLevelQuestion, _ charge: VoltCharge) {
    // Over since, or replaced by a newer one.
    guard charge.question === question, !CarPlayService.shared.isCarPlayRoutingActive else { return }
    guard let navigation, navigation.view.window != nil, navigation.presentedViewController == nil else {
      return DispatchQueue.main.asyncAfter(deadline: .now() + 1) { ask(question, charge) }
    }
    let alert = UIAlertController(title: VoltTexts.question(question), message: nil, preferredStyle: .alert)
    let level = UIAlertAction(title: VoltString(question.isAfterCharge ? "volt_a6_enter_level" : "volt_a6_change_level"),
                              style: .default) { _ in openLevel() }
    if question.isAfterCharge {
      alert.addAction(level)
      alert.addAction(UIAlertAction(title: VoltString("volt_a6_not_charged"), style: .default) { _ in charge.no(question) })
    } else {
      alert.addAction(UIAlertAction(title: VoltString("volt_a6_yes"), style: .default) { _ in charge.yes(question) })
      alert.addAction(level)
    }
    alert.addAction(UIAlertAction(title: VoltString("volt_maps_dl_later"), style: .cancel))
    questionAlert = alert
    navigation.present(alert, animated: true)
  }

  /// The charges of the route being prepared.
  static func openTripPlan() {
    let plan = TripPlanView(charging: VoltVehicles.shared.charging, garage: .shared)
    presentSheet(host(plan, title: VoltString("volt_trip_timeline_title")))
  }

  /// The charge at the destination, and the way back.
  static func openStay() {
    let charging = VoltVehicles.shared.charging
    guard let stay = charging.stay else { return }
    presentSheet(host(StayView(charging: charging, stay: stay, done: closeSheet), title: VoltString("volt_stay_title")))
  }

  /// The interrupted trip, once nothing else is asked at the start of the app. It closes on an answer only.
  static func offerResume() {
    let trip = VoltVehicles.shared.resume
    guard let card = trip.card else { return }
    guard let navigation, navigation.view.window != nil, navigation.presentedViewController == nil else {
      return DispatchQueue.main.asyncAfter(deadline: .now() + 1, execute: offerResume)
    }
    var height: CGFloat = 320
    weak var presentation: UISheetPresentationController?
    let view = ResumeTripView(trip: trip, garage: .shared, first: card) {
      height = $0
      if #available(iOS 16.0, *) { presentation?.animateChanges { presentation?.invalidateDetents() } }
    }
    let sheet = UIHostingController(rootView: view)
    sheet.view.backgroundColor = .whitePrimary
    sheet.view.tintColor = .linkBlue
    sheet.isModalInPresentation = true
    presentation = sheet.sheetPresentationController
    if #available(iOS 16.0, *) {
      presentation?.detents = [.custom { min(height, $0.maximumDetentValue) }]
    } else {
      presentation?.detents = [.medium(), .large()]
    }
    resumeAnswer = trip.$card.filter { $0 == nil }.first().sink { [weak sheet] _ in sheet?.dismiss(animated: true) }
    navigation.present(sheet, animated: true)
  }

  private static var resumeAnswer: AnyCancellable?

  // MARK: - First run

  private weak static var firstRun: UINavigationController?
  private static var firstRunNavigation: FirstRunNavigation?
  private static var firstRunEnd: AnyCancellable?

  /// Presentation, vehicle and maps at the first start. A link or the car goes straight to its own screen.
  static func openFirstRun() {
    let garage = VoltVehicles.shared, run = garage.firstRun
    guard run.step != nil, DeepLinkHandler.shared.url == nil, !CarPlayService.shared.isCarplayActivated else {
      LocationManager.asksLater = false
      return
    }
    guard let navigation, navigation.view.window != nil, navigation.presentedViewController == nil else {
      return DispatchQueue.main.asyncAfter(deadline: .now() + 0.5, execute: openFirstRun)
    }
    let view = FirstRunView(run: run, garage: garage, testers: garage.testers)
    let controller = UINavigationController(rootViewController: host(view, title: ""))
    controller.modalPresentationStyle = .fullScreen
    firstRunNavigation = FirstRunNavigation(run: run, testers: garage.testers)
    controller.delegate = firstRunNavigation
    firstRun = controller
    firstRunEnd = run.$step.filter { $0 == nil }.first().receive(on: DispatchQueue.main).sink { _ in closeFirstRun() }
    navigation.present(controller, animated: false)
  }

  /// The user who passed the maps without giving the position is not asked for it by the map: the position button
  /// and a route will, when it is needed.
  private static func closeFirstRun() {
    firstRunEnd = nil
    firstRunNavigation = nil
    VoltVehicles.shared.firstRun.finish()
    LocationManager.start()
    firstRun?.dismiss(animated: true)
  }

  /// False when the first run is over.
  static func backToFirstRun() -> Bool {
    guard let firstRun else { return false }
    firstRun.popToRootViewController(animated: true)
    return true
  }

  static func openNearbyMaps() {
    let view = NearbyMapsView(testers: VoltVehicles.shared.testers, packs: VoltVehicles.shared.packs) { _ = backToFirstRun() }
    push(host(view, title: VoltString("volt_nearby_title")))
  }

  static func openSearchPacks() {
    push(host(SearchPacksView(packs: VoltVehicles.shared.packs), title: VoltString("volt_places_title")))
  }

  static func openMapList() {
    let list = SettingsBuilder.buildMapDownloader()
    (list as? DownloadMapsViewController)?.mode = .available
    push(list)
  }

  // MARK: - Profile and testers

  static func openProfile() {
    push(host(ProfileView(testers: VoltVehicles.shared.testers), title: VoltString("volt_profile_title")))
  }

  static func openTesters() {
    let garage = VoltVehicles.shared
    let view = TestersView(testers: garage.testers, reports: garage.reports)
    push(host(view, title: VoltString("volt_testers_title")))
  }

  /// [moment]: marked during a trip; nil for now.
  static func openReport(_ moment: PhoneMoment?) {
    let garage = VoltVehicles.shared
    let view = ReportView(testers: garage.testers, reports: garage.reports, marked: moment)
    push(host(view, title: VoltString("volt_testers_report_title")))
  }

  static func openAppeal() {
    presentSheet(host(AppealView(testers: VoltVehicles.shared.testers), title: VoltString("volt_suspended_contest")))
  }

  /// One tap while driving, described on arrival.
  static func markMoment() {
    let garage = VoltVehicles.shared
    garage.reports.mark(context: VoltReportContext.now())
    garage.testers.objectWillChange.send()
    Toast.show(withText: VoltString("volt_testers_mark_done"))
  }

  /// [item]: a file or a text.
  static func share(_ item: Any, done: @escaping () -> Void = {}) {
    let sheet = UIActivityViewController(activityItems: [item], applicationActivities: nil)
    sheet.completionWithItemsHandler = { _, _, _, _ in done() }
    sheet.popoverPresentationController?.sourceView = navigation?.view
    sheet.popoverPresentationController?.sourceRect = navigation?.view.bounds ?? .zero
    present(sheet)
  }

  /// Over whatever is on the screen.
  static func present(_ controller: UIViewController) {
    (navigation?.presentedViewController ?? navigation)?.present(controller, animated: true)
  }

  static func goBack() {
    navigation?.popViewController(animated: true)
  }

  // MARK: - Trip notes

  static func openTripNotes() {
    push(host(TripNotesView(notes: VoltVehicles.shared.notes), title: VoltString("volt_feedback_settings_title")))
  }

  private static var isTripNoteDue = false

  /// Once the guidance is over and the map is back, never while the car guides nor over another question.
  static func askTripNote() {
    guard VoltVehicles.shared.notes.pending != nil, !isTripNoteDue else { return }
    isTripNoteDue = true
    DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
      isTripNoteDue = false
      guard let trip = VoltVehicles.shared.notes.pending, !RoutingManager.routingManager.isRoutingActive,
            UIApplication.shared.applicationState == .active else { return }
      guard let navigation, navigation.view.window != nil, navigation.presentedViewController == nil,
            navigation.viewControllers.count == 1 else { return askTripNote() }
      openTripNote(trip)
    }
  }

  static func openTripNote(_ trip: PhoneEndedTrip) {
    let garage = VoltVehicles.shared
    let view = TripNoteView(notes: garage.notes, testers: garage.testers, trip: trip)
    // Whole: the button that saves would be under the edge of half a screen.
    presentSheet(host(view, title: VoltString("volt_feedback_title")), isWhole: true)
  }

  static func describeMarks() {
    leaveSheet(then: openTesters)
  }

  // MARK: - Areas to avoid

  static func openAvoidAreas() {
    push(host(AvoidAreasView(avoids: VoltVehicles.shared.avoids), title: VoltString("volt_avoid_title")))
  }

  /// Around the centre the map has now.
  static func openAvoidForm() {
    let form = AvoidAreaForm(avoids: VoltVehicles.shared.avoids, center: RoutingManager.routingManager.voltMapCenter)
    push(host(form, title: VoltString("volt_avoid_title")))
  }

  static func avoid(name: String, at coordinate: CLLocationCoordinate2D) {
    guard VoltVehicles.shared.avoids.add(at: coordinate, name: name) else { return }
    Toast.show(withText: VoltString("volt_place_avoid_added", name))
    MWMRouter.updateRoute()
  }

  /// The router crosses a forbidden area only when no other route exists: never left silent.
  static func tellAvoidCrossed() {
    guard !CarPlayService.shared.isCarplayActivated, let navigation, navigation.view.window != nil,
          navigation.presentedViewController == nil else { return }
    let crossed = VoltVehicles.shared.avoids.crossedByRoute()
    guard !crossed.isEmpty else { return }
    let alert = UIAlertController(title: VoltString("volt_avoid_crossed_title"),
                                  message: crossed.map(VoltTexts.crossed).joined(separator: "\n"),
                                  preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: L("ok"), style: .default))
    navigation.present(alert, animated: true)
  }

  // MARK: - Routes

  /// The routes proposed for the trip, compared with their charges.
  static func openRoutes() {
    let list = RouteChoicesView(routes: VoltVehicles.shared.routes, choose: choose)
    presentSheet(host(list, title: VoltString("volt_trip_routes_title")))
  }

  /// A route that does not keep the reserve is only taken once this is said.
  private static func choose(_ route: PhoneRoute) {
    let routes = VoltVehicles.shared.routes
    guard let warning = VoltTexts.warning(route) else {
      routes.choose(route)
      return closeSheet()
    }
    let alert = UIAlertController(title: VoltString("volt_trip_choice_title"), message: warning, preferredStyle: .alert)
    let isBelow = [.belowAtArrival, .belowAtCharger].contains(route.energy)
    alert.addAction(UIAlertAction(title: VoltString(isBelow ? "volt_trip_choice_plan_charge" : "volt_trip_choice_try"),
                                  style: .default) { _ in
        routes.choose(route)
        closeSheet()
      })
    alert.addAction(UIAlertAction(title: VoltString("volt_trip_choice_keep"), style: .cancel))
    present(alert)
  }

  /// The fuel stops of the route being prepared.
  static func openTripFuel() {
    let plan = TripFuelView(refuel: VoltVehicles.shared.refuel, close: closeSheet)
    presentSheet(host(plan, title: VoltString("volt_fuel_tank_left")))
  }

  // MARK: - Places

  /// The nearest chargers or fuel stations, or why the search of the map takes their place.
  static func openNearest(_ kind: PhoneNearestKind) {
    VoltVehicles.shared.nearest.look(kind) { answer in
      switch answer {
      case .noPosition: offerSearch(kind, VoltString("volt_nearest_no_position"))
      case .oldPosition: offerSearch(kind, VoltString("volt_nearest_old_position"))
      case .stops(let stops, _) where stops.isEmpty: search(kind)
      case .stops(let stops, let staleMinutes):
        let list = NearestStopsView(kind: kind, stops: stops, staleMinutes: staleMinutes, go: { stop in
          leaveSheet { route(to: VoltTexts.name(stop), at: .init(latitude: stop.latitude, longitude: stop.longitude)) }
        }, search: { leaveSheet { search(kind) } })
        presentSheet(host(list, title: VoltTexts.count(min(stops.count, Int(PhoneNearest.companion.FIRST)), kind)))
      }
    }
  }

  /// The list that would open is not measured from the driver: said first.
  private static func offerSearch(_ kind: PhoneNearestKind, _ message: String) {
    let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: VoltString("volt_nearest_search_anyway"), style: .default) { _ in search(kind) })
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    navigation?.present(alert, animated: true)
  }

  private static func search(_ kind: PhoneNearestKind) {
    let text = kind == .charger ? VoltString("volt_category_charging") : L("category_fuel")
    MWMMapViewControlsManager.manager()?.search(SearchQuery("\(text) ", source: .category))
  }

  static func route(to place: PhonePlace) {
    route(to: place.name, at: .init(latitude: place.latitude, longitude: place.longitude))
  }

  private static func route(to name: String, at coordinate: CLLocationCoordinate2D) {
    MWMRouter.setType(.vehicle)
    MWMRouter.build(to: RoutingManager.voltDestination(at: coordinate, title: name), bestRouter: false)
  }

  /// Home or Work: here, or how to pick it from the page of a place.
  static func askPlace(_ kind: EvShortcutKind) {
    let title = VoltTexts.title(kind)
    let alert = UIAlertController(title: VoltString("volt_place_set_title", title),
                                  message: VoltString("volt_place_set_hint", title), preferredStyle: .alert)
    if let here = LocationManager.lastLocation()?.coordinate {
      alert.addAction(UIAlertAction(title: VoltString("volt_place_use_position"), style: .default) { _ in
        let today = DateFormatter.localizedString(from: Date(), dateStyle: .short, timeStyle: .none)
        save(kind, name: RoutingManager.voltAddress(at: here) ?? VoltString("volt_place_position_of", today), at: here)
      })
    }
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    navigation?.present(alert, animated: true)
  }

  static func save(_ kind: EvShortcutKind, name: String, at coordinate: CLLocationCoordinate2D) {
    guard VoltVehicles.shared.places.set(kind, name: name, at: coordinate) else { return }
    Toast.show(withText: VoltString("volt_place_saved", VoltTexts.title(kind)))
    if VoltVehicles.shared.activeVehicle?.powertrain == .electric { askCharge(at: kind) }
  }

  /// « Rechargez-vous la voiture ici ? »: how fast, or not at all. The plans of the trips that end there count on it.
  static func askCharge(at kind: EvShortcutKind) {
    let places = VoltVehicles.shared.places
    let alert = UIAlertController(title: VoltString("volt_place_charge_title", VoltTexts.title(kind)), message: nil,
                                  preferredStyle: .alert)
    // Household socket, reinforced socket, then the common wall boxes.
    for kw in [0, 2.3, 3.7, 7.4, 11, 22] {
      let title = kw > 0 ? VoltString("volt_place_charge_kw", VoltTexts.number(kw)) : VoltString("volt_place_charge_none")
      let action = UIAlertAction(title: title, style: .default) { _ in places.setCharge(kind, kw: kw) }
      alert.addAction(action)
      if kw == places.chargeKw(kind) { alert.preferredAction = action }
    }
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    navigation?.present(alert, animated: true)
  }

  static func openFuel(_ vehicle: PhoneVehicle) {
    let title = "\(VoltString("volt_fuel_tank_left")) · \(vehicle.name)"
    presentSheet(host(FuelLevelView(garage: .shared, vehicle: vehicle), title: title))
  }

  /// The active vehicle among the others, from the home bar. With a single one, its garage.
  static func chooseVehicle(from view: UIView) {
    let vehicles = VoltVehicles.shared.vehicles
    guard vehicles.count > 1 else { return vehicles.isEmpty ? openPicker() : openGarage() }
    let sheet = UIAlertController(title: VoltString("volt_home_vehicle_choose_title"), message: nil,
                                  preferredStyle: .actionSheet)
    for vehicle in vehicles {
      let title = vehicle.active ? "✓ \(vehicle.name)" : vehicle.name
      sheet.addAction(UIAlertAction(title: title, style: .default) { _ in select(vehicle) })
    }
    sheet.addAction(UIAlertAction(title: VoltString("volt_route_vehicle_manage"), style: .default) { _ in openGarage() })
    sheet.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    sheet.popoverPresentationController?.sourceView = view
    sheet.popoverPresentationController?.sourceRect = view.bounds
    navigation?.present(sheet, animated: true)
  }

  /// During the guidance the level, the range and the trip change with the car: the driver confirms.
  static func select(_ vehicle: PhoneVehicle) {
    guard !vehicle.active else { return }
    guard RoutingManager.routingManager.isOnRoute else { return VoltVehicles.shared.select(vehicle) }
    let alert = UIAlertController(title: VoltString("volt_garage_switch_title"),
                                  message: VoltString("volt_garage_switch_text"), preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: VoltString("volt_garage_switch_confirm"), style: .default) { _ in
      VoltVehicles.shared.select(vehicle)
    })
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    navigation?.present(alert, animated: true)
  }

  /// Back to the garage once a car is added, changed or deleted, or to the map when it was asked from there.
  static func leaveForm() {
    guard let navigation else { return }
    let isGarage = { (controller: UIViewController) in (controller as? VoltHostController)?.content is UIHostingController<GarageView> }
    if let garage = navigation.viewControllers.last(where: isGarage) {
      navigation.popToViewController(garage, animated: true)
    } else {
      navigation.popToRootViewController(animated: true)
    }
  }

  static func closeSheet() {
    leaveSheet()
  }

  private static func leaveSheet(then next: (() -> Void)? = nil) {
    navigation?.dismiss(animated: true, completion: next)
  }

  private static var navigation: UINavigationController? {
    firstRun ?? MapsAppDelegate.theApp().mainNavigationController
  }

  private static func host(_ view: some View, title: String) -> UIViewController {
    VoltHostController(UIHostingController(rootView: view), title: title)
  }

  private static func push(_ controller: UIViewController) {
    navigation?.pushViewController(controller, animated: true)
  }

  private static func presentSheet(_ controller: UIViewController, isWhole: Bool = false) {
    let sheet = UINavigationController(rootViewController: controller)
    controller.navigationItem.rightBarButtonItem = UIBarButtonItem(systemItem: .close, primaryAction: UIAction { _ in
      closeSheet()
    })
    sheet.sheetPresentationController?.detents = isWhole ? [.large()] : [.medium(), .large()]
    navigation?.present(sheet, animated: true)
  }
}

/// A SwiftUI screen among the others: the navigation of the app only accepts its own controllers.
final class VoltHostController: MWMViewController {
  let content: UIViewController

  init(_ content: UIViewController, title: String) {
    self.content = content
    super.init(nibName: nil, bundle: nil)
    self.title = title
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    // Without it, the sheets of iOS 26 let the map through.
    content.view.backgroundColor = .whitePrimary
    addChild(content)
    content.view.frame = view.bounds
    content.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    content.view.tintColor = .linkBlue
    view.addSubview(content.view)
    content.didMove(toParent: self)
  }
}

extension Color {
  static let voltBrand = Color(UIColor.linkBlue)
  static let voltText = Color(UIColor.blackPrimaryText)
  static let voltSecondary = Color(UIColor.blackSecondaryText)
  static let voltSurface = Color(UIColor.whitePrimary)
  static let voltBackground = Color(UIColor.pressBackground)
}

/// A list or a form in the colors of VoltNav: those of iOS are black at night, unlike the rest of the app.
struct VoltList<Content: View>: View {
  private let content: Content

  init(@ViewBuilder content: () -> Content) {
    self.content = content()
  }

  var body: some View {
    let form = Form { Group { content }.listRowBackground(Color.voltSurface) }
    if #available(iOS 16.0, *) {
      form.scrollContentBackground(.hidden).background(Color.voltBackground.ignoresSafeArea())
    } else {
      form
    }
  }
}

/// The main button of a screen, in the colors of Android.
struct VoltMainButton: View {
  let title: String
  let action: () -> Void
  @Environment(\.isEnabled) private var isEnabled

  var body: some View {
    Button(action: action) {
      Text(title).fontWeight(.semibold).frame(maxWidth: .infinity, minHeight: 34)
    }
    .buttonStyle(.borderedProminent)
    .tint(Color(UIColor.voltCta))
    .foregroundColor(isEnabled ? Color(UIColor.voltOnCta) : .voltSecondary)
    .listRowSeparator(.hidden)
  }
}
