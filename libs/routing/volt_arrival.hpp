#pragma once

#include "geometry/point2d.hpp"

namespace routing
{
namespace volt
{
// VoltNav (FB-029): arrival near the final destination, also when the position no longer matches the route
// (destination passed, parking in a nearby street, opposite side of the road, parallel road). Without it the
// router only finishes when the matched position reaches the end of the route, and otherwise rebuilds a route
// back to the destination.

/// Straight-line distance to the destination under which the trip is finished, whatever the speed.
double constexpr kArrivalRadiusM = 40.0;
/// Larger distance accepted when the car is (almost) stopped, e.g. parked near the destination.
double constexpr kArrivalStoppedRadiusM = 120.0;
/// Speed under which the car counts as stopped (about 7 km/h).
double constexpr kArrivalStoppedSpeedMpS = 2.0;

/// True when the position counts as arrived at `destination`. `speedMpS` is negative when unknown.
/// Only for the final destination: intermediate stops keep the router's own checkpoint passing.
bool IsArrivedNearDestination(m2::PointD const & position, m2::PointD const & destination, double speedMpS);
}  // namespace volt
}  // namespace routing
