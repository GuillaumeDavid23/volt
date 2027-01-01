import Combine
import VoltEvCore

/// The garage, the battery and the energy of the route, for the screens of the phone and CarPlay. The rules are in
/// the Kotlin code shared with Android (android/libs/ev-kmp-poc/phone): here, only what comes from iOS and the map.
/// Main thread only, as that code.
@objc(MWMVoltVehicles)
final class VoltVehicles: NSObject, ObservableObject {
  private enum Constants {
    static let weatherKey = "VoltWeatherOnline"
    static let refreshPeriod: TimeInterval = 30
    static let forecastTimeout: TimeInterval = 15
    static let source = "github.com/GuillaumeDavid23/volt"
  }

  @objc static let shared = VoltVehicles(folder: defaultFolder)

  @Published private(set) var vehicles: [PhoneVehicle]
  @Published private(set) var level: PhoneLevel
  /// Energy of the route shown, until the guidance starts.
  @Published private(set) var trip: PhoneTrip?
  /// Whether a route for a car is shown or followed.
  @Published private(set) var hasRoute = false

  /// The charging stops of the route.
  let charging: VoltCharging
  /// The charge under way.
  let charge: VoltCharge
  /// The other routes of the trip.
  let routes: VoltRoutes
  /// Its fuel stops, for a car with a tank.
  let refuel: VoltRefuel
  /// The nearest chargers and fuel stations.
  let nearest: VoltNearest
  /// The trip interrupted when the app was closed.
  let resume: VoltResume
  /// Home and Work.
  let places: VoltPlaces
  /// The events of the roads.
  let traffic: VoltTraffic
  /// The danger zones and the driving alerts.
  let driving: VoltDriving
  /// The charges and refuels proposed while driving.
  let enRoute: VoltEnRoute
  /// The profile and the tester programme.
  let testers: VoltTesters
  /// The reports of a tester, and the moments marked while driving.
  let reports: PhoneTesterReports
  /// What the driver says of a trip once it is over.
  let notes: PhoneTripNotes
  let firstRun: VoltFirstRun
  /// The detailed search that comes with the maps.
  let packs: VoltPacks
  /// What the car routes stay out of.
  let avoids: VoltAvoids

  private let core: VoltPhone
  private let map: VoltRouteMap
  private let defaults: UserDefaults
  private let session: URLSession
  private var isNavigating = false
  private var refreshTimer: Timer?
  /// Whether the trip goes on after the failure being told to every listener of the router.
  private var failureHandled: Bool?

  private static var defaultFolder: URL {
    FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("volt")
  }

  /// [testerStore]: the keychain of the iPhone, unless a test gives its own.
  init(folder: URL, defaults: UserDefaults = .standard, session: URLSession = .init(configuration: .ephemeral),
       testerStore: PhoneTesterStore? = nil, testerNet: PhoneTesterNet = VoltTesterNet()) {
    try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    core = VoltPhone(folder: folder.path)
    avoids = VoltAvoids()
    map = VoltRouteMap(avoids: avoids)
    testers = VoltTesters(folder: folder.appendingPathComponent("testers"),
                          store: testerStore ?? VoltTesterStore(defaults: defaults), net: testerNet)
    packs = VoltPacks(testers: testers, defaults: defaults)
    reports = core.reportsOn(map: map, testers: testers.core)
    notes = core.notesOn(testers: testers.core)
    let charging = core.chargingOn(map: map)
    let refuel = core.refuelOn(map: map)
    nearest = VoltNearest(core: core.nearestOn(map: map, charging: charging, refuel: refuel))
    resume = VoltResume(core: core.resumeOn(map: map, charging: charging, trips: VoltTripMap()))
    let places = PhonePlaces(folder: folder.path)
    self.places = VoltPlaces(core: places)
    routes = VoltRoutes(core: charging.routes)
    charge = VoltCharge(core: core.chargeOn(map: map, charging: charging))
    self.charging = VoltCharging(core: charging, stay: core.stayOn(map: map, charging: charging, places: places),
                                 session: session)
    self.refuel = VoltRefuel(core: refuel, session: session, defaults: defaults, testers: testers)
    let roads = VoltRoadMap(), speaker = VoltSpeaker()
    traffic = VoltTraffic(core: core.trafficOn(map: map, roads: roads), session: session, defaults: defaults,
                          testers: testers)
    driving = VoltDriving(assist: core.assistOn(map: roads, speaker: speaker),
                          alerts: core.alertsOn(map: map, speaker: speaker), defaults: defaults)
    let charges = core.enRouteOn(map: map, charging: charging, adder: map, speaker: speaker)
    enRoute = VoltEnRoute(core: charges, fuel: core.enRouteFuelOn(map: map, refuel: refuel, charges: charges, adder: map,
                                                                  speaker: speaker))
    firstRun = VoltFirstRun(facts: { [core, testers] in
      EvFirstRunFacts(hasVehicle: !core.vehicles.isEmpty, hasMaps: VoltMapStorage.hasMapHere(),
                      testersOpen: !testers.core.isEnrolled)
    }, defaults: defaults)
    self.defaults = defaults
    self.session = session
    defaults.register(defaults: [Constants.weatherKey: true])
    core.setWeatherOnline(on: defaults.bool(forKey: Constants.weatherKey))
    vehicles = core.vehicles
    level = core.level()
    super.init()
    core.onChange = { [weak self] in self?.refresh() }
  }

