import Combine
import CryptoKit
import Network
import VoltEvCore

/// The packs of the detailed search (addresses and places), which come with the maps. The rules are in the Kotlin code
/// shared with Android (PhonePacks.kt): here, the network, the keys and the core. Main thread only.
final class VoltPacks: NSObject, ObservableObject {
  @Published private(set) var state: PhonePackState
  @Published private(set) var isImporting = false

  private static let index = "places-index-FR"
  /// While the app stays open or comes back.
  private static let period: TimeInterval = 24 * 3600

  private let core: PhonePacks
  private let testers: VoltTesters
  private let monitor = NWPathMonitor()
  private var asked = Date.distantPast
  /// Maps on the phone or on their way, whose packs were asked for.
  private var followed: Set<String> = []
  private var background = UIBackgroundTaskIdentifier.invalid

  init(testers: VoltTesters, defaults: UserDefaults, host: PhonePackHost? = nil) {
    self.testers = testers
    let access = VoltPackAccess()
    let host = host ?? VoltPackHost(defaults: defaults, access: access)
    core = PhonePacks(folder: MWMPlacesPacks.directory().path, server: AppConstants.siteURL,
                      versionCode: VoltTesters.versionCode, host: host) { Storage.shared().voltInstalledMaps }
    state = core.state
    super.init()
    access.current = { [weak testers] in DispatchQueue.main.sync { testers?.authorization } }
    core.onChange = { [weak self] in self?.changed() }
  }

  /// Once, before any search.
  func load() {
    let version = Bundle.main.url(forResource: Self.index, withExtension: "version")
      .flatMap { try? String(contentsOf: $0, encoding: .utf8) }?.trimmingCharacters(in: .whitespacesAndNewlines)
    core.load(index: Bundle.main.path(forResource: Self.index, ofType: "sqlite.gz"), indexDate: version ?? "")
  }

