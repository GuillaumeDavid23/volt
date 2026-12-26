import Combine
import VoltEvCore

/// What the route being prepared takes, and what is left on arrival. A tap gives what is missing: a car, or a level.
final class TripEnergyView: UIControl {
  private let icon = UIImageView()
  private let energyLabel = UILabel()
  private let noteLabel = UILabel()
  private var subscriptions: Set<AnyCancellable> = []

  init(garage: VoltVehicles = .shared) {
    super.init(frame: .zero)
    layout()
    addAction(UIAction { _ in VoltScreens.openLevel() }, for: .touchUpInside)
    garage.$hasRoute.combineLatest(garage.$vehicles, garage.$trip, garage.charging.$plan)
      .sink { [weak self, weak garage] hasRoute, vehicles, trip, plan in
        self?.show(trip, of: vehicles.first { $0.active }, hasRoute: hasRoute && !plan.replacesRouteEnergy,
                   online: garage?.isWeatherOnline ?? false)
      }
      .store(in: &subscriptions)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func layout() {
    accessibilityIdentifier = "tripEnergy"
    isAccessibilityElement = true
    accessibilityTraits = .button
    backgroundColor = .pressBackground
    layer.cornerRadius = 12
    layer.cornerCurve = .continuous
    energyLabel.font = UIFont.semibold16.dynamic
    noteLabel.font = UIFont.preferredFont(forTextStyle: .caption1)
    noteLabel.textColor = .blackSecondaryText
    for label in [energyLabel, noteLabel] {
      label.numberOfLines = 0
      label.adjustsFontForContentSizeCategory = true
    }
    icon.contentMode = .scaleAspectFit
    icon.setContentHuggingPriority(.required, for: .horizontal)
    icon.setContentCompressionResistancePriority(.required, for: .horizontal)

    let texts = UIStackView(arrangedSubviews: [energyLabel, noteLabel])
    texts.axis = .vertical
    texts.spacing = 2
    let row = UIStackView(arrangedSubviews: [icon, texts])
    row.spacing = 12
    row.alignment = .center
    row.isUserInteractionEnabled = false
    row.translatesAutoresizingMaskIntoConstraints = false
    addSubview(row)
    NSLayoutConstraint.activate([
      row.topAnchor.constraint(equalTo: topAnchor, constant: 10),
      row.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -10),
      row.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 12),
      row.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -12),
    ])
  }

  private func show(_ trip: PhoneTrip?, of vehicle: PhoneVehicle?, hasRoute: Bool, online: Bool) {
    let text: String? = if let vehicle {
      trip.flatMap { VoltTexts.trip($0, of: vehicle) }
    } else {
      VoltString("volt_finhome_vehicle_add")
    }
    isHidden = !hasRoute || text == nil
    energyLabel.text = text
    noteLabel.text = trip.flatMap { VoltTexts.weather($0, online: online) }
    noteLabel.isHidden = noteLabel.text == nil
    accessibilityLabel = [text, noteLabel.text].compactMap { $0 }.joined(separator: ", ")

    let isElectric = vehicle?.powertrain.hasBattery ?? true
    icon.image = UIImage(systemName: vehicle == nil ? "car.fill" : isElectric ? "bolt.fill" : "fuelpump.fill")
    let color: UIColor = trip?.arrival?.kind.voltColor ?? .blackPrimaryText
    energyLabel.textColor = color
    icon.tintColor = vehicle == nil ? .linkBlue : color
  }
}

extension PhoneArrivalKind {
  var isWarning: Bool { self == .low || self == .insufficient }

  /// Red only when the car cannot get there.
  var voltColor: UIColor {
    switch self {
    case .insufficient: .buttonRed
    case .low: .voltWarning
    default: .blackPrimaryText
    }
  }
}
