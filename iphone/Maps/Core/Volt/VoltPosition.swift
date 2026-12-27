import Combine
import VoltEvCore

/// Where the phone is, for the screens that show or use it.
final class VoltPosition: NSObject, ObservableObject, MWMLocationObserver {
  private enum Constants {
    static let drivingSpeed: CLLocationSpeed = 1.4
    static let fresh: TimeInterval = 10
    /// Older, the car may be elsewhere.
    static let old: TimeInterval = 10 * 60
  }

  @Published private(set) var location = LocationManager.lastLocation()
  @Published private(set) var isRefused = LocationManager.isLocationProhibited()

  override init() {
    super.init()
    LocationManager.add(observer: self)
  }

  func onLocationUpdate(_ location: CLLocation) {
    self.location = location
    isRefused = false
  }

  func onLocationError(_: MWMLocationStatus) {
    isRefused = LocationManager.isLocationProhibited()
  }

  private var age: TimeInterval { location.map { -$0.timestamp.timeIntervalSinceNow } ?? .infinity }

  /// Minutes since the last position, nil while it is recent.
  var oldMinutes: Int? { location != nil && age > Constants.old ? Int(age / 60) : nil }

  var isDriving: Bool { (location?.speed ?? 0) > Constants.drivingSpeed && age < Constants.fresh }

  /// Nil when it is not where the phone is now.
  var here: PhoneSpot? {
    guard let location, age <= Constants.old else { return nil }
    return PhoneSpot(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude)
  }
}
