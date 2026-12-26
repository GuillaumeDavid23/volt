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
    let fix = PhoneFix.of(location, now: now)
    guard fix.isUsable else { return done(.oldPosition) }
    core.look(kind: kind, from: fix) { done(.stops($0 ?? [], staleMinutes: fix.staleMinutes?.intValue)) }
  }
}