  func start() {
    followed = Set(Storage.shared().voltInstalledMaps)
    Storage.shared().add(self)
    NotificationCenter.default.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil,
                                           queue: .main) { [weak self] _ in self?.resumeIfDue() }
    monitor.pathUpdateHandler = { [weak self] path in
      if path.status == .satisfied { self?.resumeIfDue() }
    }
    monitor.start(queue: .main)
    keepUpToDate()
  }

  /// The packs of the maps on the phone, on Wi-Fi.
  func keepUpToDate() {
    asked = Date()
    core.keepUpToDate()
  }

  /// What the network or the room of the phone held up goes on by itself.
  private func resumeIfDue() {
    if core.isWaiting || Date().timeIntervalSince(asked) > Self.period { keepUpToDate() }
  }

  private func changed() {
    let wasRunning = state.isRunning
    state = core.state
    guard state.isRunning != wasRunning else { return }
    if state.isRunning {
      // The system gives a little time to an app put aside; then the download goes on when it comes back.
      background = UIApplication.shared.beginBackgroundTask { [weak self] in self?.endBackground() }
    } else {
      endBackground()
      if state.problem == .denied { testers.refused() }
    }
  }

  private func endBackground() {
    UIApplication.shared.endBackgroundTask(background)
    background = .invalid
  }

  // MARK: - User

  /// The places and addresses in the results.
  var isOn: Bool {
    get { core.isOn }
    set {
      objectWillChange.send()
      core.isOn = newValue
    }
  }

  /// What the server has for these maps, downloading nothing.
  func check(_ maps: [String]) { core.check(regions: maps) }

  /// The user downloads these maps. [onMobile]: they accepted it, with the size of the packs.
  func bring(_ maps: [String], onMobile: Bool) {
    followed.formUnion(maps)
    core.bring(regions: maps, onMobile: onMobile)
  }

  /// The user asks for what is missing, on the network there is.
  func downloadNow() { core.downloadNow() }

  func stop() { core.cancel() }

  func delete(_ pack: PhonePack) { core.delete(pack: pack) }

  /// Pack files the user chose, one after the other; what became of each.
  func add(_ files: [URL], done: @escaping (String) -> Void) {
    isImporting = true
    var texts: [String] = []
    for file in files {
      // Until its copy is made, a file of another app is open to this one only between these two calls.
      let isOpened = file.startAccessingSecurityScopedResource()
      core.add(path: file.path) { [weak self] result in
        if isOpened { file.stopAccessingSecurityScopedResource() }
        texts.append(Self.text(of: result))
        guard texts.count == files.count else { return }
        self?.isImporting = false
        done(texts.joined(separator: "\n\n"))
      }
    }
  }

  // MARK: - Words

  /// Bytes to download with these maps, 0 while they are not known.
  func missingBytes(_ maps: [String]) -> Int64 { max(0, state.missingBytes(regions: maps)) }

  /// What the detailed search of the maps chosen will be, before the download.
  func text(choosing maps: [String]) -> String? {
    guard !maps.isEmpty else { return nil }
    if state.problem == .denied { return VoltString("volt_offline_search_denied") }
    guard let without = state.withoutSearch(regions: maps) else { return nil }
    if without.count == maps.count { return VoltString("volt_offline_search_none") }
    let bytes = missingBytes(maps)
    return VoltTexts.lines([bytes > 0 ? VoltString("volt_offline_included", formattedSize(UInt64(bytes))) : nil,
                            without.isEmpty ? nil : VoltString("volt_offline_missing", Self.names(without))])
  }

  /// Of a map on the phone; nil while the server has not told.
  func text(ofMap id: String) -> String? {
    switch state.search(region: id) {
    case .checking, .unreachable: nil
    case .downloading: VoltString("volt_offline_region_downloading")
    case .ready: VoltString("volt_offline_region_ready")
    case .partial, PhoneSearchPart.none: VoltString("volt_offline_region_none")
    case .waitingWifi: VoltString("volt_offline_region_wifi")
    case .noSpace: VoltString("volt_offline_region_space")
    case .denied: VoltString("volt_offline_region_denied")
    case .needsUpdate: VoltString("volt_offline_region_update")
    default: VoltString("volt_offline_region_left")
    }
  }

  /// Of the maps on the phone and on their way.
  var part: PhoneSearchPart { state.together(regions: Array(followed)) }

  var hasMaps: Bool { !followed.isEmpty }

  var text: String {
    switch part {
    case .checking: VoltString("volt_offline_search_checking")
    case .downloading: VoltString("volt_offline_search_downloading")
    case .ready: VoltString("volt_offline_search_ready")
    case .partial:
      VoltString("volt_offline_search_partial", Self.names(state.withoutSearch(regions: Array(followed)) ?? []))
    case PhoneSearchPart.none: VoltString("volt_offline_search_none")
    case .waitingWifi: VoltString("volt_offline_search_wifi")
    case .noSpace: VoltString("volt_offline_search_space")
    case .denied: VoltString("volt_offline_search_denied")
    case .needsUpdate: VoltString("volt_offline_search_update")
    default: VoltString("volt_offline_search_unreachable")
    }
  }

  static func text(of file: PhoneImport) -> String {
    let name = file.pack?.name ?? ""
    let date = file.pack?.date ?? ""
    return switch file.result {
    case .imported:
      VoltString(file.pack?.isAddresses == true ? "volt_addresses_imported" : "volt_places_imported", name,
                 Int(file.pack?.count ?? 0))
    case .same: VoltString("volt_places_import_same", name)
    case .sameDate: VoltString("volt_places_import_same_date", date)
    case .older: VoltString("volt_places_import_older", date)
    case .damaged: VoltString("volt_places_import_damaged")
    case .noCore: VoltString("volt_places_import_layer_no_core")
    case .otherBuild: VoltString("volt_places_import_layer_other_build")
    case .appUpdate: VoltString("volt_places_import_app_update")
    case .notAPack: VoltString("volt_ios_import_not_a_pack")
    default: VoltString("volt_ios_import_failed")
    }
  }

  private static func names(_ maps: [String]) -> String {
    maps.map { Storage.shared().name(forCountry: $0) }.sorted().joined(separator: ", ")
  }
}