  /// Once, before any search.
  @objc func loadSearchPacks() { packs.load() }

  /// Follows the position and the route of the app.
  @objc func start() {
    guard refreshTimer == nil else { return }
    // Organic Maps tells where the speed cameras are, which is forbidden in France: VoltNav has its danger zones.
    RoutingManager.routingManager.speedCameraMode = .never
    RoutingManager.routingManager.add(self)
    LocationManager.add(observer: self)
    RoutingManager.routingManager.setOnVoltVariantsReady { [routes] in routes.variantsReady() }
    applyToMap()
    firstRun.refresh()
    LocationManager.asksLater = firstRun.step != nil
    testers.onAccessChange = { [weak self] in self?.accessChanged() }
    testers.start()
    openMapServer()
    packs.start()
    charging.load()
    refuel.load()
    traffic.start()
    driving.start()
    VoltScreens.followQuestions(of: charge)
    // A guidance that ended in the car is asked about once the phone is taken up.
    NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil,
                                           queue: .main) { _ in VoltScreens.askTripNote() }
    // « Saisi il y a 5 min », and a level that gets too old.
    refreshTimer = .scheduledTimer(withTimeInterval: Constants.refreshPeriod, repeats: true) { [weak self] _ in
      self?.refresh()
    }
  }

  var activeVehicle: PhoneVehicle? { vehicles.first { $0.active } }

  /// Called once at start, when the map is there. False when the app does not follow the trips: its tests.
  @objc func restoreTrip() -> Bool {
    guard refreshTimer != nil else { return false }
    resume.startup()
    if resume.card != nil {
      VoltScreens.offerResume()
      LocationManager.asksLater = false
    } else {
      VoltScreens.openFirstRun()
    }
    return true
  }

  /// The private files of the server need the access of a tester.
  private func openMapServer() {
    Storage.shared().setVoltLogin(testers.core.filesLogin, key: testers.core.filesKey)
  }

  private func accessChanged() {
    openMapServer()
    traffic.start()
    refuel.accessChanged()
    packs.keepUpToDate()
  }

  func refresh() {
    let changed = vehicles.first { $0.active }?.id != core.activeVehicle?.id
    vehicles = core.vehicles
    level = core.level()
    trip = hasRoute && !isNavigating ? core.trip() : nil
    refuel.refresh()
    resume.refresh()
    if isNavigating {
      let left = RoutingManager.routingManager.voltRemaining
      resume.follow(left)
      driving.follow(left)
    }
    if changed { applyToMap() }
  }

  // MARK: - Garage

  func add(_ choice: PhoneChoice) {
    core.add(choice: choice, id: UUID().uuidString)
  }

  func add(name: String, powertrain: EvPowertrain, fuel: EvFuelType, figures: PhoneFigures) {
    core.addTyped(id: UUID().uuidString, name: name, powertrain: powertrain, fuel: fuel, figures: figures)
  }

  func edit(_ vehicle: PhoneVehicle, name: String, heater: EvHeaterKind?, fuel: EvFuelType?, hybrid: EvHybridKind?,
            typed: PhoneFigures) {
    core.edit(id: vehicle.id, name: name, heater: heater, fuel: fuel, hybrid: hybrid, typed: typed)
  }

  func remove(_ vehicle: PhoneVehicle) {
    core.remove(id: vehicle.id)
  }

  func select(_ vehicle: PhoneVehicle) {
    core.select(id: vehicle.id)
  }

  func forgetLearning(_ vehicle: PhoneVehicle) {
    core.forgetLearning(id: vehicle.id)
    refresh()
  }

  func enterLevel(_ percent: Int) {
    core.enterLevel(percent: Int32(percent))
  }

  func enterFuel(_ liters: Double, in vehicle: PhoneVehicle) {
    core.enterFuel(vehicleId: vehicle.id, liters: liters)
  }

  /// False when neither the litres nor the size of a full tank is known.
  func filled(_ vehicle: PhoneVehicle, liters: Double?, toFull: Bool, odometerKm: Double?) -> Bool {
    core.filled(vehicleId: vehicle.id, liters: liters ?? 0, toFull: toFull, odometerKm: odometerKm ?? 0)
  }

  /// The catalogue of Android, slow to read: made once, off the main thread.
  lazy var catalog = Task.detached(priority: .userInitiated) { () -> PhoneCatalog? in
    guard let url = Bundle.main.url(forResource: "vehicle_catalog", withExtension: "json"),
          let json = try? String(contentsOf: url, encoding: .utf8) else { return nil }
    return PhoneCatalog(json: json)
  }

  // MARK: - Route

  var isWeatherOnline: Bool {
    get { defaults.bool(forKey: Constants.weatherKey) }
    set {
      defaults.set(newValue, forKey: Constants.weatherKey)
      core.setWeatherOnline(on: newValue)
      askForecasts()
      refresh()
    }
  }

  /// Battery left at the destination of the guidance.
  var arrival: PhoneArrival? {
    guard isNavigating else { return nil }
    let left = RoutingManager.routingManager.voltRemaining
    return core.arrival(remainingKm: left.km, remainingS: left.seconds, completionPercent: left.completionPercent)
  }

  /// [profile]: see voltEnergyProfile.
  func routeChanged(_ profile: Data?) {
    core.routeBuilt(flat: profile.map(KotlinDoubleArray.of))
    hasRoute = profile != nil
    traffic.routeChanged()
    askForecasts()
    refresh()
  }

  /// The energy of the route before says nothing of the one being calculated.
  @objc func routeRequested() {
    LocationManager.asksLater = false
    avoids.routeRequested()
    map.cancelBuild()
    if !isNavigating { trip = nil }
  }

  /// Called when the guidance starts or stops, from the phone or the car.
  @objc func guidanceChanged() {
    let manager = RoutingManager.routingManager
    let navigating = manager.isOnRoute && manager.type == .vehicle
    if !manager.isRoutingActive, !isNavigating { resume.planningClosed() }
    if navigating != isNavigating {
      if navigating { resume.follow(manager.voltRemaining) }
      isNavigating = navigating
      core.setNavigating(active: navigating)
    }
    if !manager.isRoutingActive, hasRoute {
      map.cancelBuild()
      routeChanged(nil)
    } else {
      refresh()
    }
    if refreshTimer != nil { VoltScreens.askTripNote() }
  }

  /// Just before the guidance ends on arrival.
  @objc func arrived() {
    resume.arrived()
    driving.arrived()
  }

  /// The guidance ends, and its route is prepared again from the car with the level it has now.
  func prepareAgain() {
    resume.keepRoute()
    MWMRouter.prepareVoltRouteAgain()
  }

  /// Whether the car route prepared was asked before a change of what it avoids.
  @objc var isRouteOutdated: Bool { avoids.isRouteOutdated }

  /// Time of the charges ahead, to add to the one of the router: zero without any.
  @objc var chargeSeconds: TimeInterval { charging.chargeSeconds }

  /// Whether another route follows this failure of the router, which nobody then tells the driver of. Every listener
  /// asks it, in any order.
  @objc(tripGoesOnAfterFailure:)
  func tripGoesOn(afterFailure code: RouterResultCode) -> Bool {
    guard ![.noError, .hasWarnings, .cancelled].contains(code) else { return false }
    if let failureHandled { return failureHandled }
    let handled = charging.routeFailed(needsMaps: code == .needMoreMaps)
    failureHandled = handled
    DispatchQueue.main.async { [weak self] in self?.failureHandled = nil }
    return handled
  }

  private func askForecasts() {
    for address in core.forecastsToAsk() {
      guard let url = URL(string: address) else { continue }
      var request = URLRequest(url: url, timeoutInterval: Constants.forecastTimeout)
      // MET Norway asks each app to say what it is, and refuses the others.
      let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
      request.setValue("VoltNav/\(version) \(Constants.source)", forHTTPHeaderField: "User-Agent")
      session.dataTask(with: request) { [weak self] data, response, _ in
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let json = data.flatMap({ String(data: $0, encoding: .utf8) }) else { return }
        DispatchQueue.main.async {
          self?.core.forecastReceived(address: address, json: json)
          self?.refresh()
        }
      }.resume()
    }
  }

  private func applyToMap() {
    let energy: VoltVehicleEnergy = switch activeVehicle?.powertrain {
    case nil: .unknown
    case .electric?: .electric
    case .plugInHybrid?: .hybrid
    default: .thermal
    }
    RoutingManager.routingManager.setVoltVehicleEnergy(energy)
  }
}

extension VoltVehicles: RoutingManagerListener {
  func processRouteBuilderEvent(with code: RouterResultCode, countries _: [String]) {
    // A newer calculation has replaced this one and will give its own answer.
    guard code != .cancelled, !tripGoesOn(afterFailure: code) else { return }
    routeChanged(RoutingManager.routingManager.voltEnergyProfile)
    guard [.noError, .hasWarnings].contains(code) else { return resume.routeFailed() }
    resume.routeBuilt()
    charging.routeBuilt()
    if !isNavigating { VoltScreens.tellAvoidCrossed() }
  }

  func didLocationUpdate() {}

  func updateCameraInfo(isCameraOnRoute _: Bool, speedLimitMps _: Double) {}
}

extension VoltVehicles: MWMLocationObserver {
  func onLocationUpdate(_ location: CLLocation) {
    resume.moved()
    if isNavigating {
      let left = RoutingManager.routingManager.voltRemaining
      traffic.follow(left)
      driving.follow(location, left)
      enRoute.follow(left, speed: location.speed)
    }
    core.moved(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude,
               speedMps: location.speed, accuracyM: location.horizontalAccuracy,
               timeMs: Int64(ProcessInfo.processInfo.systemUptime * 1000))
    charge.refresh()
  }
}
