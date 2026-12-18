#include "routing/volt_route_profile.hpp"

#include "routing/route.hpp"

#include "geometry/mercator.hpp"

namespace routing::volt
{
namespace
{
std::optional<double> ToAltitude(geometry::Altitude alt)
{
  if (alt == geometry::kInvalidAltitude)
    return {};
  return static_cast<double>(alt);
}
}  // namespace

std::vector<RouteProfilePoint> GetRouteEnergyProfile(Route const & route)
{
  auto const & segments = route.GetRouteSegments();
  std::vector<RouteProfilePoint> points;
  points.reserve(segments.size() + 1);
  auto const firstAlt = segments.empty() ? geometry::kInvalidAltitude : segments.front().GetJunction().GetAltitude();
  points.push_back({mercator::ToLatLon(route.GetPoly().Front()), 0.0, 0.0, ToAltitude(firstAlt)});
  for (auto const & s : segments)
  {
    points.push_back({mercator::ToLatLon(s.GetJunction().GetPoint()), s.GetDistFromBeginningMeters(),
                      s.GetTimeFromBeginningSec(), ToAltitude(s.GetJunction().GetAltitude())});
  }
  return points;
}
}  // namespace routing::volt
