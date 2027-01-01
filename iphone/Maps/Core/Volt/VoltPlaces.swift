import Combine
import VoltEvCore

/// Home and Work, kept on the phone by the Kotlin code shared with Android. Main thread only.
final class VoltPlaces: ObservableObject {
  static let kinds: [EvShortcutKind] = [.home, .work]

  @Published private(set) var home: PhonePlace?
  @Published private(set) var work: PhonePlace?

  private let core: PhonePlaces

  init(core: PhonePlaces) {
    self.core = core
    read()
  }

  subscript(kind: EvShortcutKind) -> PhonePlace? { kind == .home ? home : work }

  /// False when there is no such position: what was set before stays.
  @discardableResult
  func set(_ kind: EvShortcutKind, name: String, at coordinate: CLLocationCoordinate2D) -> Bool {
    let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
    let isSet = core.set(kind: kind, name: name.isEmpty ? VoltTexts.title(kind) : name, latitude: coordinate.latitude,
                         longitude: coordinate.longitude)
    read()
    return isSet
  }

  /// Power of the usual charge there, 0 when the driver said none.
  func chargeKw(_ kind: EvShortcutKind) -> Double { core.chargeKw(kind: kind) }

  func setCharge(_ kind: EvShortcutKind, kw: Double) { core.setCharge(kind: kind, kw: kw) }

  func clear(_ kind: EvShortcutKind) {
    core.clear(kind: kind)
    read()
  }

  private func read() {
    home = core.get(kind: .home)
    work = core.get(kind: .work)
  }
}
