/// VoltNav: the about screen of Android (volt_screen_about.xml) with the components of iOS: version, help, project,
/// legal pages and the mandatory credits.
final class AboutController: MWMTableViewController {
  private struct Row {
    let title: String
    var detail: String?
    let symbolName: String
    let action: (AboutController) -> Void
  }

  private struct Section {
    var header: String?
    var footer: String?
    let rows: [Row]
  }

  private enum Constants {
    static let logoSize: CGFloat = 80
    static let sourceURL = "https://github.com/GuillaumeDavid23/volt"
    static let upstreamURL = "https://organicmaps.app/"
  }

  private let sections: [Section] = [
    Section(rows: [
      Row(title: L("report_a_bug"), detail: AppConstants.contactEmail, symbolName: "envelope.fill") { _ in
        MailComposer.sendBugReportWith(title: "VoltNav Bug Report")
      },
    ]),
    Section(header: VoltString("volt_about_project"), rows: [
      Row(title: VoltString("volt_about_source"), detail: "github.com/GuillaumeDavid23/volt",
          symbolName: "chevron.left.forwardslash.chevron.right") { $0.openUrl(Constants.sourceURL) },
      Row(title: VoltString("volt_about_licenses"), detail: VoltString("volt_about_licenses_summary"),
          symbolName: "doc.text.fill") { $0.showLicenses() },
      Row(title: VoltString("volt_about_upstream"), detail: VoltString("volt_about_upstream_summary"),
          symbolName: "link") { $0.openUrl(Constants.upstreamURL) },
      Row(title: VoltString("volt_about_osm_title"), detail: VoltString("volt_about_osm_summary"),
          symbolName: "map.fill") { $0.openUrl(AppConstants.openStreetMapURL) },
    ]),
    Section(footer: [VoltString("volt_about_fork"), VoltString("volt_about_osm"), VoltString("volt_about_places")]
      .joined(separator: "\n\n"),
      rows: [
        Row(title: L("privacy_policy"), symbolName: "hand.raised.fill") {
          $0.openUrl(AppConstants.siteURL + "confidentialite/")
        },
        Row(title: L("terms_of_use"), symbolName: "checkmark.seal.fill") {
          $0.openUrl(AppConstants.siteURL + "conditions/")
        },
      ]),
  ]

  init() {
    super.init(style: .grouped)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    title = VoltString("volt_cat_about")
    tableView.register(cell: SettingsTableViewCategoryCell.self)
    tableView.rowHeight = UITableView.automaticDimension
    tableView.estimatedRowHeight = 60
    tableView.tableHeaderView = makeHeader()
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    guard let header = tableView.tableHeaderView else { return }
    let height = header.systemLayoutSizeFitting(CGSize(width: tableView.bounds.width, height: 0),
                                                withHorizontalFittingPriority: .required,
                                                verticalFittingPriority: .fittingSizeLevel).height
    guard header.frame.height != height else { return }
    header.frame.size.height = height
    tableView.tableHeaderView = header
  }

  private func makeHeader() -> UIView {
    let logo = UIImageView(image: UIImage(named: "logo"))
    logo.contentMode = .scaleAspectFit
    let name = label("VoltNav", font: .preferredFont(forTextStyle: .title2), color: .blackPrimaryText)
    let tagline = label(VoltString("volt_brand_tagline"), font: .preferredFont(forTextStyle: .subheadline),
                        color: .blackSecondaryText)
    let version = label(Self.version, font: .preferredFont(forTextStyle: .footnote), color: .blackSecondaryText)
    version.isUserInteractionEnabled = true
    version.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(copyVersion)))

    let stack = UIStackView(arrangedSubviews: [logo, name, tagline, version])
    stack.axis = .vertical
    stack.alignment = .center
    stack.spacing = 4
    stack.setCustomSpacing(12, after: logo)
    stack.setCustomSpacing(12, after: tagline)
    stack.translatesAutoresizingMaskIntoConstraints = false
    let header = UIView(frame: CGRect(x: 0, y: 0, width: tableView.bounds.width, height: 200))
    header.addSubview(stack)
    let bottom = stack.bottomAnchor.constraint(equalTo: header.bottomAnchor, constant: -8)
    bottom.priority = .defaultHigh
    NSLayoutConstraint.activate([
      logo.heightAnchor.constraint(equalToConstant: Constants.logoSize),
      logo.widthAnchor.constraint(equalToConstant: Constants.logoSize),
      stack.topAnchor.constraint(equalTo: header.topAnchor, constant: 24),
      stack.leadingAnchor.constraint(equalTo: header.leadingAnchor, constant: 16),
      stack.trailingAnchor.constraint(equalTo: header.trailingAnchor, constant: -16),
      bottom,
    ])
    return header
  }

  private func label(_ text: String, font: UIFont, color: UIColor) -> UILabel {
    let label = UILabel()
    label.text = text
    label.font = font
    label.textColor = color
    label.textAlignment = .center
    label.numberOfLines = 0
    label.adjustsFontForContentSizeCategory = true
    return label
  }

  private static var version: String {
    let appInfo = AppInfo.shared()
    // Use strong left-to-right unicode direction characters for the app version.
    return String(format: L("version"), "\u{2066}\(appInfo.bundleVersion) (\(appInfo.buildNumber))\u{2069}")
  }

  @objc private func copyVersion() {
    UIPasteboard.general.string = Self.version
    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    Toast.show(withText: String(format: L("copied_to_clipboard"), Self.version), alignment: .bottom,
               pinToSafeArea: false)
  }

  private func showLicenses() {
    let path = Bundle.main.path(forResource: "copyright", ofType: "html")!
    let html = try! String(contentsOfFile: path, encoding: String.Encoding.utf8)
    let webViewController = WebViewController(html: html, baseUrl: nil, title: VoltString("volt_about_licenses"))!
    webViewController.openInSafari = true
    navigationController?.pushViewController(webViewController, animated: true)
  }

  // MARK: - Table

  override func numberOfSections(in _: UITableView) -> Int {
    sections.count
  }

  override func tableView(_: UITableView, numberOfRowsInSection section: Int) -> Int {
    sections[section].rows.count
  }

  override func tableView(_: UITableView, titleForHeaderInSection section: Int) -> String? {
    sections[section].header
  }

  override func tableView(_: UITableView, titleForFooterInSection section: Int) -> String? {
    sections[section].footer
  }

  override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
    let row = sections[indexPath.section].rows[indexPath.row]
    let cell = tableView.dequeueReusableCell(cell: SettingsTableViewCategoryCell.self, indexPath: indexPath)
    cell.config(title: row.title, summary: row.detail, symbolName: row.symbolName)
    return cell
  }

  override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
    tableView.deselectRow(at: indexPath, animated: true)
    sections[indexPath.section].rows[indexPath.row].action(self)
  }
}
