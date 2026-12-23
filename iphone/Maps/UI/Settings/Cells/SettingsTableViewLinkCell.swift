@objc
final class SettingsTableViewLinkCell: MWMTableViewCell {
  override init(style _: UITableViewCell.CellStyle, reuseIdentifier: String?) {
    super.init(style: .value1, reuseIdentifier: reuseIdentifier)
    setupCell()
  }

  @available(*, unavailable)
  required init?(coder: NSCoder) {
    super.init(coder: coder)
  }

  override func awakeFromNib() {
    super.awakeFromNib()
    setupCell()
  }

  private func setupCell() {
    setStyle(.background)
    textLabel?.setFontStyle(.regular17, color: .blackPrimary)
    textLabel?.numberOfLines = 0
    textLabel?.lineBreakMode = .byWordWrapping
    detailTextLabel?.setFontStyle(.regular17, color: .blackSecondary)
    accessoryType = .disclosureIndicator
    selectionStyle = .default
  }

  @objc func config(title: String, info: String?) {
    textLabel?.text = title
    detailTextLabel?.text = info
    detailTextLabel?.isHidden = info == nil
  }
}

/// VoltNav: an entry of the first settings screen: icon, name and what it holds.
final class SettingsTableViewCategoryCell: MWMTableViewCell {
  private enum Constants {
    static let iconSize: CGFloat = 32
    static let symbolSize: CGFloat = 16
  }

  func config(title: String, summary: String?, symbolName: String) {
    setStyle(.background)
    var content = UIListContentConfiguration.subtitleCell()
    content.text = title
    content.textProperties.font = .preferredFont(forTextStyle: .body)
    content.textProperties.color = .blackPrimaryText
    content.secondaryText = summary
    content.secondaryTextProperties.font = .preferredFont(forTextStyle: .footnote)
    content.secondaryTextProperties.color = .blackSecondaryText
    content.textToSecondaryTextVerticalPadding = 2
    content.image = Self.icon(symbolName)
    content.directionalLayoutMargins = NSDirectionalEdgeInsets(top: 12, leading: 0, bottom: 12, trailing: 8)
    contentConfiguration = content
    accessoryType = .disclosureIndicator
  }

  /// White symbol on a colored tile, as in the settings of iOS.
  private static func icon(_ symbolName: String) -> UIImage? {
    let configuration = UIImage.SymbolConfiguration(pointSize: Constants.symbolSize, weight: .semibold)
    guard let symbol = UIImage(systemName: symbolName, withConfiguration: configuration)?
      .withTintColor(.voltNavArrow, renderingMode: .alwaysOriginal) else { return nil }
    let bounds = CGRect(x: 0, y: 0, width: Constants.iconSize, height: Constants.iconSize)
    return UIGraphicsImageRenderer(bounds: bounds).image { _ in
      UIColor.voltNavBanner.setFill()
      UIBezierPath(roundedRect: bounds, cornerRadius: 8).fill()
      symbol.draw(at: CGPoint(x: (bounds.width - symbol.size.width) / 2, y: (bounds.height - symbol.size.height) / 2))
    }
  }
}
