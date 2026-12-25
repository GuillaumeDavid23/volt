#pragma once

#include "geometry/point2d.hpp"

#include <cstddef>
#include <string>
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
  double m_motorwayM = 0.0;
};

// Whole route, from its beginning. Also works on an alternative of a RoutesResult.
RouteSummary GetRouteSummary(RouteBase const & route);

// A named road of a route, with the length driven on it.
struct RoadLength
{
  std::string m_name;  // Number ("A 29") when the road has one, else its name.
  double m_lengthM = 0.0;
};

// The named roads of the whole route in driving order, each once with its total length. Links are left out: their
// name is the one of the road they lead to or none.
std::vector<RoadLength> GetRoadLengths(RouteBase const & route);

// For each route, the (at most two) roads that tell the driver which way it goes, in driving order: long enough to be
// noticed, and first those the other routes do not take. Empty when the route has no named road.
std::vector<std::vector<std::string>> GetTellingRoads(std::vector<std::vector<RoadLength>> const & routes);
}  // namespace volt
}  // namespace routing
