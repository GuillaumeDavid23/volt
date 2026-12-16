#include "routing/route_speed_cameras.hpp"

#include "routing/routing_options.hpp"

#include "geometry/mercator.hpp"

#include <sstream>

namespace routing
{
std::vector<RouteSpeedCamera> GetRouteSpeedCameras(Route const & route, time_t now)
{
  std::vector<RouteSpeedCamera> cameras;
  if (!route.IsValid())
    return cameras;

  // A camera's m_coef places it on the segment ending at the segment's junction.
  m2::PointD prevPoint = route.GetPoly().Front();
  double prevDistM = 0.0;
  for (auto const & s : route.GetRouteSegments())
  {
    m2::PointD const point = s.GetJunction().GetPoint();
    double const distM = s.GetDistFromBeginningMeters();
    for (auto const & cam : s.GetSpeedCams())
    {
      RouteSpeedCamera & c = cameras.emplace_back();
      c.m_distFromBeginM = prevDistM + (distM - prevDistM) * cam.m_coef;
      c.m_latLon = mercator::ToLatLon(prevPoint + (point - prevPoint) * cam.m_coef);
      c.m_motorway = s.GetRoadTypes().Has(RoutingOptions::Road::Motorway);
      auto const limit = s.GetSpeedLimit(now);
      if (limit.IsNumeric())
        c.m_roadLimitKmH = static_cast<double>(limit.GetSpeedKmPH());
    }
    prevPoint = point;
    prevDistM = distM;
  }
  return cameras;
}

std::string DebugPrint(RouteSpeedCamera const & camera)
{
  std::ostringstream out;
  out << "RouteSpeedCamera { dist: " << camera.m_distFromBeginM << ", " << DebugPrint(camera.m_latLon)
      << ", motorway: " << camera.m_motorway << ", limit: "
      << (camera.m_roadLimitKmH ? *camera.m_roadLimitKmH : -1.0) << " }";
  return out.str();
}
}  // namespace routing