extension VoltPacks: StorageObserver {
  /// Maps asked for from any screen bring their packs, on Wi-Fi.
  func processCountryEvent(_ id: String) {
    guard Storage.shared().hasVoltMap(id) else { return }
    let map = Storage.shared().attributes(forCountry: id)
    guard !map.hasChildren else { return }
    switch map.mapStatus {
    case .downloading, .inQueue, .applying, .onDisk:
      if !followed.contains(id) { bring([id], onMobile: false) }
    case .onDiskOutOfDate: break
    default: followed.remove(id)
    }
  }
}

/// The access of the tester, asked for at each request: it may open or close at any time.
final class VoltPackAccess {
  /// Off the main thread.
  var current: () -> String? = { nil }
}

/// What the shared rules of the packs ask of the iPhone.
final class VoltPackHost: NSObject, PhonePackHost {
  private enum Constants {
    static let prefix = "VoltPacks."
    static let keys = "data-keys"
    static let keyLength = 32
    static let timeout: TimeInterval = 30
    static let tooLong: Int32 = 413
    static let notWritten: Int32 = 507
  }

  /// One download; the thread of the packs waits for its end.
  private final class Transfer {
    let file: FileHandle
    let from: Int64
    let limit: Int64
    let received: () -> Void
    let ended = DispatchSemaphore(value: 0)
    var length: Int64
    var status: Int32 = 0

    init(file: FileHandle, from: Int64, limit: Int64, received: @escaping () -> Void) {
      self.file = file
      self.from = from
      self.limit = limit
      self.received = received
      length = from
    }
  }

  private let queue = DispatchQueue(label: "volt.packs", qos: .utility)
  private let defaults: UserDefaults
  private let access: VoltPackAccess
  private let configuration: URLSessionConfiguration
  private let monitor = NWPathMonitor()
  private lazy var session = URLSession(configuration: configuration, delegate: self, delegateQueue: nil)
  private lazy var keys = Self.dataKeys()

  private let lock = NSLock()
  private var task: URLSessionTask?
  private var transfer: Transfer?

  init(defaults: UserDefaults, access: VoltPackAccess, configuration: URLSessionConfiguration = .ephemeral) {
    self.defaults = defaults
    self.access = access
    self.configuration = configuration
    monitor.start(queue: DispatchQueue(label: "volt.packs.network"))
  }

  func background(work: @escaping () -> Void) { queue.async(execute: work) }

  func main(work: @escaping () -> Void) { DispatchQueue.main.async(execute: work) }

  // MARK: - Files

  func describe(path: String) -> String? { MWMPlacesPacks.describePack(atPath: path) }

  func meta(path: String, key: String) -> String? { MWMPlacesPacks.meta(forKey: key, ofPackAtPath: path) }

  func reload(all: Bool) { MWMPlacesPacks.reload(all: all) }

  func freeBytes() -> Int64 {
    let values = try? MWMPlacesPacks.directory().resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
    return values?.volumeAvailableCapacityForImportantUsage ?? 0
  }

  func read(name: String) -> String? { defaults.string(forKey: Constants.prefix + name) }

  func keep(name: String, value: String) { defaults.set(value, forKey: Constants.prefix + name) }

  // MARK: - Keys

  /// The public keys the app ships with, the same files as Android: the current one and the next.
  private static func dataKeys() -> [Curve25519.Signing.PublicKey] {
    let files = Bundle.main.urls(forResourcesWithExtension: "pem", subdirectory: Constants.keys) ?? []
    return files.compactMap { file in
      guard let pem = try? String(contentsOf: file, encoding: .utf8) else { return nil }
      return key(pem: pem)
    }
  }

  static func key(pem: String) -> Curve25519.Signing.PublicKey? {
    let body = pem.split(whereSeparator: \.isNewline).filter { !$0.hasPrefix("-----") }.joined()
    // The key ends the structure that says what it is.
    return Data(base64Encoded: body).flatMap {
      try? Curve25519.Signing.PublicKey(rawRepresentation: $0.suffix(Constants.keyLength))
    }
  }

