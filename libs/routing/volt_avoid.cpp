#include "routing/volt_avoid.hpp"

#include "geometry/distance_on_sphere.hpp"

#include "base/assert.hpp"

#include <algorithm>
#include <cmath>
#include <sstream>
#include <utility>

namespace routing::volt
{
namespace
{
double constexpr kMetersPerDegreeLat = 111320.0;

m2::PointD ToXY(ms::LatLon const & p)
{
  return {p.m_lon, p.m_lat};
}

double FactorOf(AvoidMode mode)
{
  return mode == AvoidMode::Strict ? kStrictAvoidFactor : kPreferAvoidFactor;
}
}  // namespace

std::string_view ToString(AvoidMode mode)
{
  switch (mode)
  {
  case AvoidMode::Strict: return "strict";
  case AvoidMode::Prefer: return "prefer";
  }
  UNREACHABLE();
}

std::string DebugPrint(AvoidMode mode)
{
  return std::string(ToString(mode));
}

AvoidArea AvoidArea::Circle(ms::LatLon const & center, double radiusM, AvoidMode mode)
{
  AvoidArea area;
  area.m_mode = mode;
  area.m_center = center;
  area.m_radiusM = radiusM;
  double const dLat = radiusM / kMetersPerDegreeLat;
  double const cosLat = std::max(std::cos(center.m_lat * M_PI / 180.0), 0.01);
  double const dLon = dLat / cosLat;
  area.m_rect = m2::RectD(center.m_lon - dLon, center.m_lat - dLat, center.m_lon + dLon, center.m_lat + dLat);
  return area;
}

AvoidArea AvoidArea::Polygon(std::vector<ms::LatLon> polygon, AvoidMode mode)
{
  AvoidArea area;
  area.m_mode = mode;
  for (auto const & p : polygon)
    area.m_rect.Add(ToXY(p));
  area.m_polygon = std::move(polygon);
  return area;
}

bool AvoidArea::IsValid() const
{
  if (m_polygon.empty())
    return m_radiusM > 0.0;
  return m_polygon.size() >= 3 && !m_rect.IsEmptyInterior();
}

bool AvoidArea::Contains(ms::LatLon const & p) const
{
  if (!m_rect.IsPointInside(ToXY(p)))
    return false;
  if (m_polygon.empty())
    return ms::DistanceOnEarth(m_center, p) <= m_radiusM;

  // Ray casting in lat/lon: exact enough for areas of a few hundred kilometres.
  bool inside = false;
  for (size_t i = 0, j = m_polygon.size() - 1; i < m_polygon.size(); j = i++)
  {
    auto const & a = m_polygon[i];
    auto const & b = m_polygon[j];
    if ((a.m_lat > p.m_lat) != (b.m_lat > p.m_lat) &&
        p.m_lon < (b.m_lon - a.m_lon) * (p.m_lat - a.m_lat) / (b.m_lat - a.m_lat) + a.m_lon)
    {
      inside = !inside;
    }
  }
  return inside;
}

AvoidArea AvoidArea::WithMode(AvoidMode mode) const
{
  AvoidArea area = *this;
  area.m_mode = mode;
  return area;
}

bool AvoidArea::operator==(AvoidArea const & rhs) const
{
  return m_mode == rhs.m_mode && m_center == rhs.m_center && m_radiusM == rhs.m_radiusM &&
         m_polygon == rhs.m_polygon;
}

std::string DebugPrint(AvoidArea const & area)
{
  std::ostringstream out;
  out << "AvoidArea{" << ToString(area.GetMode()) << ", " << DebugPrint(area.GetLimitRect()) << "}";
  return out.str();
}

AvoidAreas::AvoidAreas(std::vector<AvoidArea> areas) : m_areas(std::move(areas))
{
  for (auto const & area : m_areas)
  {
    CHECK(area.IsValid(), (area));
    m_rect.Add(area.GetLimitRect());
  }
}

double AvoidAreas::CalcFactor(ms::LatLon const & a, ms::LatLon const & b) const
{
  if (m_areas.empty())
    return 1.0;

  ms::LatLon const middle((a.m_lat + b.m_lat) / 2.0, (a.m_lon + b.m_lon) / 2.0);
  ms::LatLon const points[] = {a, middle, b};
  // Cheap rejection: most segments of a route are far from every area.
  if (std::none_of(std::begin(points), std::end(points), [&](auto const & p) { return m_rect.IsPointInside(ToXY(p)); }))
    return 1.0;

  double factor = 1.0;
  for (auto const & area : m_areas)
  {
    double const areaFactor = FactorOf(area.GetMode());
    if (areaFactor <= factor)
      continue;
    if (std::any_of(std::begin(points), std::end(points), [&](auto const & p) { return area.Contains(p); }))
      factor = areaFactor;
  }
  return factor;
}

std::optional<size_t> AvoidAreas::FindArea(ms::LatLon const & p) const
{
  if (!m_rect.IsPointInside(ToXY(p)))
    return {};
  for (size_t i = 0; i < m_areas.size(); ++i)
    if (m_areas[i].Contains(p))
      return i;
  return {};
}

AvoidAreas AvoidAreas::RelaxedFor(std::vector<ms::LatLon> const & checkpoints) const
{
  std::vector<AvoidArea> relaxed = m_areas;
  for (auto & area : relaxed)
  {
    if (area.GetMode() == AvoidMode::Strict &&
        std::any_of(checkpoints.begin(), checkpoints.end(), [&](auto const & p) { return area.Contains(p); }))
    {
      area = area.WithMode(AvoidMode::Prefer);
    }
  }
  return AvoidAreas(std::move(relaxed));
}
}  // namespace routing::volt
