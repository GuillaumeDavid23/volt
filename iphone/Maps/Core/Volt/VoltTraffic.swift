import Combine
import VoltEvCore

/// The events of the roads: VoltNav's national file, drawn on the map and followed along the route. The rules are in
/// the Kotlin code shared with Android (PhoneTraffic.kt). Main thread only, as that code.
final class VoltTraffic: ObservableObject {
  private struct Index: Decodable {
    let file: String
    let sha256: String
    let validUntil: Int64

    enum CodingKeys: String, CodingKey {
      case file, sha256
      case validUntil = "valid_until_s"
    }
  }

  private enum Constants {
    static let folder = AppConstants.siteURL + "traffic/"
    static let index = "traffic-FR.json"
    static let key = "volt_traffic_enabled"
    static let etagKey = "VoltTrafficEtag"
    static let shaKey = "VoltTrafficSha"
    static let period: TimeInterval = 5 * 60
    static let retryPeriod: TimeInterval = 60
    static let timeout: TimeInterval = 15
  }

  /// The closures the route being prepared goes around.
  @Published private(set) var avoided: PhoneAvoidedClosures?

  private let core: PhoneTraffic
  private let session: URLSession
  private let defaults: UserDefaults
  private let testers: VoltTesters
  private var nextDownload = Date.distantPast

  init(core: PhoneTraffic, session: URLSession, defaults: UserDefaults, testers: VoltTesters) {
    self.core = core
    self.testers = testers
    self.session = session
    self.defaults = defaults
    defaults.register(defaults: [Constants.key: true])
  }

  /// The choice of the driver. Off, nothing is asked, shown or avoided.
  var isOn: Bool {
    get { defaults.bool(forKey: Constants.key) }
    set {
      defaults.set(newValue, forKey: Constants.key)
      start()
      routeChanged()
    }
  }

  func start() {
    core.isOn = isOn
    nextDownload = .distantPast
    downloadIfDue()
  }

  func routeChanged() {
    avoided = isOn ? core.avoided() : nil
  }

  /// To call at each position of the guidance.
  func follow(_ remaining: VoltRemaining) {
    guard isOn else { return }
    downloadIfDue()
    core.follow(passedM: RoutingManager.routingManager.voltPassedMeters, remainingS: remaining.seconds)
  }

  /// The events ahead, the nearest first.
  var ahead: [PhoneRoadEvent] { core.ahead }

  /// See PhoneTraffic.nextAlert: each event comes out once.
  func nextAlert() -> PhoneRoadEvent? { core.nextAlert() }

  /// What the panel of the guidance says of the road, a line each.
  var guidance: String? {
    guard isOn else { return nil }
    return VoltTexts.lines([core.avoidedWhileDriving().map(VoltTexts.avoided), VoltTexts.banner(core.near)])
  }

  // MARK: - File

  /// Nothing is sent but the request and the access of the tester: the file is the same for the whole country.
  private func downloadIfDue(now: Date = Date()) {
    guard isOn, now >= nextDownload else { return }
    nextDownload = now.addingTimeInterval(Constants.period)
    let access = testers.authorization
    Task { [weak self] in
      let ok = await self?.download(access) == true
      DispatchQueue.main.async {
        guard let self else { return }
        if ok {
          self.core.load()
        } else {
          self.nextDownload = now.addingTimeInterval(Constants.retryPeriod)
        }
      }
    }
  }

  /// False after a failure: the last good file stays in use, with its times.
  private func download(_ access: String?) async -> Bool {
    guard let url = URL(string: Constants.folder + Constants.index) else { return false }
    var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: Constants.timeout)
    request.setValue(access, forHTTPHeaderField: "Authorization")
    // Without a file, an unchanged index would leave it so.
    if core.hasFile, let etag = defaults.string(forKey: Constants.etagKey) {
      request.setValue(etag, forHTTPHeaderField: "If-None-Match")
    }
    guard let (data, response) = try? await session.data(for: request),
          let answer = response as? HTTPURLResponse else { return false }
    if answer.statusCode == 304 { return true }
    if answer.statusCode == 401 { DispatchQueue.main.async { self.testers.refused() } }
    guard answer.statusCode == 200, let index = try? JSONDecoder().decode(Index.self, from: data),
          index.file.range(of: "^[A-Za-z0-9_-][A-Za-z0-9._-]*$", options: .regularExpression) != nil,
          let file = URL(string: Constants.folder + index.file) else { return false }
    if core.hasFile, index.sha256 == defaults.string(forKey: Constants.shaKey) {
      core.stillValid(untilS: index.validUntil)
    } else {
      var request = URLRequest(url: file, timeoutInterval: Constants.timeout)
      request.setValue(access, forHTTPHeaderField: "Authorization")
      guard let (local, response) = try? await session.download(for: request) else { return false }
      defer { try? FileManager.default.removeItem(at: local) }
      guard (response as? HTTPURLResponse)?.statusCode == 200,
            (try? core.install(path: local.path, sha256: index.sha256, validUntilS: index.validUntil)) != nil
      else { return false }
      defaults.set(index.sha256, forKey: Constants.shaKey)
    }
    defaults.set(answer.value(forHTTPHeaderField: "ETag"), forKey: Constants.etagKey)
    return true
  }
}

/// What the shared rules of the road ask of the map: its roads, its cameras and its marks.
final class VoltRoadMap: NSObject, PhoneTrafficMap, PhoneAssistMap {
  private var routing: RoutingManager { .routingManager }

  func carRoads(from: PhoneTripPlace, to: PhoneTripPlace, marginM: Double) -> [String] {
    routing.voltCarRoads(from: CLLocationCoordinate2D(latitude: from.latitude, longitude: from.longitude),
                         to: CLLocationCoordinate2D(latitude: to.latitude, longitude: to.longitude), margin: marginM)
  }

  func show(marks: [PhoneRoadMark]) {
    routing.showVoltTraffic(marks.map { mark in
      VoltTrafficMark(coordinate: CLLocationCoordinate2D(latitude: mark.latitude, longitude: mark.longitude),
                      kind: Int(mark.kind), state: Int(mark.state), isOnRoute: mark.isOnRoute,
                      title: VoltTexts.title(mark.event), subtitle: VoltTexts.attribution(mark.event))
    })
  }

  func avoidedClosures() -> [String] { routing.voltAvoidedClosures }

  func closuresFolder() -> String { routing.voltWritableFolder }

  func routeCameras() -> KotlinDoubleArray? { routing.voltRouteCameras.map(KotlinDoubleArray.of) }

  func mapAt(latitude: Double, longitude: Double) -> String? {
    routing.voltMap(at: CLLocationCoordinate2D(latitude: latitude, longitude: longitude))
  }
}
