import SwiftUI
import VoltEvCore

/// Opens the VoltNav screens written with SwiftUI from the map, the settings and each other.
enum VoltScreens {
  static func garage() -> UIViewController {
    host(GarageView(garage: .shared), title: VoltString("volt_garage_title"))
  }

  static func openGarage() {
    push(garage())
  }

  static func openPicker() {
    push(host(VehiclePickerView(garage: .shared), title: VoltString("volt_garage_add_title")))
  }

  static func openManualForm() {
    push(host(VehicleFormView(garage: .shared, vehicle: nil), title: VoltString("volt_garage_other")))
  }

  static func openForm(_ vehicle: PhoneVehicle) {
    push(host(VehicleFormView(garage: .shared, vehicle: vehicle), title: vehicle.name))
  }

  /// Asks for the energy left in the active car: its battery, or the tank of a car without one.
  static func openLevel() {
    guard let vehicle = VoltVehicles.shared.activeVehicle else { return openPicker() }
    if vehicle.powertrain.hasBattery {
      let title = "\(VoltString("volt_vehicle_battery")) · \(vehicle.name)"
      presentSheet(host(BatteryLevelView(garage: .shared), title: title))
    } else {
      openFuel(vehicle)
    }
  }

  /// The charges of the route being prepared.
  static func openTripPlan() {
    let plan = TripPlanView(charging: VoltVehicles.shared.charging, garage: .shared)
    presentSheet(host(plan, title: VoltString("volt_trip_timeline_title")))
  }

  /// The fuel stops of the route being prepared.
  static func openTripFuel() {
    let plan = TripFuelView(refuel: VoltVehicles.shared.refuel, close: closeSheet)
    presentSheet(host(plan, title: VoltString("volt_fuel_tank_left")))
  }

  static func openFuel(_ vehicle: PhoneVehicle) {
    let title = "\(VoltString("volt_fuel_tank_left")) · \(vehicle.name)"
    presentSheet(host(FuelLevelView(garage: .shared, vehicle: vehicle), title: title))
  }

  /// The active vehicle among the others, from the home bar. With a single one, its garage.
  static func chooseVehicle(from view: UIView) {
    let vehicles = VoltVehicles.shared.vehicles
    guard vehicles.count > 1 else { return vehicles.isEmpty ? openPicker() : openGarage() }
    let sheet = UIAlertController(title: VoltString("volt_home_vehicle_choose_title"), message: nil,
                                  preferredStyle: .actionSheet)
    for vehicle in vehicles {
      let title = vehicle.active ? "✓ \(vehicle.name)" : vehicle.name
      sheet.addAction(UIAlertAction(title: title, style: .default) { _ in select(vehicle) })
    }
    sheet.addAction(UIAlertAction(title: VoltString("volt_route_vehicle_manage"), style: .default) { _ in openGarage() })
    sheet.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    sheet.popoverPresentationController?.sourceView = view
    sheet.popoverPresentationController?.sourceRect = view.bounds
    navigation?.present(sheet, animated: true)
  }

  /// During the guidance the level, the range and the trip change with the car: the driver confirms.
  static func select(_ vehicle: PhoneVehicle) {
    guard !vehicle.active else { return }
    guard RoutingManager.routingManager.isOnRoute else { return VoltVehicles.shared.select(vehicle) }
    let alert = UIAlertController(title: VoltString("volt_garage_switch_title"),
                                  message: VoltString("volt_garage_switch_text"), preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: VoltString("volt_garage_switch_confirm"), style: .default) { _ in
      VoltVehicles.shared.select(vehicle)
    })
    alert.addAction(UIAlertAction(title: L("cancel"), style: .cancel))
    navigation?.present(alert, animated: true)
  }

  /// Back to the garage once a car is added, changed or deleted, or to the map when it was asked from there.
  static func leaveForm() {
    guard let navigation else { return }
    let isGarage = { (controller: UIViewController) in (controller as? VoltHostController)?.content is UIHostingController<GarageView> }
    if let garage = navigation.viewControllers.last(where: isGarage) {
      navigation.popToViewController(garage, animated: true)
    } else {
      navigation.popToRootViewController(animated: true)
    }
  }

  static func closeSheet() {
    navigation?.dismiss(animated: true)
  }

  private static var navigation: UINavigationController? { MapsAppDelegate.theApp().mainNavigationController }

  private static func host(_ view: some View, title: String) -> UIViewController {
    VoltHostController(UIHostingController(rootView: view), title: title)
  }

  private static func push(_ controller: UIViewController) {
    navigation?.pushViewController(controller, animated: true)
  }

  private static func presentSheet(_ controller: UIViewController) {
    let sheet = UINavigationController(rootViewController: controller)
    controller.navigationItem.rightBarButtonItem = UIBarButtonItem(systemItem: .close, primaryAction: UIAction { _ in
      closeSheet()
    })
    sheet.sheetPresentationController?.detents = [.medium(), .large()]
    navigation?.present(sheet, animated: true)
  }
}

/// A SwiftUI screen among the others: the navigation of the app only accepts its own controllers.
final class VoltHostController: MWMViewController {
  let content: UIViewController

  init(_ content: UIViewController, title: String) {
    self.content = content
    super.init(nibName: nil, bundle: nil)
    self.title = title
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    addChild(content)
    content.view.frame = view.bounds
    content.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    content.view.tintColor = .linkBlue
    view.addSubview(content.view)
    content.didMove(toParent: self)
  }
}

extension Color {
  static let voltBrand = Color(UIColor.linkBlue)
  static let voltText = Color(UIColor.blackPrimaryText)
  static let voltSecondary = Color(UIColor.blackSecondaryText)
  static let voltSurface = Color(UIColor.whitePrimary)
  static let voltBackground = Color(UIColor.pressBackground)
  static let voltWarning = Color(UIColor.voltWarning)
}

/// The main button of a screen, in the colors of Android.
struct VoltMainButton: View {
  let title: String
  let action: () -> Void

  var body: some View {
    Button(action: action) {
      Text(title).fontWeight(.semibold).frame(maxWidth: .infinity, minHeight: 34)
    }
    .buttonStyle(.borderedProminent)
    .tint(Color(UIColor.voltCta))
    .foregroundColor(Color(UIColor.voltOnCta))
  }
}
