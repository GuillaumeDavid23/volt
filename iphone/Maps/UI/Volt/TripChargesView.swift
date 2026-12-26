import Combine
import VoltEvCore

/// The charges of the route being prepared, under its energy: where the search is, what the driver must choose, and the
/// way to every stop. Hidden when there is nothing to say.
final class TripChargesView: UIStackView {
  private let charging: VoltCharging
  private let summaryLabel = UILabel()
  private let statusLabel = UILabel()
  private let spinner = UIActivityIndicatorView(style: .medium)
  private let buttons = UIStackView()
  private var subscription: AnyCancellable?

  init(charging: VoltCharging = VoltVehicles.shared.charging) {
    self.charging = charging
    super.init(frame: .zero)
    layout()
    subscription = charging.$plan.sink { [weak self] in self?.show($0) }
  }

  @available(*, unavailable)
  required init(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func layout() {
    accessibilityIdentifier = "tripCharges"
    axis = .vertical
    spacing = 8
    isLayoutMarginsRelativeArrangement = true
    directionalLayoutMargins = .init(top: 10, leading: 12, bottom: 10, trailing: 12)
    backgroundColor = .pressBackground
    layer.cornerRadius = 12
    layer.cornerCurve = .continuous
    summaryLabel.font = UIFont.semibold16.dynamic
    summaryLabel.textColor = .blackPrimaryText
    statusLabel.font = UIFont.preferredFont(forTextStyle: .subheadline)
    for label in [summaryLabel, statusLabel] {
      label.numberOfLines = 0
      label.adjustsFontForContentSizeCategory = true
    }
    spinner.setContentHuggingPriority(.required, for: .horizontal)
    let status = UIStackView(arrangedSubviews: [spinner, statusLabel])
    status.spacing = 10
    status.alignment = .center
    buttons.axis = .vertical
    buttons.spacing = 6
    for view in [summaryLabel, status, buttons] { addArrangedSubview(view) }
  }

  private func show(_ plan: PhonePlan) {
    let status = VoltTexts.status(plan)
    summaryLabel.text = VoltTexts.summary(plan)
    summaryLabel.isHidden = summaryLabel.text == nil
    statusLabel.text = status
    statusLabel.superview?.isHidden = status == nil
    // Work in progress is a plain line; only a real problem gets the color of a warning.
    statusLabel.textColor = plan.canStart ? .voltWarning : .blackSecondaryText
    plan.isWorking ? spinner.startAnimating() : spinner.stopAnimating()

    buttons.arrangedSubviews.forEach { $0.removeFromSuperview() }
    for choice in choices(plan) { buttons.addArrangedSubview(button(choice)) }
    buttons.isHidden = buttons.arrangedSubviews.isEmpty
    isHidden = summaryLabel.isHidden && status == nil && buttons.isHidden
  }

  private struct Choice {
    let title: String
    var isMain = false
    let action: () -> Void
  }

  private func choices(_ plan: PhonePlan) -> [Choice] {
    let charging = charging
    switch plan.state {
    case .asksLevel:
      return [
        Choice(title: VoltString("volt_trip_ask_level"), isMain: true) { VoltScreens.openLevel() },
        Choice(title: VoltString("volt_trip_ask_full")) { charging.assumeFull() },
      ]
    case .noChargers:
      return [Choice(title: VoltString("volt_trip_stations_retry")) { charging.load() }]
    case .unreachable:
      return plan.firstCharger.map { first in
        [Choice(title: VoltTexts.firstCharger(first), isMain: true) { charging.goByFirstCharger() }]
      } ?? []
    case .ready where !plan.stops.isEmpty || plan.offersTopUp:
      return [Choice(title: VoltString("volt_prep_open")) { VoltScreens.openTripPlan() }]
    default: return []
    }
  }

  private func button(_ choice: Choice) -> UIButton {
    var look: UIButton.Configuration = choice.isMain ? .filled() : .gray()
    look.title = choice.title
    look.titleAlignment = .center
    if choice.isMain {
      look.baseBackgroundColor = .voltCta
      look.baseForegroundColor = .voltOnCta
    } else {
      look.baseForegroundColor = .linkBlue
    }
    return UIButton(configuration: look, primaryAction: UIAction { _ in choice.action() })
  }
}

extension PhonePlan {
  /// Whether arriving without the last short charge goes under the reserve: the driver may choose.
  var offersTopUp: Bool { topUp.map { $0.withoutPercent < reservePercent } ?? false }

  /// The energy of the route alone would contradict the plan: it counts no charge, nor the full battery supposed.
  var replacesRouteEnergy: Bool {
    switch state {
    case .none, .unreachable, .noChargers, .routeFailed: false
    case .ready: !stops.isEmpty || assumesFull
    default: true
    }
  }
}
