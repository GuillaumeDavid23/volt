import Combine
import VoltEvCore

/// The charging stops of the route being prepared, and the chargers of the open data. The rules are in the Kotlin code
/// shared with Android (PhoneCharging.kt). Main thread only, as that code.
final class VoltCharging: ObservableObject {
  private enum Constants {
    /// State of the charge points, published by QualiCharge: about 7 MB, only when the driver asks.
    static let reports = URL(string: "https://proxy.transport.data.gouv.fr/resource/qualicharge-irve-dynamique")!
    static let timeout: TimeInterval = 30
  }

  @Published private(set) var plan: PhonePlan
  /// What follows the arrival; nil without a plan.
  private(set) var stay: PhoneStayView?
  @Published private(set) var isAskingReports = false
  /// Day of the file of the chargers, for its attribution.
  private(set) var sourceDate: String?

  private let core: PhoneCharging
  private let stayCore: PhoneStay
  private let session: URLSession
  private var isLoading = false

  init(core: PhoneCharging, stay: PhoneStay, session: URLSession) {
    self.core = core
    stayCore = stay
    self.session = session
    plan = core.plan
    core.onChange = { [weak self] in
      guard let self else { return }
      self.stay = stayCore.view
      plan = self.core.plan
    }
  }

  /// Time at the chargers of the trip, which the router does not count.
  var chargeSeconds: TimeInterval { plan.state == .none ? core.chargeAheadS() : plan.chargeS }

  // MARK: - Chargers

  /// Reads the files of Android, slowly: at the start of the app, or when the driver asks again after a failure.
  func load(from bundle: Bundle = .main) {
    guard !isLoading else { return }
    isLoading = true
    core.chargersLoading()
    DispatchQueue.global(qos: .utility).async {
      let tariffs = bundle.path(forResource: "charge_tariffs.tsv", ofType: "gz")
      let chargers = bundle.path(forResource: "irve_stations", ofType: "pack")
        .flatMap { try? PhoneChargers(stations: $0, tariffs: tariffs) }
      DispatchQueue.main.async { [weak self] in
        guard let self else { return }
        isLoading = false
        sourceDate = chargers?.date
        core.chargersLoaded(loaded: chargers)
      }
    }
  }

  func charger(at coordinate: CLLocationCoordinate2D) -> PhoneCharger? {
    core.charger(latitude: coordinate.latitude, longitude: coordinate.longitude)
  }

  /// [done] is given false when nothing was received.
  func askReports(_ done: @escaping (Bool) -> Void) {
    guard !isAskingReports, let points = Bundle.main.path(forResource: "charge_points.tsv", ofType: "gz") else { return }
    isAskingReports = true
    let request = URLRequest(url: Constants.reports, timeoutInterval: Constants.timeout)
    session.downloadTask(with: request) { file, response, _ in
      let received = (response as? HTTPURLResponse)?.statusCode == 200 ? file : nil
      let now = Int64(Date().timeIntervalSince1970 * 1000)
      let reports = received.flatMap { try? PhoneReports(csv: $0.path, points: points, readAtMs: now) }
      DispatchQueue.main.async { [weak self] in
        guard let self else { return }
        isAskingReports = false
        reports.map(core.reportsReceived)
        done(reports != nil)
      }
    }.resume()
  }

  // MARK: - Route

  func routeBuilt() {
    core.routeBuilt()
  }

  /// True when the trip goes on without this route: the driver has nothing to be told of.
  func routeFailed(needsMaps: Bool) -> Bool {
    core.routeFailed(needsMaps: needsMaps)
  }

  // MARK: - Choices of the driver

  func assumeFull() { core.assumeFull() }

  func remove(_ stop: PhoneStop) { core.remove(stationId: stop.station.id) }

  func keepTopUp(_ keep: Bool) { core.keepTopUp(keep: keep) }

  /// What the driver says of the destination; 0 for a figure not given.
  func say(_ onSite: PhoneOnSite, kw: Double, hours: Double, drivesBack: Bool) {
    stayCore.set(onSite: onSite, kw: kw, hours: hours, drivesBack: drivesBack)
  }

  func goByFirstCharger() { core.goByFirstCharger() }

  func replacements(of stop: PhoneStop, _ done: @escaping ([PhoneReplacement]) -> Void) {
    core.replacements(stationId: stop.station.id, done: done)
  }

  /// False when the trip has changed since the choice was shown.
  func replace(with choice: PhoneReplacement) -> Bool { core.replace(choice: choice) }
}
