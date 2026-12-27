import VoltEvCore

/// The words of Android for Home, Work and the nearest stops (VoltPlaceShortcuts.kt, VoltNearest.kt).
extension VoltTexts {
  static func title(_ kind: EvShortcutKind) -> String {
    VoltString(kind == .home ? "volt_place_home" : "volt_place_work")
  }

  static func title(_ kind: PhoneNearestKind) -> String {
    VoltString(kind == .charger ? "volt_nearest_charger_chip" : "volt_nearest_fuel_chip")
  }

  static func count(_ stops: Int, _ kind: PhoneNearestKind) -> String {
    VoltPlural(kind == .charger ? "volt_nearest_chargers_n" : "volt_nearest_fuel_n", stops)
  }

  /// « 3,2 km à vol d’oiseau »: never a road distance, which nothing here has calculated.
  static func straight(_ km: Double) -> String {
    let label: String
    if km < 0.1 {
      label = "< \(number(0.1)) km"
    } else if km < 10 {
      label = "\(number(km)) km"
    } else {
      label = "\(Int(km.rounded())) km"
    }
    return VoltString("volt_home_place_straight", label)
  }

  /// The distance from where the driver is, or the name of the place without a position.
  static func detail(_ place: PhonePlace, from here: CLLocation?) -> String {
    guard let here else { return place.name }
    return straight(here.distance(from: CLLocation(latitude: place.latitude, longitude: place.longitude)) / 1000)
  }

  static func name(_ stop: PhoneNear) -> String {
    stop.name ?? VoltString(stop.pump == nil ? "volt_category_charging" : "volt_fuel_station")
  }

  /// The distance, then the power and the level on arrival of a charger, or the price and the hours of a station.
  static func detail(_ stop: PhoneNear) -> String {
    let distance = straight(stop.distanceKm)
    let place = stop.isBehind ? VoltString("volt_nearest_behind", distance) : distance
    return join([place] + (stop.charge.map(facts) ?? stop.pump.map(facts) ?? []))
  }

  private static func facts(_ charge: PhoneNearCharge) -> [String?] {
    [
      charge.stationKw.map { VoltString(charge.isMixedSite ? "volt_nearest_kw_site" : "volt_nearest_kw", $0.intValue) },
      charge.carKw.map { VoltString("volt_nearest_kw_car", $0.intValue) },
      charge.connectorToCheck ? VoltString("volt_nearest_plug_unchecked") : nil,
      charge.arrivalPercent.map { VoltString("volt_nearest_arrival", $0.intValue) },
    ]
  }

  private static func facts(_ pump: PhoneNearPump) -> [String?] {
    [
      pump.eurPerLiter.map { price($0.doubleValue, pump.fuel, days: Int(pump.priceDays)) } ??
        VoltString("volt_nearest_no_price"),
      hours(pump.hours, cardPump24h: pump.cardPump24h),
      pump.cardPump24h ? VoltString("volt_fuel_card_pump") : nil,
    ]
  }

  /// What the driver must know before going there.
  static func warning(_ stop: PhoneNear) -> String? {
    if stop.pump?.isShut == true { return VoltString("volt_fuel_closed_now") }
    switch stop.charge?.reach {
    case .underReserve?: return VoltString("volt_nearest_under_reserve")
    case .cannotReach?: return VoltString("volt_nearest_out_of_reach")
    default: return nil
    }
  }

  /// « Position d’il y a 1 min », and what no source proves.
  static func note(_ kind: PhoneNearestKind, staleMinutes: Int?) -> String? {
    lines([
      staleMinutes.map { VoltPlural("volt_nearest_stale", $0) },
      kind == .charger ? VoltString("volt_nearest_access_unconfirmed") : nil,
    ])
  }
}
