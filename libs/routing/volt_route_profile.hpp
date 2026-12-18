#pragma once

#include "geometry/latlon.hpp"

#include <optional>
#include <vector>

namespace routing
{
class Route;

namespace volt
{
// One point of the route, as the EV energy model consumes it (android/libs/ev, later iOS).
struct RouteProfilePoint
{
  ms::LatLon m_latLon;
  double m_distM = 0.0;
  double m_timeS = 0.0;
  // Unknown when the route has no altitudes.
  std::optional<double> m_altM;
};

// The route start, then the end of every route segment, with the distance and time from the beginning.
std::vector<RouteProfilePoint> GetRouteEnergyProfile(Route const & route);
}  // namespace volt
}  // namespace routing
