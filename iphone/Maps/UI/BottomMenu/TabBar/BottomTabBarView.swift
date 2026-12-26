let kExtendedTabBarTappableMargin: CGFloat = -15

/// VoltNav: the home bar of Android, "Where to?" and the menu, in a card above the map.
final class BottomTabBarView: SolidTouchView {
  private enum Constants {
    static let height: CGFloat = 48
    static let padding: CGFloat = 10
    static let margin: CGFloat = 12
    static let maxWidth: CGFloat = 480
  }

  private let cardView = UIView()
  private let vehicleView = HomeVehicleView()
  private var vehicleHeight: NSLayoutConstraint!
  private let shortcutsView = HomeShortcutsView()
  private var shortcutsHeight: NSLayoutConstraint!
  let searchButton = UIButton(type: .system)
  let menuButton = UIButton(type: .system)
  let downloadBadge = UIView()

  override init(frame: CGRect) {
    super.init(frame: frame)
    setupView()
    layout()
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  /// Room for the vehicle and the shortcuts above the search, taken from the map: none when the screen is low.
  var showsVoltRows = false {
    didSet {
      vehicleHeight.constant = showsVoltRows ? HomeVehicleView.height : 0
      shortcutsHeight.constant = showsVoltRows ? HomeShortcutsView.height : 0
      vehicleView.isHidden = !showsVoltRows
      shortcutsView.isHidden = !showsVoltRows
    }
  }

  var voltRowsHeight: CGFloat { vehicleHeight.constant + shortcutsHeight.constant }

  private func setupView() {
    maximumContentSizeCategory = .accessibilityMedium

    cardView.backgroundColor = .whitePrimary
    cardView.layer.cornerRadius = Constants.height / 2 + Constants.padding
    cardView.layer.cornerCurve = .continuous
    cardView.layer.shadowColor = UIColor.black.cgColor
    cardView.layer.shadowOpacity = 0.2
    cardView.layer.shadowRadius = 6
    cardView.layer.shadowOffset = CGSize(width: 0, height: 2)

    var search = UIButton.Configuration.filled()
    search.image = UIImage(resource: .icMenuSearch)
    search.imagePadding = 12
    search.contentInsets = NSDirectionalEdgeInsets(top: 0, leading: 16, bottom: 0, trailing: 16)
    search.cornerStyle = .capsule
    search.baseBackgroundColor = .pressBackground
    search.baseForegroundColor = .blackSecondaryText
    search.titleLineBreakMode = .byTruncatingTail
    search.attributedTitle = AttributedString(VoltString("volt_home_where_to"),
                                              attributes: AttributeContainer([.font: UIFont.preferredFont(forTextStyle: .body)]))
    searchButton.configuration = search
    searchButton.contentHorizontalAlignment = .leading
    searchButton.accessibilityIdentifier = "searchButton"

    var menu = UIButton.Configuration.filled()
    menu.image = UIImage(resource: .icMenuGrid)
    menu.cornerStyle = .capsule
    menu.baseBackgroundColor = .linkBlue.withAlphaComponent(0.12)
    menu.baseForegroundColor = .linkBlue
    menuButton.configuration = menu
    menuButton.accessibilityLabel = VoltString("volt_home_more")
    menuButton.accessibilityIdentifier = "menuButton"

    downloadBadge.setStyleAndApply(.badge)
    downloadBadge.isUserInteractionEnabled = false
  }

  private func layout() {
    addSubview(cardView)
    [vehicleView, shortcutsView, searchButton, menuButton, downloadBadge].forEach(cardView.addSubview)
    [cardView, vehicleView, shortcutsView, searchButton, menuButton, downloadBadge].forEach { $0.translatesAutoresizingMaskIntoConstraints = false }

    // Gives way to the maximum width, and to the empty frame of the bar before the first layout of the map.
    let leading = cardView.leadingAnchor.constraint(equalTo: leadingAnchor, constant: Constants.margin)
    leading.priority = .defaultHigh
    let menuTrailing = menuButton.trailingAnchor.constraint(equalTo: cardView.trailingAnchor, constant: -Constants.padding)
    menuTrailing.priority = .defaultHigh + 1
    vehicleHeight = vehicleView.heightAnchor.constraint(equalToConstant: 0)
    vehicleView.isHidden = true
    shortcutsHeight = shortcutsView.heightAnchor.constraint(equalToConstant: 0)
    shortcutsView.isHidden = true
    NSLayoutConstraint.activate([
      cardView.topAnchor.constraint(equalTo: topAnchor),
      cardView.centerXAnchor.constraint(equalTo: centerXAnchor),
      cardView.widthAnchor.constraint(lessThanOrEqualToConstant: Constants.maxWidth),
      leading,

      vehicleView.topAnchor.constraint(equalTo: cardView.topAnchor, constant: Constants.padding),
      vehicleView.leadingAnchor.constraint(equalTo: searchButton.leadingAnchor),
      vehicleView.trailingAnchor.constraint(equalTo: menuButton.trailingAnchor),
      vehicleHeight,

      shortcutsView.topAnchor.constraint(equalTo: vehicleView.bottomAnchor),
      shortcutsView.leadingAnchor.constraint(equalTo: vehicleView.leadingAnchor),
      shortcutsView.trailingAnchor.constraint(equalTo: vehicleView.trailingAnchor),
      shortcutsHeight,

      searchButton.topAnchor.constraint(equalTo: shortcutsView.bottomAnchor),
      searchButton.bottomAnchor.constraint(equalTo: cardView.bottomAnchor, constant: -Constants.padding),
      searchButton.leadingAnchor.constraint(equalTo: cardView.leadingAnchor, constant: Constants.padding),
      searchButton.heightAnchor.constraint(equalToConstant: Constants.height),

      menuButton.leadingAnchor.constraint(equalTo: searchButton.trailingAnchor, constant: 8),
      menuTrailing,
      menuButton.centerYAnchor.constraint(equalTo: searchButton.centerYAnchor),
      menuButton.widthAnchor.constraint(equalToConstant: Constants.height),
      menuButton.heightAnchor.constraint(equalToConstant: Constants.height),

      downloadBadge.widthAnchor.constraint(equalToConstant: 10),
      downloadBadge.heightAnchor.constraint(equalToConstant: 10),
      downloadBadge.centerXAnchor.constraint(equalTo: menuButton.centerXAnchor, constant: 13),
      downloadBadge.centerYAnchor.constraint(equalTo: menuButton.centerYAnchor, constant: -13),
    ])
  }

  override var placePageAreaAffectDirections: MWMAvailableAreaAffectDirections {
    alternative(iPhone: [], iPad: [.bottom])
  }

  override var widgetsAreaAffectDirections: MWMAvailableAreaAffectDirections {
    [.bottom]
  }

  override var sideButtonsAreaAffectDirections: MWMAvailableAreaAffectDirections {
    [.bottom]
  }

  override func point(inside point: CGPoint, with _: UIEvent?) -> Bool {
    bounds.insetBy(dx: kExtendedTabBarTappableMargin, dy: kExtendedTabBarTappableMargin).contains(point)
  }

  // iPad: let touches beside the card reach the map. iPhone keeps swallowing them: the strip around the card is narrow.
  override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
    let hitView = super.hitTest(point, with: event)
    return isiPad && hitView === self ? nil : hitView
  }
}
