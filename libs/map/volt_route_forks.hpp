#pragma once

#include "routing/route.hpp"

#include "drape_frontend/route_shape.hpp"

#include "geometry/point2d.hpp"

#include <vector>

namespace volt
{
// The exits and the forks that the route takes at a small angle: the map does not show there which road to stay on,
// see drape_frontend/route_fork.hpp. |segments| is a subroute that starts at |start|, at the mercator distance
// |baseDistance| from the beginning of the route.
std::vector<df::RouteFork> GetRouteForks(std::vector<routing::RouteSegment> const & segments, m2::PointD const & start,
                                         double baseDistance);
}  // namespace volt
