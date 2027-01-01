import Combine
import VoltEvCore

/// The screens of the first start: welcome, vehicle, maps. The rules are in the Kotlin code shared with Android
/// (FirstRun.kt). Main thread only.
final class VoltFirstRun: ObservableObject {
  private static let key = "volt_first_run"

  @Published private(set) var step: EvFirstRunStep?
  private(set) var position = 1
  private(set) var count = 1

  private let core: PhoneFirstRun

  init(facts: @escaping () -> EvFirstRunFacts, defaults: UserDefaults) {
    core = PhoneFirstRun(line: defaults.string(forKey: Self.key), facts: facts) { defaults.set($0, forKey: Self.key) }
  }

  /// What was done in another screen decides what comes next.
  func refresh() {
    position = Int(core.position)
    count = Int(core.count)
    step = core.step
  }

  func next() {
    core.next()
    refresh()
  }

  func back() {
    core.back()
    refresh()
  }

  func finish() {
    core.finish()
    refresh()
  }
}
