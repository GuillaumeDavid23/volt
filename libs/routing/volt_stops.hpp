#pragma once

#include "geometry/point2d.hpp"

#include <cstddef>
#include <vector>

// VoltNav: keep the route the driver chose when a stop is added (docs/volt/ROUTING_ENGINE_REVIEW.md §13).
namespace routing
{
class Route;
class RouteBase;

namespace volt
{
// Distance from the route beginning of the point of the not yet driven route nearest to |point| (mercator).
double ProjectAlongRouteM(Route const & route, m2::PointD const & point);

// Distance from the route beginning of each remaining intermediate stop, in route order (the finish excluded).
std::vector<double> GetStopsAlongRouteM(Route const & route);

// Position of a new stop among the remaining stops, given in their current order with their distance along the route:
// before the first stop the route reaches after |newStopM|. The order of the existing stops never changes.
size_t PlaceStopAlongRoute(std::vector<double> const & stopsM, double newStopM);

struct RouteSummary
{
  double m_distanceM = 0.0;
  double m_timeS = 0.0;
  double m_tollM = 0.0;
};

// Whole route, from its beginning. Also works on an alternative of a RoutesResult.
RouteSummary GetRouteSummary(RouteBase const & route);
}  // namespace volt
}  // namespace routing
