import Combine
import VoltEvCore

/// The row of the home bar, as on Android: the active car on one side, the energy it has left on the other.
final class HomeVehicleView: UIView {
  static let height: CGFloat = 60

  private let vehicleButton = UIButton(type: .system)
  private let levelButton = UIButton(type: .system)
  private let bar = UIProgressView(progressViewStyle: .bar)
  private var subscriptions: Set<AnyCancellable> = []

  init(garage: VoltVehicles = .shared) {
    super.init(frame: .zero)
    maximumContentSizeCategory = .extraLarge // The home bar has a fixed height.
    layout()
    vehicleButton.addAction(UIAction { [weak self] _ in
      guard let self else { return }
      VoltScreens.chooseVehicle(from: vehicleButton)
    }, for: .touchUpInside)
    levelButton.addAction(UIAction { _ in
      if garage.charge.isRunning { VoltScreens.openCharge() } else { VoltScreens.openLevel() }
    }, for: .touchUpInside)
    garage.$vehicles.combineLatest(garage.$level, garage.charge.$isRunning)
      .sink { [weak self] in self?.show($0.first { $0.active }, $1, isCharging: $2) }
      .store(in: &subscriptions)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func layout() {
    for button in [vehicleButton, levelButton] {
      var look = UIButton.Configuration.plain()
      look.contentInsets = NSDirectionalEdgeInsets(top: 0, leading: 8, bottom: 12, trailing: 8)
      look.titleLineBreakMode = .byTruncatingTail
      look.imagePadding = 10
      button.configuration = look
    }
    vehicleButton.contentHorizontalAlignment = .leading
    vehicleButton.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
    vehicleButton.accessibilityIdentifier = "homeVehicle"
    levelButton.contentHorizontalAlignment = .trailing
    levelButton.setContentHuggingPriority(.required, for: .horizontal)
    levelButton.accessibilityIdentifier = "homeLevel"
    bar.progressTintColor = .linkBlue
    bar.trackTintColor = .blackDividers

    let row = UIStackView(arrangedSubviews: [vehicleButton, levelButton])
    for view in [row, bar] {
      view.translatesAutoresizingMaskIntoConstraints = false
      addSubview(view)
    }
    NSLayoutConstraint.activate([
      row.topAnchor.constraint(equalTo: topAnchor),
      row.bottomAnchor.constraint(equalTo: bottomAnchor),
      row.leadingAnchor.constraint(equalTo: leadingAnchor),
      row.trailingAnchor.constraint(equalTo: trailingAnchor),
      bar.leadingAnchor.constraint(equalTo: levelButton.leadingAnchor, constant: 8),
      bar.trailingAnchor.constraint(equalTo: levelButton.trailingAnchor, constant: -8),
      bar.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -8),
    ])
  }

  private func show(_ vehicle: PhoneVehicle?, _ level: PhoneLevel, isCharging: Bool) {
    vehicleButton.configuration?.image = UIImage(systemName: vehicle == nil ? "plus.circle.fill" : "car.fill")
    vehicleButton.configuration?.baseForegroundColor = .linkBlue
    levelButton.isHidden = vehicle == nil
    guard let vehicle else {
      bar.isHidden = true
      vehicleButton.configuration?.attributedTitle = title(VoltString("volt_finhome_vehicle_add"), .linkBlue)
      vehicleButton.configuration?.attributedSubtitle = nil
      vehicleButton.accessibilityLabel = VoltString("volt_finhome_vehicle_add")
      return
    }
    let detail = VoltTexts.detail(level, in: vehicle)
    vehicleButton.configuration?.attributedTitle = title(vehicle.name, .blackPrimaryText)
    vehicleButton.configuration?.attributedSubtitle = AttributedString(detail, attributes: AttributeContainer([
      .font: UIFont.preferredFont(forTextStyle: .caption1), .foregroundColor: UIColor.blackSecondaryText,
    ]))
    vehicleButton.accessibilityLabel = VoltString("volt_finhome_vehicle_choose_desc", vehicle.name)

    let share = vehicle.powertrain.hasBattery ? level.percent : level.fuelPercent
    let known = vehicle.powertrain.hasBattery ? level.percent != nil : level.fuelLiters != nil
    let left = VoltTexts.left(level, in: vehicle)
    levelButton.configuration?.attributedTitle = title(left, known ? .blackPrimaryText : .linkBlue)
    levelButton.accessibilityLabel = VoltString(
      vehicle.powertrain.hasBattery ? "volt_finhome_battery_edit_desc" : "volt_a6_fuel_edit_desc",
      known ? "\(left), \(detail)" : detail
    )
    if isCharging {
      // The level is the one before the charge: its screen tells the estimate.
      levelButton.configuration?.attributedTitle = title(VoltString("volt_prep_charging"), .linkBlue)
      levelButton.accessibilityLabel = VoltString("volt_prep_charging")
    }
    bar.isHidden = share == nil || isCharging
    bar.progress = (share?.floatValue ?? 0) / 100
  }

  private func title(_ text: String, _ color: UIColor) -> AttributedString {
    AttributedString(text, attributes: AttributeContainer([
      .font: UIFont.preferredFont(forTextStyle: .headline), .foregroundColor: color,
    ]))
  }
}
