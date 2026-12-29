#include "drape_frontend/map_context.hpp"

#include "indexer/feature_data.hpp"
#include "indexer/ftypes_matcher.hpp"

#include "base/assert.hpp"

#include <algorithm>
#include <sstream>

namespace df
{
namespace
{
class PlaceChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(PlaceChecker);

private:
  PlaceChecker()
    : ftypes::BaseCheckerEx({{"amenity"},
                             {"craft"},
                             {"healthcare"},
                             {"historic"},
                             {"leisure"},
                             {"office"},
                             {"shop"},
                             {"sport"},
                             {"tourism"}})
  {}
};

// Places which help to find one's way or which a driver may need without having planned it.
class DrivingPlaceChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(DrivingPlaceChecker);

private:
  DrivingPlaceChecker()
    : ftypes::BaseCheckerEx({{"amenity", "hospital"},
                             {"amenity", "place_of_worship"},
                             {"amenity", "police"},
                             {"amenity", "townhall"},
                             {"historic", "castle"},
                             {"historic", "city_gate"},
                             {"historic", "fort"},
                             {"historic", "monument"},
                             {"leisure", "nature_reserve"},
                             {"leisure", "park"},
                             {"leisure", "stadium"},
                             {"tourism", "attraction"},
                             {"tourism", "museum"},
                             {"tourism", "theme_park"},
                             {"tourism", "zoo"}})
  {}
};

class FuelChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(FuelChecker);

private:
  FuelChecker() : ftypes::BaseCheckerEx({{"amenity", "fuel"}}) {}
};

class HospitalChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(HospitalChecker);

private:
  HospitalChecker() : ftypes::BaseCheckerEx({{"amenity", "hospital"}}) {}
};

// Paths where no car goes. They look like streets at the first glance.
class FootPathChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(FootPathChecker);

private:
  FootPathChecker()
    : ftypes::BaseCheckerEx(
          {{"highway", "bridleway"}, {"highway", "footway"}, {"highway", "path"}, {"highway", "steps"}})
  {}
};

class TrackChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(TrackChecker);

private:
  TrackChecker() : ftypes::BaseCheckerEx({{"highway", "track"}}) {}
};

// They give its shape to a town center.
class TownPathChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(TownPathChecker);

private:
  TownPathChecker() : ftypes::BaseCheckerEx({{"highway", "cycleway"}, {"highway", "pedestrian"}}) {}
};

class LocalTransitChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(LocalTransitChecker);

private:
  LocalTransitChecker() : ftypes::BaseCheckerEx({{"highway", "bus_stop"}, {"railway", "tram_stop"}}) {}
};

// Chargers of any vehicle but a bicycle: most of them say nothing of the vehicles they take.
class AppChargerChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(AppChargerChecker);

  bool operator()(uint32_t type) const { return BaseCheckerEx::operator()(type) && !m_bicycle(type); }

private:
  AppChargerChecker() : ftypes::BaseCheckerEx({{"amenity", "charging_station"}}) {}

  ftypes::BaseCheckerEx m_bicycle{{"amenity", "charging_station", "bicycle"}};
};

// The bolt of a substation looks like the one of a charger.
class PowerGridChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(PowerGridChecker);

private:
  PowerGridChecker() : ftypes::BaseCheckerEx({{"power"}}) {}
};
}  // namespace

bool MapContext::operator==(MapContext const & rhs) const
{
  return m_isNavigating == rhs.m_isNavigating && m_road == rhs.m_road &&
         m_isNearDestination == rhs.m_isNearDestination && m_energy == rhs.m_energy &&
         m_appDrawsChargers == rhs.m_appDrawsChargers &&
         (m_houseNumbers == rhs.m_houseNumbers ||
          (m_houseNumbers && rhs.m_houseNumbers && *m_houseNumbers == *rhs.m_houseNumbers));
}

bool MapContext::ShowsHouseNumber(FeatureID const & id) const
{
  return m_houseNumbers && std::binary_search(m_houseNumbers->begin(), m_houseNumbers->end(), id);
}

std::string DebugPrint(RoadContext road)
{
  switch (road)
  {
  case RoadContext::City: return "City";
  case RoadContext::Country: return "Country";
  case RoadContext::Fast: return "Fast";
  }
  UNREACHABLE();
}

std::string DebugPrint(MapContext const & context)
{
  std::ostringstream out;
  out << "MapContext [navigating: " << context.m_isNavigating << ", road: " << DebugPrint(context.m_road)
      << ", near destination: " << context.m_isNearDestination << ", energy: " << static_cast<int>(context.m_energy)
      << ", app chargers: " << context.m_appDrawsChargers
      << ", house numbers: " << (context.m_houseNumbers ? context.m_houseNumbers->size() : 0) << "]";
  return out.str();
}

bool IsLabelHidden(MapContext const & context, uint32_t type)
{
  if (context.m_appDrawsChargers && AppChargerChecker::Instance()(type))
    return true;
  if (!context.m_isNavigating)
    return false;

  // While driving, only the energy that the vehicle takes. Both stay on the map when just looking around.
  if (ftypes::IsCarChargingChecker::Instance()(type))
    return context.m_energy == VehicleEnergy::Thermal;
  if (FuelChecker::Instance()(type))
    return context.m_energy == VehicleEnergy::Electric;

  if (PowerGridChecker::Instance()(type))
    return true;

  // The driver looks for the entrance, a car park or the shop next door.
  if (context.m_isNearDestination)
    return false;

  if (LocalTransitChecker::Instance()(type))
    return true;
  if (!PlaceChecker::Instance()(type))
    return false;
  return context.m_road == RoadContext::Fast ? !HospitalChecker::Instance()(type)
                                             : !DrivingPlaceChecker::Instance()(type);
}

bool IsLineHidden(MapContext const & context, feature::TypesHolder const & types)
{
  if (!context.m_isNavigating || context.m_isNearDestination)
    return false;
  if (FootPathChecker::Instance()(types))
    return true;
  // A track is a landmark between the fields, and clutter in a town.
  if (TrackChecker::Instance()(types))
    return context.m_road != RoadContext::Country;
  return context.m_road != RoadContext::City && TownPathChecker::Instance()(types);
}
}  // namespace df
