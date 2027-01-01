#include "map/volt_motorway_areas.hpp"

#include "indexer/classificator.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_algo.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/ftypes_matcher.hpp"
#include "indexer/scales.hpp"

#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"
#include "geometry/rect2d.hpp"
#include "geometry/triangle2d.hpp"

#include <algorithm>
#include <iomanip>
#include <limits>
#include <map>
#include <sstream>
#include <utility>

namespace volt
{
namespace
{
// From the route to the centre of the area: the largest service areas are about 600 m deep.
double constexpr kAreaMaxOffsetM = 500.0;
// Consecutive route segments queried together, as for the toll booths.
double constexpr kAreaChunkM = 2000.0;
// What belongs to an area the map only has as a point.
double constexpr kPointAreaRadiusM = 200.0;

struct Found
{
  MotorwayArea m_area;
  m2::PointD m_center;
  std::vector<m2::TriangleD> m_outline;
  double m_offsetM = std::numeric_limits<double>::max();
};

bool Contains(Found const & found, m2::PointD const & p)
{
  if (found.m_outline.empty())
    return mercator::DistanceOnEarth(found.m_center, p) <= kPointAreaRadiusM;
  return m2::IsPointInsideTriangles(p, found.m_outline);
}

void ReadOutline(FeatureType & ft, Found & found)
{
  if (ft.GetGeomType() != feature::GeomType::Area)
    return;
  ft.ForEachTriangle([&found](m2::PointD const & a, m2::PointD const & b, m2::PointD const & c)
  {
    found.m_outline.emplace_back(a, b, c);
    for (auto const & p : {a, b, c})
      found.m_area.m_radiusM = std::max(found.m_area.m_radiusM, mercator::DistanceOnEarth(found.m_center, p));
  }, FeatureType::BEST_GEOMETRY);
}

uint32_t GetFacilities(feature::TypesHolder const & types)
{
  uint32_t res = 0;
  if (ftypes::IsEatChecker::Instance()(types))
    res |= Food;
  if (types.Has(classif().GetTypeByPath({std::string_view("amenity"), std::string_view("fuel")})))
    res |= Fuel;
  if (ftypes::IsToiletsChecker::Instance()(types))
    res |= Toilets;
  return res;
}

void ReadFacilities(DataSource const & dataSource, Found & found)
{
  double const radiusM = found.m_outline.empty() ? kPointAreaRadiusM : found.m_area.m_radiusM;
  dataSource.ForEachInRect([&found](FeatureType & ft)
  {
    if (ft.GetGeomType() == feature::GeomType::Line)
      return;
    uint32_t const facilities = GetFacilities(feature::TypesHolder(ft));
    if (facilities != 0 && Contains(found, feature::GetCenter(ft)))
      found.m_area.m_facilities |= facilities;
  }, mercator::RectByCenterXYAndSizeInMeters(found.m_center, radiusM), scales::GetUpperScale());
}
}  // namespace

std::vector<MotorwayArea> GetMotorwayAreasAlong(DataSource const & dataSource, std::vector<m2::PointD> const & polyline)
{
  if (polyline.size() < 2)
    return {};
  auto const & c = classif();
  uint32_t const servicesType = c.GetTypeByPath({std::string_view("highway"), std::string_view("services")});
  uint32_t const restType = c.GetTypeByPath({std::string_view("highway"), std::string_view("rest_area")});
  double const inflate = mercator::MetersToMercator(kAreaMaxOffsetM);

  std::map<FeatureID, Found> areas;
  double firstM = 0.0;
  size_t first = 0;
  while (first + 1 < polyline.size())
  {
    std::vector<double> startM{firstM};
    m2::RectD rect(polyline[first], polyline[first]);
    size_t last = first;
    while (last + 1 < polyline.size() && startM.back() - firstM < kAreaChunkM)
    {
      startM.push_back(startM.back() + mercator::DistanceOnEarth(polyline[last], polyline[last + 1]));
      rect.Add(polyline[++last]);
    }
    rect.Inflate(inflate, inflate);

    dataSource.ForEachInRect([&](FeatureType & ft)
    {
      if (ft.GetGeomType() == feature::GeomType::Line)
        return;
      feature::TypesHolder const types(ft);
      bool const services = types.Has(servicesType);
      if (!services && !types.Has(restType))
        return;
      m2::PointD const center = feature::GetCenter(ft);
      for (size_t i = first; i < last; ++i)
      {
        m2::ParametrizedSegment<m2::PointD> const segment(polyline[i], polyline[i + 1]);
        m2::PointD const onRoute = segment.ClosestPointTo(center);
        double const offsetM = mercator::DistanceOnEarth(center, onRoute);
        if (offsetM > kAreaMaxOffsetM)
          continue;
        auto const [it, isNew] = areas.try_emplace(ft.GetID());
        Found & found = it->second;
        if (isNew)
        {
          found.m_center = center;
          found.m_area.m_center = mercator::ToLatLon(center);
          found.m_area.m_services = services;
          found.m_area.m_name = ft.GetReadableName();
          ReadOutline(ft, found);
        }
        if (offsetM >= found.m_offsetM)
          continue;
        found.m_offsetM = offsetM;
        found.m_area.m_distM = startM[i - first] + mercator::DistanceOnEarth(polyline[i], onRoute);
      }
    }, rect, scales::GetUpperScale());
    firstM = startM.back();
    first = last;
  }

  std::vector<MotorwayArea> result;
  result.reserve(areas.size());
  for (auto & [id, found] : areas)
  {
    ReadFacilities(dataSource, found);
    result.push_back(std::move(found.m_area));
  }
  std::sort(result.begin(), result.end(), [](auto const & a, auto const & b) { return a.m_distM < b.m_distM; });
  return result;
}

std::string ToLine(MotorwayArea const & area)
{
  std::ostringstream out;
  out << std::fixed << std::setprecision(1) << area.m_distM << ';' << std::setprecision(6) << area.m_center.m_lat << ';'
      << area.m_center.m_lon << ';' << std::setprecision(1) << area.m_radiusM << ';' << (area.m_services ? 1 : 0) << ';'
      << area.m_facilities << ';' << area.m_name;
  return out.str();
}
}  // namespace volt
