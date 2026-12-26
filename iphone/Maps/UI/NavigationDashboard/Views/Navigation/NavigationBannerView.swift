/// VoltNav: the next maneuver of the guidance, as on Android: arrow, distance and street, then the maneuver after it.
@objc
final class NavigationBannerView: SolidTouchView {
  private enum Constants {
    static let arrowSize: CGFloat = 56
    static let nextArrowSize: CGFloat = 24
    static let cornerRadius: CGFloat = 20
    static let spacing: CGFloat = 16
  }

  private let cardView = UIView()
  private let arrowView = UIImageView()
  private let exitLabel = UILabel()
  private let distanceLabel = UILabel()
  private let streetLabel = UILabel()
  private let nextView = UIView()
  private let nextLabel = UILabel()
  private let nextArrowView = UIImageView()
  private lazy var emptyHeight = heightAnchor.constraint(equalToConstant: 0)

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
    let street = info.streetName ?? ""
    let hasTurn = info.turnImage != nil
    setEmpty(!hasTurn && street.isEmpty)

    arrowView.image = info.turnImage?.withRenderingMode(.alwaysTemplate)
    arrowView.isHidden = !hasTurn
    exitLabel.text = info.roundExitNumber == 0 ? nil : String(info.roundExitNumber)
    distanceLabel.text = [info.distanceToTurn, info.turnUnits].compactMap { $0 }.joined(separator: "\u{00A0}")
    distanceLabel.isHidden = !hasTurn
    streetLabel.text = street
    streetLabel.isHidden = street.isEmpty
    nextArrowView.image = info.nextTurnImage?.withRenderingMode(.alwaysTemplate)
    nextView.isHidden = !hasTurn || info.nextTurnImage == nil
  }

  private func setEmpty(_ isEmpty: Bool) {
    isHidden = isEmpty
    emptyHeight.isActive = isEmpty
  }

  private func setupView() {
    layer.shadowColor = UIColor.black.cgColor
    layer.shadowOpacity = 0.25
    layer.shadowRadius = 6
    layer.shadowOffset = CGSize(width: 0, height: 2)

    cardView.backgroundColor = .voltNavBanner
    cardView.layer.cornerRadius = Constants.cornerRadius
    cardView.layer.cornerCurve = .continuous
    cardView.clipsToBounds = true
    nextView.backgroundColor = .voltNavBannerNext

    for view in [arrowView, nextArrowView] {
      view.tintColor = .voltNavArrow
      view.contentMode = .scaleAspectFit
    }
    exitLabel.font = .bold20
    exitLabel.textColor = .white
    distanceLabel.font = UIFont.monospacedDigitSystemFont(ofSize: 32, weight: .bold).dynamic(maxSize: 44)
    distanceLabel.textColor = .white
    distanceLabel.configureSingleLineAutoScaling()
    streetLabel.font = UIFont.semibold18.dynamic(maxSize: 26)
    streetLabel.textColor = .white
    streetLabel.numberOfLines = 2
    nextLabel.text = VoltString("volt_nav_then")
    nextLabel.font = UIFont.medium15.dynamic(maxSize: 22)
    nextLabel.textColor = .voltOnNavBannerSecondary
    [distanceLabel, streetLabel, nextLabel].forEach { $0.adjustsFontForContentSizeCategory = true }
    setEmpty(true)
  }

  private func layout() {
    let texts = UIStackView(arrangedSubviews: [distanceLabel, streetLabel])
    texts.axis = .vertical
    texts.spacing = 2
    let turn = UIStackView(arrangedSubviews: [arrowView, texts])
    turn.spacing = Constants.spacing
    turn.alignment = .center
    turn.isLayoutMarginsRelativeArrangement = true
    turn.directionalLayoutMargins = NSDirectionalEdgeInsets(top: 12, leading: 16, bottom: 12, trailing: 16)
    let content = UIStackView(arrangedSubviews: [turn, nextView])
    content.axis = .vertical

    addSubview(cardView)
    cardView.addSubview(content)
    arrowView.addSubview(exitLabel)
    [nextLabel, nextArrowView].forEach(nextView.addSubview)
    [cardView, content, exitLabel, nextLabel, nextArrowView].forEach { $0.translatesAutoresizingMaskIntoConstraints = false }

    // Gives way to the empty height.
    let bottom = cardView.bottomAnchor.constraint(equalTo: bottomAnchor)
    bottom.priority = UILayoutPriority(999)
    NSLayoutConstraint.activate([
      cardView.leadingAnchor.constraint(equalTo: leadingAnchor),
      cardView.trailingAnchor.constraint(equalTo: trailingAnchor),
      cardView.topAnchor.constraint(equalTo: topAnchor),
      bottom,

      content.leadingAnchor.constraint(equalTo: cardView.leadingAnchor),
      content.trailingAnchor.constraint(equalTo: cardView.trailingAnchor),
      content.topAnchor.constraint(equalTo: cardView.topAnchor),
      content.bottomAnchor.constraint(equalTo: cardView.bottomAnchor),

      arrowView.widthAnchor.constraint(equalToConstant: Constants.arrowSize),
      arrowView.heightAnchor.constraint(equalToConstant: Constants.arrowSize),
      exitLabel.centerXAnchor.constraint(equalTo: arrowView.centerXAnchor),
      exitLabel.centerYAnchor.constraint(equalTo: arrowView.centerYAnchor),

      nextLabel.leadingAnchor.constraint(equalTo: nextView.leadingAnchor, constant: 16),
      nextLabel.topAnchor.constraint(equalTo: nextView.topAnchor, constant: 8),
      nextLabel.bottomAnchor.constraint(equalTo: nextView.bottomAnchor, constant: -8),
      nextArrowView.leadingAnchor.constraint(equalTo: nextLabel.trailingAnchor, constant: 12),
      nextArrowView.centerYAnchor.constraint(equalTo: nextLabel.centerYAnchor),
      nextArrowView.widthAnchor.constraint(equalToConstant: Constants.nextArrowSize),
      nextArrowView.heightAnchor.constraint(equalToConstant: Constants.nextArrowSize),
    ])
  }

  override var visibleAreaAffectDirections: MWMAvailableAreaAffectDirections {
    alternative(iPhone: [], iPad: .top)
  }

  override var placePageAreaAffectDirections: MWMAvailableAreaAffectDirections {
    alternative(iPhone: [], iPad: .top)
  }

  override var sideButtonsAreaAffectDirections: MWMAvailableAreaAffectDirections {
    .top
  }

  override var trackRecordingButtonAreaAffectDirections: MWMAvailableAreaAffectDirections {
    .top
  }
}
