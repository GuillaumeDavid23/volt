#include "drape_frontend/map_context.hpp"

#include "indexer/feature_data.hpp"
#include "indexer/ftypes_matcher.hpp"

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

class SlowPathChecker : public ftypes::BaseCheckerEx
{
public:
  DECLARE_CHECKER_INSTANCE(SlowPathChecker);

private:
  SlowPathChecker()
    : ftypes::BaseCheckerEx({{"highway", "bridleway"},
                             {"highway", "cycleway"},
                             {"highway", "footway"},
                             {"highway", "path"},
                             {"highway", "pedestrian"},
                             {"highway", "steps"},
                             {"highway", "track"}})
  {}
};
}  // namespace

bool MapContext::operator==(MapContext const & rhs) const
{
  return m_isNavigating == rhs.m_isNavigating && m_isFastRoad == rhs.m_isFastRoad &&
         m_isNearDestination == rhs.m_isNearDestination && m_energy == rhs.m_energy &&
         (m_houseNumbers == rhs.m_houseNumbers ||
          (m_houseNumbers && rhs.m_houseNumbers && *m_houseNumbers == *rhs.m_houseNumbers));
}

bool MapContext::ShowsHouseNumber(FeatureID const & id) const
{
  return m_houseNumbers && std::binary_search(m_houseNumbers->begin(), m_houseNumbers->end(), id);
}

std::string DebugPrint(MapContext const & context)
{
  std::ostringstream out;
  out << "MapContext [navigating: " << context.m_isNavigating << ", fast road: " << context.m_isFastRoad
      << ", near destination: " << context.m_isNearDestination << ", energy: " << static_cast<int>(context.m_energy)
      << ", house numbers: " << (context.m_houseNumbers ? context.m_houseNumbers->size() : 0) << "]";
  return out.str();
}

bool IsLabelHidden(MapContext const & context, uint32_t type)
{
  if (!context.m_isNavigating)
    return false;

  // While driving, only the energy that the vehicle takes. Both stay on the map when just looking around.
  if (ftypes::IsCarChargingChecker::Instance()(type))
    return context.m_energy == VehicleEnergy::Thermal;
  if (FuelChecker::Instance()(type))
    return context.m_energy == VehicleEnergy::Electric;

  // The driver looks for the entrance, a car park or the shop next door.
  if (context.m_isNearDestination)
    return false;

  if (!PlaceChecker::Instance()(type))
    return false;
  return context.m_isFastRoad ? !HospitalChecker::Instance()(type) : !DrivingPlaceChecker::Instance()(type);
}

bool IsLineHidden(MapContext const & context, feature::TypesHolder const & types)
{
  return context.m_isNavigating && context.m_isFastRoad && !context.m_isNearDestination &&
         SlowPathChecker::Instance()(types);
}
}  // namespace df
