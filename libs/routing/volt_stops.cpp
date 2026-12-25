#include "routing/volt_stops.hpp"

#include "routing/route.hpp"
#include "routing/routing_options.hpp"

#include "indexer/road_shields_parser.hpp"

#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"

#include <algorithm>
#include <limits>
#include <tuple>
#include <unordered_map>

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
    if (s.GetRoadTypes().Has(RoutingOptions::Road::Motorway))
      summary.m_motorwayM += lengthM;
  }
  summary.m_distanceM = previousM;
  summary.m_timeS = route.GetTotalTimeSec();
  return summary;
}

std::vector<RoadLength> GetRoadLengths(RouteBase const & route)
{
  std::vector<RoadLength> roads;
  std::unordered_map<std::string, size_t> indices;
  double previousM = 0.0;
  FeatureID feature;
  std::string name;
  for (auto const & s : route.GetRouteSegments())
  {
    double const lengthM = s.GetDistFromBeginningMeters() - previousM;
    previousM = s.GetDistFromBeginningMeters();
    auto const & info = s.GetRoadNameInfo();
    if (info.m_isLink)
      continue;
    // Only the first segment of a feature has the number (ClearUselessStringsForTailSegments).
    if (!info.m_mwmId.IsValid() || info.m_mwmId != feature)
    {
      feature = info.m_mwmId;
      auto const shields = ftypes::GetRoadShields(info.m_ref);
      name = shields.empty() ? info.m_name : shields.front().m_name;
    }
    if (name.empty())
      continue;
    auto const [it, added] = indices.emplace(name, roads.size());
    if (added)
      roads.push_back({name, 0.0});
    roads[it->second].m_lengthM += lengthM;
  }
  return roads;
}

std::vector<std::vector<std::string>> GetTellingRoads(std::vector<std::vector<RoadLength>> const & routes)
{
  size_t constexpr kMaxRoads = 2;
  // Shorter than this part of the named roads, a road does not say which way the route goes.
  double constexpr kMinShare = 0.08;

  std::vector<std::vector<std::string>> result;
  result.reserve(routes.size());
  for (size_t i = 0; i < routes.size(); ++i)
  {
    auto const & roads = routes[i];
    double totalM = 0.0;
    for (auto const & r : roads)
      totalM += r.m_lengthM;

    // Length driven on the road more than on any other route.
    auto const ownM = [&](RoadLength const & road)
    {
      double otherM = 0.0;
      for (size_t j = 0; j < routes.size(); ++j)
      {
        if (j == i)
          continue;
        for (auto const & r : routes[j])
          if (r.m_name == road.m_name)
            otherM = std::max(otherM, r.m_lengthM);
      }
      return std::max(road.m_lengthM - otherM, 0.0);
    };

    struct Candidate
    {
      size_t m_index;
      double m_ownM;
      double m_lengthM;
    };
    std::vector<Candidate> best;
    for (size_t r = 0; r < roads.size(); ++r)
      if (roads[r].m_lengthM >= kMinShare * totalM)
        best.push_back({r, ownM(roads[r]), roads[r].m_lengthM});
    std::stable_sort(best.begin(), best.end(), [](Candidate const & a, Candidate const & b)
    { return std::tie(a.m_ownM, a.m_lengthM) > std::tie(b.m_ownM, b.m_lengthM); });
    if (best.size() > kMaxRoads)
      best.resize(kMaxRoads);
    std::sort(best.begin(), best.end(), [](Candidate const & a, Candidate const & b) { return a.m_index < b.m_index; });

    auto & names = result.emplace_back();
    for (auto const & c : best)
      names.push_back(roads[c.m_index].m_name);
  }
  return result;
}
}  // namespace routing::volt
