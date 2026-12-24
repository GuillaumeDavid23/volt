#include "routing/volt_access.hpp"

#include "routing/index_router.hpp"
#include "routing/route.hpp"
#include "routing/router_delegate.hpp"

#include "routing/base/astar_progress.hpp"
#include "routing/checkpoints.hpp"
#include "routing/fake_ending.hpp"
#include "routing/index_graph_starter.hpp"

#include "geometry/mercator.hpp"

#include "base/logging.hpp"
#include "base/scope_guard.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <limits>

namespace routing
{
RouterResultCode IndexRouter::CalculateVoltAccessLeg(WorldGraph & graph, m2::PointD const & from,
                                                     Segment const * fromSegment, m2::PointD const & to,
                                                     Segment const * toSegment, RouterDelegate const & delegate,
                                                     double & meters, double & seconds)
{
  PointsOnEdgesSnapping snapping(*this, graph);
  snapping.SetOffMainRoads(true);  // The unpinned end is the station: never the carriageway passing by.
  FakeEnding startEnding, finishEnding;
  if (fromSegment)
    snapping.SetNextStartSegment(*fromSegment);
  if (toSegment)
    finishEnding = MakeFakeEnding(std::vector<Segment>{*toSegment}, to, graph);
  bool codirectional = false;
  switch (snapping.Snap(from, to, m2::PointD::Zero(), startEnding, finishEnding, codirectional))
  {
  case 1: return RouterResultCode::StartPointNotFound;
  case 2: return RouterResultCode::EndPointNotFound;
  }
  SetServiceEndings(startEnding, &finishEnding, graph);
  // A pinned start is driven forward only, as a car already on that carriageway.
  IndexGraphStarter starter(startEnding, finishEnding, 0 /* fakeNumerationStart */, fromSegment != nullptr, graph);
  Checkpoints const checkpoints(from, to);
  auto progress = std::make_shared<AStarProgress>();
  progress->AppendSubProgress(AStarSubProgress(mercator::ToLatLon(from), mercator::ToLatLon(to), 1.0));
  SCOPE_GUARD(dropProgress, [&progress]() { progress->PushAndDropLastSubProgress(); });
  std::vector<Segment> segments;
  auto code = CalculateSubroute(checkpoints, 0, delegate, progress, starter, segments);
  if (code != RouterResultCode::NoError)
    return code;
  // ETA and length as RedressRoute computes them, without building turns and a whole Route.
  starter.GetGraph().SetMode(WorldGraphMode::NoLeaps);
  double time = starter.CalculateETAWithoutPenalty(segments.front());
  for (size_t i = 1; i < segments.size(); ++i)
    time += starter.CalculateETA(segments[i - 1], segments[i], static_cast<time_t>(time));
  double length = 0;
  for (size_t i = 0; i < segments.size(); ++i)
    length += ms::DistanceOnEarth(starter.GetRouteJunction(segments, i).GetLatLon(),
                                  starter.GetRouteJunction(segments, i + 1).GetLatLon());
  if (delegate.IsCancelled())
    return RouterResultCode::Cancelled;
  meters = length;
  seconds = time;
  return RouterResultCode::NoError;
}

namespace volt
{
std::string DebugPrint(AccessResult::Status s)
{
  switch (s)
  {
  case AccessResult::Status::Ok: return "Ok";
  case AccessResult::Status::TooFar: return "TooFar";
  case AccessResult::Status::Unreachable: return "Unreachable";
  case AccessResult::Status::Timeout: return "Timeout";
  }
  return "Unknown";
}

namespace
{
// The real route segment at or before |idx| (walking in |step| direction) whose distance from |idx| along the
// route reaches |aroundM|, or the last real one found before the route ends.
size_t FindAround(std::vector<RouteSegment> const & rs, size_t idx, double aroundM, int step)
{
  double const ref = rs[idx].GetDistFromBeginningMeters();
  size_t best = idx;
  for (long i = static_cast<long>(idx); i >= 0 && i < static_cast<long>(rs.size()); i += step)
  {
    if (!rs[i].GetSegment().IsRealSegment())
      continue;
    best = static_cast<size_t>(i);
    if (std::abs(rs[i].GetDistFromBeginningMeters() - ref) >= aroundM)
      break;
  }
  return best;
}
}  // namespace

size_t NearestRouteSegment(Route const & route, ms::LatLon const & point, double routeM, double windowM)
{
  auto const & rs = route.GetRouteSegments();
  auto const p = mercator::FromLatLon(point);
  size_t best = 0;
  double bestM = std::numeric_limits<double>::max();
  for (size_t i = 0; i < rs.size(); ++i)
  {
    if (routeM >= 0 && std::abs(rs[i].GetDistFromBeginningMeters() - routeM) > windowM)
      continue;
    double const d = mercator::DistanceOnEarth(rs[i].GetJunction().GetPoint(), p);
    if (d < bestM)
      bestM = d, best = i;
  }
  // Nothing in the window (a stale distance): the whole route.
  return bestM == std::numeric_limits<double>::max() && routeM >= 0 ? NearestRouteSegment(route, point) : best;
}

std::vector<AccessResult> ComputeAccess(IndexRouter & router, Route const & route,
                                        std::vector<AccessQuery> const & queries, AccessParams const & params)
{
  std::vector<AccessResult> results(queries.size());
  auto const & rs = route.GetRouteSegments();
  if (rs.empty())
    return results;

  std::unique_ptr<WorldGraph> graph;  // Made on the first routed query, then shared by all legs.
  for (size_t q = 0; q < queries.size(); ++q)
  {
    auto & r = results[q];
    if (std::chrono::steady_clock::now() >= params.m_deadline)
    {
      r.m_status = AccessResult::Status::Timeout;
      continue;
    }
    size_t const idx = std::min(queries[q].m_routeSegmentIdx, rs.size() - 1);
    size_t const a = FindAround(rs, idx, params.m_aroundM, -1);
    size_t const b = FindAround(rs, idx, params.m_aroundM, +1);
    auto const station = mercator::FromLatLon(queries[q].m_point);
    auto const near = rs[idx].GetJunction().GetPoint();
    if (mercator::DistanceOnEarth(near, station) > params.m_maxLegM)
    {
      r.m_status = AccessResult::Status::TooFar;
      continue;
    }
    if (!rs[a].GetSegment().IsRealSegment() || !rs[b].GetSegment().IsRealSegment())
      continue;  // Unreachable: no real route segment to start or end on.

    auto leg = [&](m2::PointD const & from, Segment const * fromSeg, m2::PointD const & to, Segment const * toSeg,
                   double & meters, double & seconds)
    {
      // Each leg gets m_queryTimeoutS, never past the batch deadline: the way back of the last station started
      // before the deadline must not run a whole timeout after it.
      auto const now = std::chrono::steady_clock::now();
      auto const legDeadline =
          std::min(params.m_deadline, now + std::chrono::duration_cast<std::chrono::steady_clock::duration>(
                                                std::chrono::duration<double>(params.m_queryTimeoutS)));
      if (legDeadline <= now)
        return RouterResultCode::Cancelled;
      RouterDelegate delegate;
      delegate.SetDeadline(legDeadline);
      if (!graph)
        graph = router.MakeVoltAccessGraph();
      return router.CalculateVoltAccessLeg(*graph, from, fromSeg, to, toSeg, delegate, meters, seconds);
    };
    Segment const segA = rs[a].GetSegment();
    Segment const segB = rs[b].GetSegment();
    // A route segment's junction is its end point.
    auto const pointA = rs[a].GetJunction().GetPoint();
    auto const pointB = rs[b].GetJunction().GetPoint();
    auto code = leg(pointA, &segA, station, nullptr, r.m_toM, r.m_toS);
    if (code == RouterResultCode::NoError)
      code = leg(station, nullptr, pointB, &segB, r.m_backM, r.m_backS);
    if (code == RouterResultCode::Cancelled)
    {
      r.m_status = AccessResult::Status::Timeout;
      continue;
    }
    if (code != RouterResultCode::NoError)
      continue;
    r.m_directM = rs[b].GetDistFromBeginningMeters() - rs[a].GetDistFromBeginningMeters();
    r.m_directS = rs[b].GetTimeFromBeginningSec() - rs[a].GetTimeFromBeginningSec();
    r.m_detourS = r.m_toS + r.m_backS - r.m_directS;
    r.m_status = AccessResult::Status::Ok;
  }
  return results;
}
}  // namespace volt
}  // namespace routing
