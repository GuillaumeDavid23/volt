class BottomTabBarViewController: UIViewController {
  var presenter: BottomTabBarPresenterProtocol!

  private let barView = BottomTabBarView()

  private var avaliableArea = CGRect.zero
  @objc var isHidden: Bool = false {
    didSet {
      updateFrame(animated: true)
    }
  }

  @objc var isApplicationBadgeHidden: Bool = true {
    didSet {
      updateBadge()
    }
  }

  @objc static var controller: BottomTabBarViewController? { MWMMapViewControlsManager.manager()?.tabBarController }

  override func loadView() {
    view = barView
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.alpha = 0 // Hide the view until it receives a first available area update.
    barView.searchButton.addTarget(self, action: #selector(onSearchButtonPressed), for: .touchUpInside)
    barView.menuButton.addTarget(self, action: #selector(onMenuButtonPressed), for: .touchUpInside)
    updateBadge()
  }

  static func updateAvailableArea(_ frame: CGRect) {
    BottomTabBarViewController.controller?.updateAvailableArea(frame)
  }

  @objc private func onSearchButtonPressed() {
    presenter.onSearchButtonPressed()
  }

  @objc private func onMenuButtonPressed() {
    presenter.onMenuButtonPressed()
  }

  private func updateAvailableArea(_ frame: CGRect) {
    avaliableArea = frame
    updateFrame(animated: false)
    view.layoutIfNeeded()
  }

  private func updateFrame(animated: Bool) {
    if avaliableArea == .zero {
      return
    }
    // The area only counts the search: the row of the vehicle is above it.
    barView.vehicleRowHeight = traitCollection.verticalSizeClass == .compact ? 0 : HomeVehicleView.height
    let newFrame = CGRect(x: avaliableArea.minX,
                          y: isHidden ? avaliableArea.maxY : avaliableArea.minY - barView.vehicleRowHeight,
                          width: avaliableArea.width,
                          height: avaliableArea.height + barView.vehicleRowHeight)
    let alpha: CGFloat = isHidden ? 0 : 1
    if animated {
      UIView.animate(withDuration: AppConstants.defaultAnimationDuration,
                     delay: 0,
                     options: [.beginFromCurrentState],
                     animations: {
                       self.view.frame = newFrame
                       self.view.alpha = alpha
                     }, completion: nil)
    } else {
      view.frame = newFrame
      view.alpha = alpha
    }
  }

  private func updateBadge() {
    barView.downloadBadge.isHidden = isApplicationBadgeHidden
  }
}
