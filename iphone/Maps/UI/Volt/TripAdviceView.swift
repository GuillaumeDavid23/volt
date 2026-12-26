/// A block of the route being prepared, under its energy: what to know, where the work is, and what to choose. Hidden
/// when there is nothing to say.
class TripAdviceView: UIStackView {
  struct Choice {
    let title: String
    var isMain = false
    let action: () -> Void
  }

  enum Tone {
    case working, plain, warning
  }

  private let summaryLabel = UILabel()
  private let statusLabel = UILabel()
  private let spinner = UIActivityIndicatorView(style: .medium)
  private lazy var statusRow = UIStackView(arrangedSubviews: [spinner, statusLabel])
  private let buttons = UIStackView()

  init(identifier: String) {
    super.init(frame: .zero)
    accessibilityIdentifier = identifier
    axis = .vertical
    spacing = 8
    isLayoutMarginsRelativeArrangement = true
    directionalLayoutMargins = .init(top: 10, leading: 12, bottom: 10, trailing: 12)
    backgroundColor = .pressBackground
    layer.cornerRadius = 12
    layer.cornerCurve = .continuous
    summaryLabel.font = UIFont.semibold16.dynamic
    summaryLabel.textColor = .blackPrimaryText
    statusLabel.font = UIFont.preferredFont(forTextStyle: .subheadline)
    for label in [summaryLabel, statusLabel] {
      label.numberOfLines = 0
      label.adjustsFontForContentSizeCategory = true
    }
    spinner.setContentHuggingPriority(.required, for: .horizontal)
    statusRow.spacing = 10
    statusRow.alignment = .center
    buttons.axis = .vertical
    buttons.spacing = 6
    for view in [summaryLabel, statusRow, buttons] { addArrangedSubview(view) }
    isHidden = true
  }

  @available(*, unavailable)
  required init(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  func show(_ summary: String?, status: String?, tone: Tone, choices: [Choice]) {
    summaryLabel.text = summary
    summaryLabel.isHidden = summary == nil
    statusLabel.text = status
    statusRow.isHidden = status == nil
    statusLabel.textColor = tone == .warning ? .voltWarning : .blackSecondaryText
    if tone == .working { spinner.startAnimating() } else { spinner.stopAnimating() }
    buttons.arrangedSubviews.forEach { $0.removeFromSuperview() }
    for choice in choices { buttons.addArrangedSubview(button(choice)) }
    buttons.isHidden = choices.isEmpty
    isHidden = summary == nil && status == nil && choices.isEmpty
  }

  private func button(_ choice: Choice) -> UIButton {
    var look: UIButton.Configuration = choice.isMain ? .filled() : .gray()
    look.title = choice.title
    look.titleAlignment = .center
    if choice.isMain {
      look.baseBackgroundColor = .voltCta
      look.baseForegroundColor = .voltOnCta
    } else {
      look.baseForegroundColor = .linkBlue
    }
    return UIButton(configuration: look, primaryAction: UIAction { _ in choice.action() })
  }
}
