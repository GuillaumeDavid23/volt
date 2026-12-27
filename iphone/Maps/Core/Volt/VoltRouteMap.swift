import VoltEvCore

/// What the shared preparation of a trip asks of the map and its router. See PhoneMap.kt for the threads.
final class VoltRouteMap: NSObject, PhoneMap {
  private let queue = DispatchQueue(label: "volt.charging", qos: .userInitiated)
  private var nextBuild: DispatchWorkItem?
  private let avoids: VoltAvoids

  init(avoids: VoltAvoids) {
    self.avoids = avoids
    super.init()
  }

  private var routing: RoutingManager { .routingManager }

  func points() -> [PhonePoint] {
    let passed = routing.voltPassedStops
    return MWMRouter.points().map { point in
      let kind: PhonePointKind = switch point.type {
      case .start: .start
      case .intermediate: .stop
      case .finish: .finish
      }
      let index = Int(point.intermediateIndex)
      return PhonePoint(latitude: point.latitude, longitude: point.longitude, title: point.title, kind: kind,
                        index: Int32(index), passed: kind == .stop && passed.contains(index))
    }
  }

  func roadChoice() -> String {
    let options = RoutingOptions(routerType: .vehicle)
    return [options.avoidToll, options.avoidMotorway, options.avoidFerry, options.avoidDirty]
      .map { $0 ? "1" : "0" }.joined() + avoids.key
  }

  func removeStop(index: Int32) {
    routing.removeVoltStop(at: Int(index))
  }

  func addStop(stop: PhoneStop) {
    let (place, title, subtitle) = mark(stop)
    routing.addVoltStop(at: place, title: title, subtitle: subtitle)
  }

  private func mark(_ stop: PhoneStop) -> (CLLocationCoordinate2D, String, String) {
    let station = stop.station
    let charge = VoltString("volt_stop_subtitle", station.network ?? "", Int(station.powerKw.rounded()),
                            Int(stop.arrivalPercent), Int(stop.departurePercent))
    return (CLLocationCoordinate2D(latitude: station.latitude, longitude: station.longitude),
            PhoneCharging.companion.MARK + VoltTexts.name(station), charge.trimmingCharacters(in: .whitespaces))
  }

  func addFuelStop(stop: PhoneRefuelStop) {
    let (place, title, subtitle) = mark(stop)
    routing.addVoltStop(at: place, title: title, subtitle: subtitle)
  }

  private func mark(_ stop: PhoneRefuelStop) -> (CLLocationCoordinate2D, String, String) {
    (CLLocationCoordinate2D(latitude: stop.latitude, longitude: stop.longitude),
     PhoneRefuel.companion.MARK + VoltTexts.name(stop), VoltTexts.price(stop))
  }

  /// After the answer of the router being handled, which every listener must get first.
  func build() {
    cancelBuild()
    let build = DispatchWorkItem { [routing] in
      if CarPlayService.shared.isCarPlayRoutingActive {
        try? routing.buildRoute()
      } else {
        MWMRouter.rebuild(withBestRouter: false)
      }
    }
    nextBuild = build
    DispatchQueue.main.async(execute: build)
  }

  /// The route has been closed, or another one is asked.
  func cancelBuild() {
    nextBuild?.cancel()
    nextBuild = nil
  }

  func variants() -> KotlinDoubleArray? { routing.voltVariants.map(KotlinDoubleArray.of) }

  func builtRoute() -> KotlinDoubleArray? { routing.voltBuiltRoute.map(KotlinDoubleArray.of) }

  func variantRoads() -> [[String]] { routing.voltVariantRoads }

  func variantProfile(index: Int32) -> KotlinDoubleArray? {
    routing.voltVariantProfile(at: Int(index)).map(KotlinDoubleArray.of)
  }

  func selectVariant(index: Int32) -> Bool { routing.selectVoltVariant(at: Int(index)) }

  func access(asked: KotlinDoubleArray, budgetS: Double, waitS: Double) -> KotlinDoubleArray? {
    let points = asked.data
    let request = DispatchQueue.main.sync { routing.requestVoltAccess(points, budget: budgetS) }
    guard request != 0 else { return nil }
    return routing.takeVoltAccess(request, wait: waitS).map(KotlinDoubleArray.of)
  }

  func minuteOfWeek() -> Int32 {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "Europe/Paris") ?? .current
    let now = calendar.dateComponents([.weekday, .hour, .minute], from: Date())
    let day = ((now.weekday ?? 2) + 5) % 7 // Sunday is 1.
    let hours = day * 24 + (now.hour ?? 0)
    return Int32(hours * 60 + (now.minute ?? 0))
  }

  func background(work: @escaping () -> Void) {
    queue.async(execute: work)
  }

  func main(work: @escaping () -> Void) {
    DispatchQueue.main.async(execute: work)
  }
}

extension VoltRouteMap: PhoneStopAdder {
  func addWhileDriving(stop: PhoneStop, place: Int32) -> Bool {
    let (coordinate, title, subtitle) = mark(stop)
    return routing.addVoltStopWhileDriving(at: coordinate, title: title, subtitle: subtitle, place: Int(place))
  }

  func addFuelWhileDriving(stop: PhoneRefuelStop, place: Int32) -> Bool {
    let (coordinate, title, subtitle) = mark(stop)
    return routing.addVoltStopWhileDriving(at: coordinate, title: title, subtitle: subtitle, place: Int(place))
  }

  func adding() -> PhoneAdding {
    switch routing.voltStopStatus {
    case .building: .building
    case .added: .added
    case .failed: .failed
    default: .none
    }
  }
}

extension KotlinDoubleArray {
  static func of(_ data: Data) -> KotlinDoubleArray {
    data.withUnsafeBytes { bytes in
      let values = bytes.bindMemory(to: Double.self)
      let array = KotlinDoubleArray(size: Int32(values.count))
      for (index, value) in values.enumerated() {
        array.set(index: Int32(index), value: value)
      }
      return array
    }
  }

  var data: Data {
    let values = (0 ..< size).map { get(index: $0) }
    return values.withUnsafeBytes { Data($0) }
  }
}
