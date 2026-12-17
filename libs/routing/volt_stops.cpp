#include "routing/volt_stops.hpp"

#include "routing/route.hpp"
#include "routing/routing_options.hpp"

#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"

#include <algorithm>
#include <limits>

namespace routing::volt
{
double ProjectAlongRouteM(Route const & route, m2::PointD const & point)
{
  auto const & segments = route.GetRouteSegments();
  if (segments.empty() || route.GetSubrouteCount() == 0)
    return 0.0;

  size_t const first = route.GetSubrouteAttrs(route.GetCurrentSubrouteIdx()).GetBeginSegmentIdx();
  double bestDistanceM = std::numeric_limits<double>::max();
  double bestAlongM = 0.0;
  for (size_t i = first; i < segments.size(); ++i)
  {
    m2::PointD const from = i == 0 ? route.GetPoly().Front() : segments[i - 1].GetJunction().GetPoint();
    double const fromAlongM = i == 0 ? 0.0 : segments[i - 1].GetDistFromBeginningMeters();
    m2::PointD const & to = segments[i].GetJunction().GetPoint();
    m2::PointD const projection = m2::ParametrizedSegment<m2::PointD>(from, to).ClosestPointTo(point);
    double const distanceM = mercator::DistanceOnEarth(point, projection);
    if (distanceM < bestDistanceM)
    {
      bestDistanceM = distanceM;
      double const lengthM = segments[i].GetDistFromBeginningMeters() - fromAlongM;
      double const partM = mercator::DistanceOnEarth(from, to);
      double const fraction = partM > 0.0 ? mercator::DistanceOnEarth(from, projection) / partM : 0.0;
      bestAlongM = fromAlongM + std::clamp(fraction, 0.0, 1.0) * lengthM;
    }
  }
  return bestAlongM;
}

std::vector<double> GetStopsAlongRouteM(Route const & route)
{
  std::vector<double> stops;
  auto const & segments = route.GetRouteSegments();
  size_t const count = route.GetSubrouteCount();
  for (size_t i = route.GetCurrentSubrouteIdx(); i + 1 < count; ++i)
  {
    size_t const end = route.GetSubrouteAttrs(i).GetEndSegmentIdx();
    stops.push_back(end == 0 ? 0.0 : segments[end - 1].GetDistFromBeginningMeters());
  }
  return stops;
}

size_t PlaceStopAlongRoute(std::vector<double> const & stopsM, double newStopM)
{
  auto const it = std::find_if(stopsM.begin(), stopsM.end(), [&](double m) { return m > newStopM; });
  return static_cast<size_t>(it - stopsM.begin());
}

RouteSummary GetRouteSummary(RouteBase const & route)
{
  RouteSummary summary;
  double previousM = 0.0;
  for (auto const & s : route.GetRouteSegments())
  {
    double const lengthM = s.GetDistFromBeginningMeters() - previousM;
    previousM = s.GetDistFromBeginningMeters();
    if (s.GetRoadTypes().Has(RoutingOptions::Road::Toll))
      summary.m_tollM += lengthM;
  }
  summary.m_distanceM = previousM;
  summary.m_timeS = route.GetTotalTimeSec();
  return summary;
}
}  // namespace routing::volt
