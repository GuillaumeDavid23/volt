import Combine
import VoltEvCore

/// The shortcuts of the home bar, as on Android: the nearest charger or fuel station, then Home and Work. A place not
/// set yet asks for it; a long press on the others changes or removes it.
final class HomeShortcutsView: UIScrollView {
  static let height: CGFloat = 56

  private let row = UIStackView()
  private let garage: VoltVehicles
  private var subscriptions: Set<AnyCancellable> = []

  init(garage: VoltVehicles = .shared) {
    self.garage = garage
    super.init(frame: .zero)
    maximumContentSizeCategory = .extraLarge // The home bar has a fixed height.
    showsHorizontalScrollIndicator = false
    row.spacing = 8
    row.translatesAutoresizingMaskIntoConstraints = false
    addSubview(row)
    NSLayoutConstraint.activate([
      row.topAnchor.constraint(equalTo: contentLayoutGuide.topAnchor),
      row.bottomAnchor.constraint(equalTo: contentLayoutGuide.bottomAnchor, constant: -10),
      row.leadingAnchor.constraint(equalTo: contentLayoutGuide.leadingAnchor),
      row.trailingAnchor.constraint(equalTo: contentLayoutGuide.trailingAnchor),
      row.heightAnchor.constraint(equalTo: frameLayoutGuide.heightAnchor, constant: -10),
    ])
    let car = garage.$vehicles.map { $0.first { $0.active }?.id }.removeDuplicates()
    car.combineLatest(garage.places.$home, garage.places.$work)
      .sink { [weak self] _ in
        // A published value is not there yet when it is announced.
        DispatchQueue.main.async { self?.show() }
      }
      .store(in: &subscriptions)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func show() {
    row.arrangedSubviews.forEach { $0.removeFromSuperview() }
    for kind in garage.nearest.kinds {
      let detail = VoltString("volt_nearest_chip_hint")
      let chip = chip(VoltTexts.title(kind), detail, kind.symbol) { VoltScreens.openNearest(kind) }
      chip.accessibilityIdentifier = kind == .charger ? "nearestCharger" : "nearestFuel"
      row.addArrangedSubview(chip)
    }
    for kind in VoltPlaces.kinds { row.addArrangedSubview(chip(kind, garage.places[kind])) }
  }

  private func chip(_ kind: EvShortcutKind, _ place: PhonePlace?) -> UIButton {
    let title = VoltTexts.title(kind)
    guard let place else {
      return chip(title, VoltString("volt_home_place_set_address"), kind.symbol, asks: true) { VoltScreens.askPlace(kind) }
    }
    let chip = chip(title, place.name, kind.symbol) { VoltScreens.route(to: place) }
    chip.menu = UIMenu(title: title, children: [
      UIAction(title: VoltString("volt_place_change")) { _ in VoltScreens.askPlace(kind) },
      UIAction(title: VoltString("volt_place_charge")) { _ in VoltScreens.askCharge(at: kind) },
      UIAction(title: VoltString("volt_place_clear"), attributes: .destructive) { [garage] _ in garage.places.clear(kind) },
    ])
    return chip
  }

  private func chip(_ title: String, _ detail: String, _ symbol: String, asks: Bool = false,
                    action: @escaping () -> Void) -> UIButton {
    var look = UIButton.Configuration.filled()
    look.baseBackgroundColor = .pressBackground
    look.baseForegroundColor = .linkBlue
    look.background.cornerRadius = 12
    look.contentInsets = NSDirectionalEdgeInsets(top: 0, leading: 12, bottom: 0, trailing: 12)
    look.image = UIImage(systemName: symbol)
    look.imagePadding = 8
    look.titleLineBreakMode = .byTruncatingTail
    look.subtitleLineBreakMode = .byTruncatingTail
    look.attributedTitle = AttributedString(title, attributes: AttributeContainer([
      .font: UIFont.semibold14.dynamic, .foregroundColor: UIColor.blackPrimaryText,
    ]))
    look.attributedSubtitle = AttributedString(detail, attributes: AttributeContainer([
      .font: UIFont.preferredFont(forTextStyle: .caption1),
      .foregroundColor: asks ? UIColor.linkBlue : UIColor.blackSecondaryText,
    ]))
    let button = UIButton(configuration: look, primaryAction: UIAction { _ in action() })
    button.contentHorizontalAlignment = .leading
    // The address of a place may be long.
    button.widthAnchor.constraint(lessThanOrEqualToConstant: 220).isActive = true
    return button
  }
}
