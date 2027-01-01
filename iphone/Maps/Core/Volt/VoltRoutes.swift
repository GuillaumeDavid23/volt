import Combine
import VoltEvCore

/// The routes proposed for the trip being prepared, compared with their charges. The rules are in the Kotlin code shared
/// with Android (PhoneRoutes.kt). Main thread only, as that code.
final class VoltRoutes: ObservableObject {
  struct Shown {
    /// Empty when there is no choice.
    let routes: [PhoneRoute]
    let isSearching: Bool
    let foundNone: Bool
    /// The route the driver chose could not be kept.
    let isChoiceRefused: Bool
  }

  @Published private(set) var shown: Shown

  private let core: PhoneRoutes

  init(core: PhoneRoutes) {
    self.core = core
    shown = Self.read(core)
    core.onChange = { [weak self] in
      guard let self else { return }
      shown = Self.read(self.core)
    }
    core.onSwitch = { Toast.show(withText: VoltString("volt_route_switched")) }
  }

  /// The router has finished looking for other routes.
  func variantsReady() {
    core.variantsReady()
  }

  /// False when the trip has changed since the route was shown.
  @discardableResult
  func choose(_ route: PhoneRoute) -> Bool {
    core.choose(route: route)
  }

  private static func read(_ core: PhoneRoutes) -> Shown {
    Shown(routes: core.routes, isSearching: core.isSearching, foundNone: core.foundNone,
          isChoiceRefused: core.isChoiceRefused)
  }
}
