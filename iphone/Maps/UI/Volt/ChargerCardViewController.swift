import VoltEvCore

/// What the open data says of the charger at a place, or beside it: its power, what the car gets there, its hours. The
/// use of the points in real time is not known, and said so.
final class ChargerCardViewController: UIViewController {
  private let charger: PhoneCharger
  private let car: String?
  private let date: String?

  init(charger: PhoneCharger, car: String?, date: String?) {
    self.charger = charger
    self.car = car
    self.date = date
    super.init(nibName: nil, bundle: nil)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.setStyle(.background)
    view.accessibilityIdentifier = "chargerCard"
    let station = charger.station
    let connectors = VoltTexts.join(station.connectors.map(VoltTexts.connector))
    // The power is said with its class, above the rest.
    let facts = VoltTexts.facts(station).filter { $0 != VoltString("volt_trip_station_power", Int(station.powerKw.rounded())) }
    let labels: [UILabel?] = [
      label(VoltTexts.title(charger), .headline),
      label(VoltTexts.power(charger), .body),
      connectors.isEmpty ? nil : label(connectors, .body),
      car.map { label(VoltTexts.fit(charger, car: $0).joined(separator: "\n"), .subheadline, fitColor) },
      label((facts + [VoltTexts.hours(charger.hours)]).joined(separator: "\n"), .subheadline),
      VoltTexts.others(charger).map { label($0, .subheadline, .blackSecondaryText) },
      label(VoltString("volt_charger_availability_unknown"), .footnote, .blackSecondaryText),
      label(VoltTexts.source(date), .caption1, .blackSecondaryText),
    ]
    let stack = UIStackView(arrangedSubviews: labels.compactMap { $0 })
    stack.axis = .vertical
    stack.spacing = 6
    stack.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(stack)
    NSLayoutConstraint.activate([
      stack.topAnchor.constraint(equalTo: view.topAnchor, constant: 12),
      stack.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -12),
      stack.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 16),
      stack.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -16),
    ])
  }

  private var fitColor: UIColor {
    charger.fitsVehicle?.boolValue == false ? .voltWarning : .blackPrimaryText
  }

  private func label(_ text: String, _ style: UIFont.TextStyle, _ color: UIColor = .blackPrimaryText) -> UILabel {
    let label = UILabel()
    label.text = text
    label.font = .preferredFont(forTextStyle: style)
    label.adjustsFontForContentSizeCategory = true
    label.textColor = color
    label.numberOfLines = 0
    return label
  }
}
