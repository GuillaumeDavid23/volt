#pragma once

#include "routing/route.hpp"

#include "geometry/latlon.hpp"

#include <ctime>
#include <optional>
#include <string>
#include <vector>

namespace routing
{
// Volt: speed cameras on a route, for the danger-zone assistant shared by every platform.
// Positions stay inside the app: the assistant only shows zones, never a camera position.
struct RouteSpeedCamera
{
  double m_distFromBeginM = 0.0;
  ms::LatLon m_latLon;
  bool m_motorway = false;
  // Legal limit of the road at the camera, if known.
  std::optional<double> m_roadLimitKmH;
};

std::vector<RouteSpeedCamera> GetRouteSpeedCameras(Route const & route, time_t now);

std::string DebugPrint(RouteSpeedCamera const & camera);
}  // namespace routing
