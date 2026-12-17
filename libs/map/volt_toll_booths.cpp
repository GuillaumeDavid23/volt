#include "map/volt_toll_booths.hpp"

#include "indexer/classificator.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/scales.hpp"

#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"
#include "geometry/rect2d.hpp"

#include <algorithm>
#include <map>
#include <utility>

namespace volt
{
namespace
{
// Booths sit on the carriageway; the router's polyline follows the road centre line.
double constexpr kMaxOffsetM = 40.0;
// Consecutive route segments queried together, so a long route costs a few hundred small queries.
double constexpr kChunkM = 2000.0;
}  // namespace

std::vector<std::string> GetTollBoothsAlong(DataSource const & dataSource, std::vector<m2::PointD> const & polyline)
{
  if (polyline.size() < 2)
    return {};
  uint32_t const boothType = classif().GetTypeByPath({std::string_view("barrier"), std::string_view("toll_booth")});
  double const inflate = mercator::MetersToMercator(kMaxOffsetM);

  // Distance from the route start of each booth, by feature: the closest pass wins.
  std::map<FeatureID, std::pair<double, std::string>> found;
  std::vector<double> startM(polyline.size(), 0.0);
  for (size_t i = 1; i < polyline.size(); ++i)
    startM[i] = startM[i - 1] + mercator::DistanceOnEarth(polyline[i - 1], polyline[i]);

  size_t first = 0;
  while (first + 1 < polyline.size())
  {
    size_t last = first + 1;
    while (last + 1 < polyline.size() && startM[last] - startM[first] < kChunkM)
      ++last;
    m2::RectD rect;
    for (size_t i = first; i <= last; ++i)
      rect.Add(polyline[i]);
    rect.Inflate(inflate, inflate);

    dataSource.ForEachInRect([&](FeatureType & ft)
    {
      if (ft.GetGeomType() != feature::GeomType::Point)
        return;
      if (!feature::TypesHolder(ft).Has(boothType))
        return;
      m2::PointD const p = ft.GetCenter();
      for (size_t i = first; i < last; ++i)
      {
        m2::ParametrizedSegment<m2::PointD> const segment(polyline[i], polyline[i + 1]);
        m2::PointD const onRoute = segment.ClosestPointTo(p);
        if (mercator::DistanceOnEarth(p, onRoute) > kMaxOffsetM)
          continue;
        double const along = startM[i] + mercator::DistanceOnEarth(polyline[i], onRoute);
        auto const it = found.find(ft.GetID());
        if (it == found.end() || along < it->second.first)
          found[ft.GetID()] = {along, std::string(ft.GetReadableName())};
      }
    }, rect, scales::GetUpperScale());
    first = last;
  }

  std::vector<std::pair<double, std::string>> ordered;
  ordered.reserve(found.size());
  for (auto & [id, booth] : found)
    ordered.push_back(std::move(booth));
  std::sort(ordered.begin(), ordered.end(), [](auto const & a, auto const & b) { return a.first < b.first; });

  std::vector<std::string> names;
  names.reserve(ordered.size());
  for (auto & booth : ordered)
    names.push_back(std::move(booth.second));
  return names;
}
}  // namespace volt
