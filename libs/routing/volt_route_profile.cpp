#include "routing/volt_route_profile.hpp"

#include "routing/city_roads.hpp"
#include "routing/route.hpp"

#include "indexer/classificator.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_data.hpp"

#include "geometry/mercator.hpp"

#include "base/assert.hpp"

#include <map>
#include <memory>
#include <unordered_map>
#include <utility>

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

class RoadKinds
{
public:
  RoadKinds()
  {
    auto const & c = classif();
    std::pair<char const *, RoadKind> const kinds[] = {
        {"motorway", RoadKind::Motorway},   {"motorway_link", RoadKind::Motorway},
        {"trunk", RoadKind::Trunk},         {"trunk_link", RoadKind::Trunk},
        {"primary", RoadKind::Primary},     {"primary_link", RoadKind::Primary},
        {"secondary", RoadKind::Secondary}, {"secondary_link", RoadKind::Secondary},
        {"tertiary", RoadKind::Tertiary},   {"tertiary_link", RoadKind::Tertiary},
        {"unclassified", RoadKind::Minor},  {"residential", RoadKind::Minor},
        {"living_street", RoadKind::Minor}, {"road", RoadKind::Minor},
        {"service", RoadKind::Service},     {"track", RoadKind::Service},
        {"busway", RoadKind::Service},
    };
    for (auto const & [value, kind] : kinds)
      m_map.emplace(c.GetTypeByPath({"highway", value}), kind);
    m_map.emplace(c.GetTypeByPath({"route", "ferry"}), RoadKind::Other);
    m_map.emplace(c.GetTypeByPath({"route", "shuttle_train"}), RoadKind::Other);
  }

  RoadKind Get(feature::TypesHolder const & types) const
  {
    for (auto t : types)
    {
      ftype::TruncValue(t, 2);
      if (auto const it = m_map.find(t); it != m_map.end())
        return it->second;
    }
    return RoadKind::Other;
  }

private:
  std::unordered_map<uint32_t, RoadKind> m_map;
};
}  // namespace

std::string DebugPrint(RoadKind kind)
{
  switch (kind)
  {
  case RoadKind::Unknown: return "Unknown";
  case RoadKind::Motorway: return "Motorway";
  case RoadKind::Trunk: return "Trunk";
  case RoadKind::Primary: return "Primary";
  case RoadKind::Secondary: return "Secondary";
  case RoadKind::Tertiary: return "Tertiary";
  case RoadKind::Minor: return "Minor";
  case RoadKind::Service: return "Service";
  case RoadKind::Other: return "Other";
  }
  UNREACHABLE();
}

RoadKind GetRoadKind(feature::TypesHolder const & types)
{
  static RoadKinds const kinds;
  return kinds.Get(types);
}

RoadInfoFn MakeRoadInfoFn(DataSource const & dataSource)
{
  struct Mwm
  {
    std::unique_ptr<FeaturesLoaderGuard> m_guard;
    std::unique_ptr<CityRoads> m_cityRoads;
  };
  auto mwms = std::make_shared<std::map<MwmSet::MwmId, Mwm>>();
  auto cache = std::make_shared<std::map<FeatureID, RoadInfo>>();
  return [&dataSource, mwms, cache](FeatureID const & id) -> RoadInfo
  {
    if (!id.IsValid())
      return {};
    if (auto const it = cache->find(id); it != cache->end())
      return it->second;
    auto mwm = mwms->find(id.m_mwmId);
    if (mwm == mwms->end())
    {
      Mwm m;
      if (id.m_mwmId.IsAlive())
      {
        m.m_guard = std::make_unique<FeaturesLoaderGuard>(dataSource, id.m_mwmId);
        m.m_cityRoads = LoadCityRoads(m.m_guard->GetHandle());
      }
      mwm = mwms->emplace(id.m_mwmId, std::move(m)).first;
    }
    RoadInfo info;
    if (auto const & guard = mwm->second.m_guard)
    {
      if (auto const ft = guard->GetFeatureByIndex(id.m_index))
        info.m_kind = GetRoadKind(feature::TypesHolder(*ft));
      info.m_inCity = mwm->second.m_cityRoads->IsCityRoad(id.m_index);
    }
    cache->emplace(id, info);
    return info;
  };
}

std::vector<RouteProfilePoint> GetRouteEnergyProfile(Route const & route, RoadInfoFn const & roadInfo)
{
  auto const & segments = route.GetRouteSegments();
  std::vector<RouteProfilePoint> points;
  points.reserve(segments.size() + 1);
  auto const firstAlt = segments.empty() ? geometry::kInvalidAltitude : segments.front().GetJunction().GetAltitude();
  points.push_back({mercator::ToLatLon(route.GetPoly().Front()), 0.0, 0.0, ToAltitude(firstAlt), {}});
  for (auto const & s : segments)
  {
    RoadInfo road;
    if (roadInfo && s.GetSegment().IsRealSegment())
      road = roadInfo(s.GetRoadNameInfo().m_mwmId);
    points.push_back({mercator::ToLatLon(s.GetJunction().GetPoint()), s.GetDistFromBeginningMeters(),
                      s.GetTimeFromBeginningSec() - s.GetVoltEtaExtraSec(), ToAltitude(s.GetJunction().GetAltitude()),
                      road});
  }
  return points;
}
}  // namespace routing::volt
