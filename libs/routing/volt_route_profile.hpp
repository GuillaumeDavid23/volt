#pragma once

#include "indexer/feature_decl.hpp"

#include "geometry/latlon.hpp"

#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <vector>

class DataSource;

namespace feature
{
class TypesHolder;
}

namespace routing
{
class Route;

namespace volt
{
// Road class for the energy models (android/libs/ev, later iOS). The values are part of the JNI contract
// (Framework.nativeGetRouteVariantRoadProfile): append new kinds, never renumber.
enum class RoadKind : uint8_t
{
  Unknown = 0,  // Fake segments (start, finish) or no map data.
  Motorway,     // motorway, motorway_link
  Trunk,        // trunk, trunk_link
  Primary,      // primary, primary_link
  Secondary,    // secondary, secondary_link
  Tertiary,     // tertiary, tertiary_link
  Minor,        // unclassified, residential, living_street, road
  Service,      // service (driveways and parking aisles included), track, busway
  Other,        // Anything else a car may use (ferry, ...).
};

std::string DebugPrint(RoadKind kind);

struct RoadInfo
{
  RoadKind m_kind = RoadKind::Unknown;
  // From the mwm city_roads section: false when the map has none.
  bool m_inCity = false;
};

using RoadInfoFn = std::function<RoadInfo(FeatureID const &)>;

// One point of the route, as the energy models consume it.
struct RouteProfilePoint
{
  ms::LatLon m_latLon;
  double m_distM = 0.0;
  double m_timeS = 0.0;
  // Unknown when the route has no altitudes.
  std::optional<double> m_altM;
  // Of the stretch that ends at this point (Unknown for the start, and without |roadInfo|).
  RoadInfo m_road;
};

// The route start, then the end of every route segment, with the distance and time from the beginning.
std::vector<RouteProfilePoint> GetRouteEnergyProfile(Route const & route, RoadInfoFn const & roadInfo = {});

RoadKind GetRoadKind(feature::TypesHolder const & types);

// Reads the road kind and the city flag from the maps, cached by feature. Keeps mwm handles open while it
// lives: make one per profile request. Not thread-safe.
RoadInfoFn MakeRoadInfoFn(DataSource const & dataSource);
}  // namespace volt
}  // namespace routing
