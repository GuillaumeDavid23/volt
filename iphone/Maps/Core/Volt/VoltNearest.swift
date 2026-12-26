import VoltEvCore

/// « La plus proche »: what iOS gives the rules shared with Android (PhoneNearest.kt). Main thread only.
final class VoltNearest {
  /// The position is asked first: without a good one, the stops of another place would be offered.
  enum Answer {
    case noPosition
    case oldPosition
    /// [staleMinutes] when the position is not fresh. No stop when nothing is known around it.
    case stops([PhoneNear], staleMinutes: Int?)
  }

  private let core: PhoneNearest

  init(core: PhoneNearest) {
    self.core = core
  }

  /// What the car fills with: chargers without a car.
  var kinds: [PhoneNearestKind] { core.kinds }

  /// Only the last request is answered.
  func look(_ kind: PhoneNearestKind, from location: CLLocation? = LocationManager.lastLocation(), now: Date = Date(),
            _ done: @escaping (Answer) -> Void) {
    guard let location else { return done(.noPosition) }
    let fix = PhoneFix(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude,
                       accuracyM: location.horizontalAccuracy,
                       // The clock of the satellites may be a little ahead of the one of the phone.
                       ageMs: Int64(max(0, now.timeIntervalSince(location.timestamp)) * 1000),
                       bearingDeg: location.course, speedMps: location.speed)
    guard fix.isUsable else { return done(.oldPosition) }
    core.look(kind: kind, from: fix) { done(.stops($0 ?? [], staleMinutes: fix.staleMinutes?.intValue)) }
  }
}