  func isSigned(path: String, signaturePath: String) -> Bool {
    guard let document = FileManager.default.contents(atPath: path),
          let signature = FileManager.default.contents(atPath: signaturePath) else { return false }
    return keys.contains { $0.isValidSignature(signature, for: document) }
  }

  // MARK: - Network

  func isMetered() -> Bool { monitor.currentPath.isExpensive }

  func download(url: String, path: String, from: Int64, limit: Int64, wifiOnly: Bool,
                received: @escaping () -> Void) -> Int32 {
    guard let address = URL(string: url) else { return PhonePacks.companion.UNREACHABLE }
    if from == 0 { FileManager.default.createFile(atPath: path, contents: nil) }
    guard let file = FileHandle(forWritingAtPath: path) else { return Constants.notWritten }
    defer { try? file.close() }
    var request = URLRequest(url: address, cachePolicy: .reloadIgnoringLocalCacheData,
                             timeoutInterval: Constants.timeout)
    request.allowsExpensiveNetworkAccess = !wifiOnly
    if from > 0 { request.setValue("bytes=\(from)-", forHTTPHeaderField: "Range") }
    // The access of the tester goes to the server of VoltNav alone.
    if url.hasPrefix(AppConstants.siteURL) { request.setValue(access.current(), forHTTPHeaderField: "Authorization") }
    let transfer = Transfer(file: file, from: from, limit: limit, received: received)
    let task = session.dataTask(with: request)
    lock.lock()
    self.transfer = transfer
    self.task = task
    lock.unlock()
    task.resume()
    transfer.ended.wait()
    lock.lock()
    self.transfer = nil
    self.task = nil
    lock.unlock()
    return transfer.status
  }

  func stop() {
    lock.lock()
    let task = task
    lock.unlock()
    task?.cancel()
  }

  private var current: Transfer? {
    lock.lock()
    defer { lock.unlock() }
    return transfer
  }
}

extension VoltPackHost: URLSessionDataDelegate {
  /// A redirect would lead elsewhere: it is read as the answer.
  func urlSession(_: URLSession, task _: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse,
                  newRequest _: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
    completionHandler(nil)
  }

  func urlSession(_: URLSession, dataTask _: URLSessionDataTask, didReceive response: URLResponse,
                  completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
    guard let transfer = current, let answer = response as? HTTPURLResponse else { return completionHandler(.cancel) }
    transfer.status = Int32(answer.statusCode)
    switch answer.statusCode {
    case 200: transfer.length = 0
    case 206: break
    default: return completionHandler(.cancel)
    }
    do {
      try transfer.file.truncate(atOffset: UInt64(transfer.length))
      completionHandler(.allow)
    } catch {
      transfer.status = Constants.notWritten
      completionHandler(.cancel)
    }
  }

  func urlSession(_: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
    guard let transfer = current, [200, 206].contains(transfer.status) else { return }
    transfer.length += Int64(data.count)
    guard transfer.length <= transfer.limit else {
      transfer.status = Constants.tooLong
      return dataTask.cancel()
    }
    do {
      try transfer.file.write(contentsOf: data)
      transfer.received()
    } catch {
      transfer.status = Constants.notWritten
      dataTask.cancel()
    }
  }

  func urlSession(_: URLSession, task _: URLSessionTask, didCompleteWithError error: Error?) {
    guard let transfer = current else { return }
    // A refusal of the server or of the disk, already known, cancels the task too.
    if let error = error as? URLError, [0, 200, 206].contains(transfer.status) {
      transfer.status = if error.code == .cancelled {
        PhonePacks.companion.STOPPED
      } else if error.networkUnavailableReason == .expensive {
        PhonePacks.companion.OFF_WIFI
      } else {
        PhonePacks.companion.UNREACHABLE
      }
    }
    transfer.ended.signal()
  }
}
