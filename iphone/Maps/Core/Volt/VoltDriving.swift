import UserNotifications
import VoltEvCore

/// The danger zones, the speed warnings and the driving alerts. The rules are in the Kotlin code shared with Android
/// (PhoneAssist.kt and PhoneAlerts.kt). Main thread only, as that code.
final class VoltDriving {
  /// The settings of Android, with its names and its values at first.
  enum Setting: String, CaseIterable {
    case alerts = "volt_alerts_enabled"
    case battery = "volt_alerts_battery"
    case charge = "volt_alerts_charge_needed"
    case chargerAhead = "volt_alerts_charger_ahead"
    case batteryLost = "volt_alerts_telemetry"
    case arrival = "volt_alerts_arrival"
    case voice = "volt_alerts_voice"
    case reserve = "volt_alerts_reserve"
    case zones = "volt_assist_zones"
    case zoneVoice = "volt_assist_zone_voice"
    case overspeedVoice = "volt_assist_overspeed_voice"
    case tolerance = "volt_assist_tolerance"

    var initial: Any {
      switch self {
      case .alerts, .voice, .overspeedVoice: false
      case .reserve: 15
      case .tolerance: 3
      default: true
      }
    }
  }

  let assist: PhoneAssist
  private let alerts: PhoneAlerts
  private let defaults: UserDefaults
  private let notices = VoltAlertNotices()
  /// The last alert not told yet by the car.
  private var alertForCar: PhoneAlert?

  init(assist: PhoneAssist, alerts: PhoneAlerts, defaults: UserDefaults) {
    self.assist = assist
    self.alerts = alerts
    self.defaults = defaults
    let initial = Setting.allCases.map { ($0.rawValue, $0.initial) }
    defaults.register(defaults: Dictionary(uniqueKeysWithValues: initial))
    assist.zoneWords = { VoltTexts.spokenZone($0.doubleValue) }
    assist.overspeedWords = { VoltTexts.spokenLimit($0.intValue) }
    alerts.words = { VoltTexts.spoken($0) }
    alerts.onAlert = { [weak self] alert in
      self?.alertForCar = alert
      self?.notices.show(alert)
    }
    alerts.onOver = { [weak self] kinds in
      if let alert = self?.alertForCar, kinds.contains(alert.kind) { self?.alertForCar = nil }
      self?.notices.withdraw(kinds)
    }
    settingsChanged()
  }

  func start() {
    UNUserNotificationCenter.current().delegate = notices
  }

  private func isOn(_ setting: Setting) -> Bool { defaults.bool(forKey: setting.rawValue) }

  /// The driver has just changed one.
  func settingsChanged() {
    assist.showsZones = isOn(.zones)
    assist.saysZones = isOn(.zoneVoice)
    assist.saysOverspeed = isOn(.overspeedVoice)
    assist.toleranceKmh = Int32(defaults.integer(forKey: Setting.tolerance.rawValue))
    alerts.use(prefs: PhoneAlertPrefs(isOn: isOn(.alerts), battery: isOn(.battery), charge: isOn(.charge),
                                      chargerAhead: isOn(.chargerAhead), batteryLost: isOn(.batteryLost),
                                      arrival: isOn(.arrival), voice: isOn(.voice),
                                      reservePercent: Int32(defaults.integer(forKey: Setting.reserve.rawValue))))
  }

  /// Asked when the driver turns the alerts on. False when iOS will not show them.
  func askToNotify(then answer: @escaping (Bool) -> Void) {
    UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { granted, _ in
      DispatchQueue.main.async { answer(granted) }
    }
  }

  /// To call at each position of the guidance.
  func follow(_ location: CLLocation, _ remaining: VoltRemaining) {
    let routing = RoutingManager.routingManager
    assist.follow(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude,
                  passedM: routing.voltPassedMeters, speedMps: location.speed, limitMps: routing.voltSpeedLimit)
    follow(remaining, speed: location.speed)
  }

  /// Without a position too, the level of the battery gets old.
  func follow(_ remaining: VoltRemaining, speed: Double = -1) {
    alerts.follow(remainingKm: remaining.km, remainingS: remaining.seconds,
                  completionPercent: remaining.completionPercent, speedMps: speed)
  }

  func arrived() { alerts.arrived() }

  func takeAlertForCar() -> PhoneAlert? {
    defer { alertForCar = nil }
    return alertForCar
  }
}

/// The voice of the guidance, as the shared rules use it.
final class VoltSpeaker: NSObject, PhoneSpeaker {
  func isOn() -> Bool { MWMTextToSpeech.isTTSEnabled() && MWMTextToSpeech.tts().active }

  func isSpeaking() -> Bool { MWMTextToSpeech.tts().isSpeaking }

  func metersToTurn() -> Double { RoutingManager.routingManager.voltMetersToTurn }

  func speak(text: String) { MWMTextToSpeech.tts().playTurnNotifications([text]) }
}

/// The driving alerts as notifications, one at a time for each priority: only the critical ones make a sound.
final class VoltAlertNotices: NSObject, UNUserNotificationCenterDelegate {
  private static let prefix = "volt.alert."
  private var shown: [String: (kind: EvAlertKind, timeout: DispatchWorkItem)] = [:]

  func show(_ alert: PhoneAlert) {
    let id = Self.prefix + alert.priority.name
    let content = UNMutableNotificationContent()
    content.title = VoltTexts.title(alert)
    content.body = VoltTexts.detail(alert) ?? ""
    if alert.priority == .critical {
      content.sound = .default
      content.interruptionLevel = .active
    } else {
      content.interruptionLevel = .passive
    }
    UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: content, trigger: nil))
    shown[id]?.timeout.cancel()
    let timeout = DispatchWorkItem { [weak self] in self?.remove(id) }
    shown[id] = (alert.kind, timeout)
    DispatchQueue.main.asyncAfter(deadline: .now() + Self.lifetime(alert.priority), execute: timeout)
  }

  /// What they said is no longer true.
  func withdraw(_ kinds: [EvAlertKind]) {
    for (id, notice) in shown where kinds.contains(notice.kind) { remove(id) }
  }

  private func remove(_ id: String) {
    shown.removeValue(forKey: id)?.timeout.cancel()
    UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [id])
  }

  private static func lifetime(_ priority: EvAlertPriority) -> TimeInterval {
    switch priority {
    case .critical: 30 * 60
    case .warning: 10 * 60
    default: 2 * 60
    }
  }

  /// During the guidance the app is on screen, where iOS shows nothing by itself.
  func userNotificationCenter(_: UNUserNotificationCenter, willPresent notification: UNNotification,
                              withCompletionHandler completion: @escaping (UNNotificationPresentationOptions) -> Void) {
    guard notification.request.identifier.hasPrefix(Self.prefix) else { return completion([]) }
    completion([.banner, .list, .sound])
  }
}
