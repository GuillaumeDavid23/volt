#pragma once

#include "routing/router.hpp"

#include "geometry/latlon.hpp"

#include <chrono>
#include <string>
#include <vector>

namespace routing
{
class IndexRouter;
class Route;

namespace volt
{
// VoltNav (planner defect D1): how a car on its route really reaches a charging station and gets back on the
// route. Both legs start and end on the route's own segments, on the carriageway being driven, so a service area
// on the other carriageway of a motorway costs the real U-turn (next interchange and back), not the straight-line
// 30 m. Access rules, one-way streets and the Volt U-turn penalties apply as for any route.

struct AccessQuery
{
  ms::LatLon m_point;
  /// Index in Route::GetRouteSegments() of the route segment the station is closest to.
  size_t m_routeSegmentIdx = 0;
};

struct AccessParams
{
  /// The legs start this far before the closest route point and end this far after it (along the route): beyond
  /// the slip roads of a service area (exit lanes often rejoin 500 m to 1 km after the station).
  double m_aroundM = 2000.0;
  /// Stations further than this (straight line) from the route point are not routed.
  double m_maxLegM = 5000.0;
  /// Per leg (to the station, then back): a leg still running then is cancelled (result Timeout).
  double m_queryTimeoutS = 2.0;
  /// For the whole batch: no leg runs past it; queries not finished by then are answered Timeout.
  std::chrono::steady_clock::time_point m_deadline = std::chrono::steady_clock::time_point::max();
};

struct AccessResult
{
  enum class Status
  {
    Ok,
    TooFar,       ///< Further than m_maxLegM from the route: not routed.
    Unreachable,  ///< No road access for a car (or no way back to the route).
    Timeout,
  };
  Status m_status = Status::Unreachable;
  double m_toM = 0, m_toS = 0;          ///< From the route (upstream, on the driven carriageway) to the station.
  double m_backM = 0, m_backS = 0;      ///< From the station back onto the route (downstream).
  double m_directM = 0, m_directS = 0;  ///< The route itself between those two points.
  /// Extra driving time of the stop: to + back - direct (ETA seconds, not the router's weight).
  double m_detourS = 0;
};

std::string DebugPrint(AccessResult::Status s);

/// Index in Route::GetRouteSegments() of the segment closest to |point|. With |routeM| >= 0, only segments within
/// |windowM| of that distance along the route count (a route passing twice near the same station).
size_t NearestRouteSegment(Route const & route, ms::LatLon const & point, double routeM = -1, double windowM = 3000);

/// One result per query, same order. |router| must be the router that built |route| (same maps) and must not be
/// computing another route at the same time (IndexRouter is not thread-safe).
std::vector<AccessResult> ComputeAccess(IndexRouter & router, Route const & route,
                                        std::vector<AccessQuery> const & queries, AccessParams const & params);
}  // namespace volt
}  // namespace routing
