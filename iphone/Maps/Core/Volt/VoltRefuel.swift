import Combine
import VoltEvCore

/// The fuel stops of the route being prepared, and the official prices they are chosen by. The rules are in the Kotlin
/// code shared with Android (PhoneRefuel.kt). Main thread only, as that code.
final class VoltRefuel: ObservableObject {
  /// The two files of VoltNav's server, each named by an index with its SHA-256.
  private enum Feed: String, CaseIterable {
    case prices = "fuel-prices-FR.json"
    case brands = "fuel-brands-osm-FR.json"

    var etagKey: String { "VoltFuelEtag.\(rawValue)" }
    var shaKey: String { "VoltFuelSha.\(rawValue)" }
  }

  private struct Index: Decodable {
    let file: String
    let sha256: String
  }

  private enum Constants {
    static let folder = AppConstants.siteURL + "packs/fuel/"
    static let checkedKey = "VoltFuelChecked"
    static let period: TimeInterval = 60 * 60
    static let retryPeriod: TimeInterval = 5 * 60
    static let timeout: TimeInterval = 15
  }

  @Published private(set) var plan: PhoneRefuelPlan?
  @Published private(set) var hasPrices = false

  private let core: PhoneRefuel
  private let session: URLSession
  private let defaults: UserDefaults
  private let testers: VoltTesters

  init(core: PhoneRefuel, session: URLSession, defaults: UserDefaults, testers: VoltTesters) {
    self.core = core
    self.testers = testers
    self.session = session
    self.defaults = defaults
    core.onChange = { [weak self] in self?.show() }
  }

  private func show() {
    plan = core.plan
    hasPrices = core.hasPrices
  }

  func load() { core.load() }

  /// The route, the car or the tank may have changed.
  func refresh() {
    core.refresh()
    show()
    downloadIfDue()
  }

  // MARK: - Prices

  /// The prices are asked for again at once with the new access.
  func accessChanged() {
    defaults.removeObject(forKey: Constants.checkedKey)
    downloadIfDue()
  }

  /// At most once an hour, and only for a car with a tank. Nothing is sent but the request and the access of the
  /// tester.
  private func downloadIfDue(now: Date = Date()) {
    guard core.needsPrices, defaults.double(forKey: Constants.checkedKey) + Constants.period < now.timeIntervalSince1970
    else { return }
    // Counted as a failure until it ends: tried again in minutes, not in an hour.
    let retry = now.timeIntervalSince1970 - Constants.period + Constants.retryPeriod
    defaults.set(retry, forKey: Constants.checkedKey)
    let access = testers.authorization
    Task { [weak self] in
      // Without the brands of OpenStreetMap, the prices still work.
      guard await self?.download(.prices, access) == true else { return }
      _ = await self?.download(.brands, access)
      DispatchQueue.main.async {
        guard let self else { return }
        self.defaults.set(now.timeIntervalSince1970, forKey: Constants.checkedKey)
        self.core.load()
      }
    }
  }

  /// False after a failure: the last good file stays in use, with its date.
  private func download(_ feed: Feed, _ access: String?) async -> Bool {
    guard let url = URL(string: Constants.folder + feed.rawValue) else { return false }
    var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: Constants.timeout)
    request.setValue(access, forHTTPHeaderField: "Authorization")
    // Without any prices in the app, an unchanged index would leave it so.
    if await isInUse, let etag = defaults.string(forKey: feed.etagKey) {
      request.setValue(etag, forHTTPHeaderField: "If-None-Match")
    }
    guard let (data, response) = try? await session.data(for: request),
          let answer = response as? HTTPURLResponse else { return false }
    if answer.statusCode == 304 { return true }
    if answer.statusCode == 401 { DispatchQueue.main.async { self.testers.refused() } }
    guard answer.statusCode == 200, let index = try? JSONDecoder().decode(Index.self, from: data),
          index.file.range(of: "^[A-Za-z0-9_-][A-Za-z0-9._-]*$", options: .regularExpression) != nil,
          let file = URL(string: Constants.folder + index.file) else { return false }
    if await !isInUse || index.sha256 != defaults.string(forKey: feed.shaKey) {
      var request = URLRequest(url: file, timeoutInterval: Constants.timeout)
      request.setValue(access, forHTTPHeaderField: "Authorization")
      guard let (local, response) = try? await session.download(for: request) else { return false }
      defer { try? FileManager.default.removeItem(at: local) }
      guard (response as? HTTPURLResponse)?.statusCode == 200,
            (try? core.install(path: local.path, sha256: index.sha256, isBrands: feed == .brands)) != nil
      else { return false }
      defaults.set(index.sha256, forKey: feed.shaKey)
    }
    defaults.set(answer.value(forHTTPHeaderField: "ETag"), forKey: feed.etagKey)
    return true
  }

  @MainActor private var isInUse: Bool { hasPrices }

  // MARK: - Choices of the driver

  func add() { core.add() }

  func pick(_ stop: PhoneRefuelStop, insteadOf old: PhoneRefuelStop) { core.pick(id: stop.id, instead: old.id) }

  var prefs: PhoneRefuelPrefs {
    get { core.prefs }
    set { core.prefs = newValue }
  }

  var brands: [String] { core.brands() }

  var knowsSupermarkets: Bool { core.knowsSupermarkets() }
}
