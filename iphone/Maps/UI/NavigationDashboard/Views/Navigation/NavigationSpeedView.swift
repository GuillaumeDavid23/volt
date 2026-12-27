/// VoltNav: the speed during the guidance and the speed limit beside it, under the maneuver, as on Android.
@objc
final class NavigationSpeedView: UIView {
  private enum Constants {
    static let size: CGFloat = 60
    static let limitSize: CGFloat = 52
    static let limitBorder: CGFloat = 5
  }

  private let cardView = UIView()
  private let speedLabel = UILabel()
  private let unitLabel = UILabel()
  private let limitLabel = UILabel()

  override init(frame: CGRect) {
    super.init(frame: frame)
    setupView()
    layout()
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  @objc
  func update(_ info: MWMNavigationDashboardEntity) {
    let speed = max(LocationManager.lastLocation()?.speed ?? 0, 0)
    let measure = Measure(asSpeed: speed)
    speedLabel.text = String(Int(measure.value.rounded()))
    unitLabel.text = measure.unit

    // Negative: unknown, zero: no limit.
    let limit = info.speedLimitMps
    limitLabel.isHidden = limit < 0
    limitLabel.text = limit == 0 ? "∞" : Measure(asSpeed: max(limit, 0)).valueAsString

    let isCameraExceeded = MWMRouter.isSpeedCamLimitExceeded()
    cardView.backgroundColor = isCameraExceeded ? .buttonRed : .whitePrimary
    speedLabel.textColor = isCameraExceeded ? .white : (limit > 0 && speed > limit ? .buttonRed : .blackPrimaryText)
    unitLabel.textColor = isCameraExceeded ? .white : .blackSecondaryText
  }

  private func setupView() {
    isUserInteractionEnabled = false
    layer.shadowColor = UIColor.black.cgColor
    layer.shadowOpacity = 0.2
    layer.shadowRadius = 4
    layer.shadowOffset = CGSize(width: 0, height: 2)

    cardView.layer.cornerRadius = 16
    cardView.layer.cornerCurve = .continuous
    speedLabel.font = .monospacedDigitSystemFont(ofSize: 24, weight: .bold)
    unitLabel.font = .medium12
    limitLabel.font = .monospacedDigitSystemFont(ofSize: 20, weight: .bold)
    limitLabel.textColor = .black
    limitLabel.backgroundColor = .white
    limitLabel.layer.borderColor = UIColor.speedLimitRed.cgColor
    limitLabel.layer.borderWidth = Constants.limitBorder
    limitLabel.layer.cornerRadius = Constants.limitSize / 2
    limitLabel.clipsToBounds = true
    limitLabel.isHidden = true
    for label in [speedLabel, unitLabel, limitLabel] {
      label.textAlignment = .center
      label.configureSingleLineAutoScaling()
    }
  }

  private func layout() {
    let texts = UIStackView(arrangedSubviews: [speedLabel, unitLabel])
    texts.axis = .vertical
    cardView.addSubview(texts)
    let row = UIStackView(arrangedSubviews: [cardView, limitLabel])
    row.spacing = 8
    row.alignment = .center
    addSubview(row)
    [texts, row].forEach { $0.translatesAutoresizingMaskIntoConstraints = false }
    NSLayoutConstraint.activate([
      row.leadingAnchor.constraint(equalTo: leadingAnchor),
      row.trailingAnchor.constraint(equalTo: trailingAnchor),
      row.topAnchor.constraint(equalTo: topAnchor),
      row.bottomAnchor.constraint(equalTo: bottomAnchor),
      cardView.widthAnchor.constraint(equalToConstant: Constants.size),
      cardView.heightAnchor.constraint(equalToConstant: Constants.size),
      limitLabel.widthAnchor.constraint(equalToConstant: Constants.limitSize),
      limitLabel.heightAnchor.constraint(equalToConstant: Constants.limitSize),
      texts.centerYAnchor.constraint(equalTo: cardView.centerYAnchor),
      texts.leadingAnchor.constraint(equalTo: cardView.leadingAnchor, constant: 4),
      texts.trailingAnchor.constraint(equalTo: cardView.trailingAnchor, constant: -4),
    ])
  }
}
