import Combine
import VoltEvCore

/// Why the route being prepared leaves the obvious way: the closures it goes around.
final class TripClosureView: TripAdviceView {
  private var subscription: AnyCancellable?

  init(traffic: VoltTraffic = VoltVehicles.shared.traffic) {
    super.init(identifier: "tripClosure")
    subscription = traffic.$avoided.sink { [weak self] closures in
      self?.show(nil, status: closures.map(VoltTexts.avoided), tone: .plain, choices: [])
    }
  }

  @available(*, unavailable)
  required init(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }
}
