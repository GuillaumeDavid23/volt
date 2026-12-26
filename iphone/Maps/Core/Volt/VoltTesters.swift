import Combine
import Security
import VoltEvCore

/// The profile of the user and their part in the tester programme. The rules are in the Kotlin code shared with
/// Android (PhoneTesters.kt): here, what is kept on the iPhone, the requests and what is told. Main thread only.
final class VoltTesters: ObservableObject {
  let core: PhoneTesters

  /// Given once by the server and never stored: shown until the user has noted it.
  @Published var recoveryCode: String?
  /// The code for the next phone, given once too.
  @Published var transferCode: String?
  /// An appeal the server did not receive, found again in the next form.
  var unsentAppeal = ""

  /// The private files of the server open, or close.
  var onAccessChange: () -> Void = {}

  private var access: String?

  init(folder: URL, store: PhoneTesterStore, net: PhoneTesterNet) {
    core = PhoneTesters(folder: folder.path, store: store, net: net, versionCode: Self.versionCode)
    core.onChange = { [weak self] in self?.changed() }
    core.onNews = { Toast.show(withText: VoltTexts.title($0)) }
  }

  static var versionCode: Int32 { Int32(AppInfo.shared().buildNumber) ?? 0 }

  func start() {
    access = authorization
    core.syncIfDue()
    NotificationCenter.default.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil,
                                           queue: .main) { [weak self] _ in self?.core.syncIfDue() }
  }

  private func changed() {
    objectWillChange.send()
    guard access != authorization else { return }
    access = authorization
    onAccessChange()
  }

  /// The header that opens the private files of the server, for a tester only.
  var authorization: String? {
    guard let login = core.filesLogin, let key = core.filesKey else { return nil }
    return VoltTesterNet.basic(login, key)
  }

  /// The server refused a private file: it says whether the access still exists, without waiting for the next day.
  func refused() {
    if authorization != nil { core.sync {} }
  }

  /// Keeps the recovery code of [answer] until it is noted.
  func keepCode(_ answer: PhoneTesterAnswer) {
    if let code = answer.recoveryCode { recoveryCode = code }
  }
}

/// What the shared code keeps: the key of the access in the keychain, the rest in the settings of the app.
final class VoltTesterStore: NSObject, PhoneTesterStore {
  private static let prefix = "VoltTesters."
  private static let item: [CFString: Any] = [kSecClass: kSecClassGenericPassword,
                                              kSecAttrService: "fr.hexoria.volt.testers", kSecAttrAccount: "key"]

  private let defaults: UserDefaults

  init(defaults: UserDefaults) {
    self.defaults = defaults
  }

  func read(name: String) -> String? { defaults.string(forKey: Self.prefix + name) }

  func write(name: String, value: String?) { defaults.set(value, forKey: Self.prefix + name) }

  func randomId() -> String { UUID().uuidString.lowercased() }

  /// Never in a backup, nor on another phone.
  var secret: String? {
    get {
      var found: AnyObject?
      let query = Self.item.merging([kSecReturnData: true]) { $1 }
      guard SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess else { return nil }
      return (found as? Data).flatMap { String(data: $0, encoding: .utf8) }
    }
    set {
      SecItemDelete(Self.item as CFDictionary)
      guard let newValue else { return }
      let item = Self.item.merging([kSecValueData: Data(newValue.utf8),
                                    kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]) { $1 }
      let status = SecItemAdd(item as CFDictionary, nil)
      if status != errSecSuccess { LOG(.error, "The access of the tester is not kept: \(status)") }
    }
  }
}

/// The requests to the tester server, one address and no other.
final class VoltTesterNet: NSObject, PhoneTesterNet, URLSessionTaskDelegate {
  private static let base = AppConstants.siteURL + "testeurs/api/v1/"
  private static let timeout: TimeInterval = 15

  private let configuration: URLSessionConfiguration
  private lazy var session = URLSession(configuration: configuration, delegate: self, delegateQueue: nil)

  init(configuration: URLSessionConfiguration = .ephemeral) {
    self.configuration = configuration
  }

  static func basic(_ login: String, _ key: String) -> String {
    "Basic " + Data("\(login):\(key)".utf8).base64EncodedString()
  }

  func send(request: PhoneTesterRequest, done: @escaping (KotlinInt, String) -> Void) {
    guard let url = URL(string: Self.base + request.path) else { return done(0, "") }
    var call = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: Self.timeout)
    call.httpMethod = request.method
    // The default agent names the version of iOS: the server only learns it from a report that shows it.
    call.setValue("VoltNav-testers/1", forHTTPHeaderField: "User-Agent")
    if let login = request.login, let key = request.key {
      call.setValue(Self.basic(login, key), forHTTPHeaderField: "Authorization")
    }
    if let body = request.body {
      call.setValue("application/json", forHTTPHeaderField: "Content-Type")
      call.httpBody = Data(body.utf8)
    }
    session.dataTask(with: call) { data, response, _ in
      let status = data == nil ? 0 : (response as? HTTPURLResponse)?.statusCode ?? 0
      let text = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
      DispatchQueue.main.async { done(KotlinInt(value: Int32(status)), text) }
    }.resume()
  }

  /// A redirect would carry the request elsewhere: it is read as the answer.
  func urlSession(_: URLSession, task _: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse,
                  newRequest _: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
    completionHandler(nil)
  }
}
