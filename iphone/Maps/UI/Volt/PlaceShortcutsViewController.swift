import VoltEvCore

/// « Enregistrer comme Domicile, Travail » and « Éviter ce secteur » on the page of a place.
final class PlaceShortcutsViewController: UIViewController {
  private let name: String
  private let coordinate: CLLocationCoordinate2D

  init(name: String, coordinate: CLLocationCoordinate2D) {
    self.name = name
    self.coordinate = coordinate
    super.init(nibName: nil, bundle: nil)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.setStyle(.background)
    let label = UILabel()
    label.text = VoltString("volt_place_save_as")
    label.font = .preferredFont(forTextStyle: .subheadline)
    label.adjustsFontForContentSizeCategory = true
    label.textColor = .blackSecondaryText
    let buttons = UIStackView(arrangedSubviews: VoltPlaces.kinds.map(button))
    buttons.spacing = 8
    buttons.distribution = .fillEqually
    // Large texts get a full row each.
    if traitCollection.preferredContentSizeCategory.isAccessibilityCategory { buttons.axis = .vertical }
    let stack = UIStackView(arrangedSubviews: [label, buttons])
    // Not while driving: a new area never changes the route being followed.
    if !RoutingManager.routingManager.isOnRoute { stack.addArrangedSubview(avoidButton) }
    stack.axis = .vertical
    stack.spacing = 8
    stack.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(stack)
    NSLayoutConstraint.activate([
      stack.topAnchor.constraint(equalTo: view.topAnchor, constant: 12),
      stack.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -12),
      stack.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 16),
      stack.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -16),
    ])
  }

  private func button(_ kind: EvShortcutKind) -> UIButton {
    let button = button(VoltTexts.title(kind), symbol: kind.symbol) { [name, coordinate] in
      VoltScreens.save(kind, name: name, at: coordinate)
    }
    button.accessibilityIdentifier = kind == .home ? "saveAsHome" : "saveAsWork"
    return button
  }

  private var avoidButton: UIButton {
    let button = button(VoltString("volt_place_avoid"), symbol: "nosign") { [name, coordinate] in
      VoltScreens.avoid(name: name, at: coordinate)
    }
    button.accessibilityIdentifier = "avoidPlace"
    return button
  }

  private func button(_ title: String, symbol: String, action: @escaping () -> Void) -> UIButton {
    var look = UIButton.Configuration.gray()
    look.title = title
    look.image = UIImage(systemName: symbol)
    look.imagePadding = 8
    look.baseForegroundColor = .linkBlue
    return UIButton(configuration: look, primaryAction: UIAction { _ in action() })
  }
}
