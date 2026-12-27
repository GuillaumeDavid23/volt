#include "routing/volt_avoid.hpp"

#include "routing/road_access.hpp"

#include "platform/platform.hpp"

#include "geometry/distance_on_sphere.hpp"

#include "base/assert.hpp"
#include "base/logging.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <fstream>
#include <iterator>
#include <sstream>
#include <utility>

#include "glaze/json/read.hpp"

namespace routing::volt
{
// Named namespace: glaze reflection needs types with external linkage (clang rejects anonymous ones).
namespace avoid_json
{
struct CircleJson
{
  double lat = 0.0;
  double lon = 0.0;
  double radiusM = 0.0;
};

struct AreaJson
{
  std::string id;
  std::string name;
  bool enabled = true;
  std::string mode = "strict";
  std::optional<int64_t> expiresAtMs;
  bool skipWhenInside = false;
  std::optional<CircleJson> circle;
  std::vector<std::array<double, 2>> polygon;
};

struct FileJson
{
  int version = 1;
  std::vector<AreaJson> areas;
};
}  // namespace avoid_json

namespace
{
double constexpr kMetersPerDegreeLat = 111320.0;

m2::PointD ToXY(ms::LatLon const & p)
{
  return {p.m_lon, p.m_lat};
}

m2::RectD SegmentRect(ms::LatLon const & a, ms::LatLon const & b)
{
  m2::RectD rect;
  rect.Add(ToXY(a));
  rect.Add(ToXY(b));
  return rect;
}

// Signed area sign of (a, b, c) in lon/lat.
int Orientation(ms::LatLon const & a, ms::LatLon const & b, ms::LatLon const & c)
{
  double const v = (b.m_lon - a.m_lon) * (c.m_lat - a.m_lat) - (b.m_lat - a.m_lat) * (c.m_lon - a.m_lon);
  return (v > 0.0) - (v < 0.0);
}

bool SegmentsCross(ms::LatLon const & a, ms::LatLon const & b, ms::LatLon const & c, ms::LatLon const & d)
{
  return Orientation(a, b, c) * Orientation(a, b, d) < 0 && Orientation(c, d, a) * Orientation(c, d, b) < 0;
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

bool AvoidArea::Intersects(ms::LatLon const & a, ms::LatLon const & b) const
{
  if (!m_rect.IsIntersect(SegmentRect(a, b)))
    return false;
  if (Contains(a) || Contains(b))
    return true;
  if (m_polygon.empty())
  {
    // Closest point of the segment to the centre, on a local plane (metres) around the centre.
    double const kx = kMetersPerDegreeLat * std::cos(m_center.m_lat * M_PI / 180.0);
    double const ax = (a.m_lon - m_center.m_lon) * kx, ay = (a.m_lat - m_center.m_lat) * kMetersPerDegreeLat;
    double const bx = (b.m_lon - m_center.m_lon) * kx, by = (b.m_lat - m_center.m_lat) * kMetersPerDegreeLat;
    double const dx = bx - ax, dy = by - ay;
    double const len2 = dx * dx + dy * dy;
    double const t = len2 > 0.0 ? std::clamp(-(ax * dx + ay * dy) / len2, 0.0, 1.0) : 0.0;
    double const px = ax + t * dx, py = ay + t * dy;
    return px * px + py * py <= m_radiusM * m_radiusM;
  }
  for (size_t i = 0, j = m_polygon.size() - 1; i < m_polygon.size(); j = i++)
    if (SegmentsCross(a, b, m_polygon[i], m_polygon[j]))
      return true;
  return false;
}

AvoidArea AvoidArea::WithMode(AvoidMode mode) const
{
  AvoidArea area = *this;
  area.m_mode = mode;
  return area;
}

AvoidArea AvoidArea::WithSkipWhenInside(bool skip) const
{
  AvoidArea area = *this;
  area.m_skipWhenInside = skip;
  return area;
}

bool AvoidArea::operator==(AvoidArea const & rhs) const
{
  return m_mode == rhs.m_mode && m_center == rhs.m_center && m_radiusM == rhs.m_radiusM && m_polygon == rhs.m_polygon &&
         m_skipWhenInside == rhs.m_skipWhenInside;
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

  // Cheap rejection: most segments of a route are far from every area.
  if (!m_rect.IsIntersect(SegmentRect(a, b)))
    return 1.0;

  double factor = 1.0;
  for (auto const & area : m_areas)
  {
    double const areaFactor = FactorOf(area.GetMode());
    if (areaFactor > factor && area.Intersects(a, b))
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
  std::vector<AvoidArea> relaxed;
  for (auto const & area : m_areas)
  {
    bool const inside =
        std::any_of(checkpoints.begin(), checkpoints.end(), [&](auto const & p) { return area.Contains(p); });
    if (!inside)
      relaxed.push_back(area);
    else if (!area.SkipsWhenInside())
      relaxed.push_back(area.WithMode(AvoidMode::Prefer));
  }
  return AvoidAreas(std::move(relaxed));
}

std::vector<AvoidArea> ParseAvoidAreasJson(std::string_view json, int64_t nowMs)
{
  avoid_json::FileJson file;
  glz::opts constexpr opts{.error_on_unknown_keys = false};
  if (auto const ec = glz::read<opts>(file, json); ec)
  {
    LOG(LWARNING, ("Ignoring unreadable avoid areas file"));
    return {};
  }

  std::vector<AvoidArea> areas;
  for (auto const & a : file.areas)
  {
    if (!a.enabled || (a.expiresAtMs && *a.expiresAtMs <= nowMs))
      continue;
    auto const mode = a.mode == "prefer" ? AvoidMode::Prefer : AvoidMode::Strict;
    std::optional<AvoidArea> area;
    if (a.circle)
    {
      area = AvoidArea::Circle({a.circle->lat, a.circle->lon}, a.circle->radiusM, mode);
    }
    else
    {
      std::vector<ms::LatLon> polygon;
      for (auto const & [lat, lon] : a.polygon)
        polygon.emplace_back(lat, lon);
      area = AvoidArea::Polygon(std::move(polygon), mode);
    }
    if (area->IsValid())
      areas.push_back(area->WithSkipWhenInside(a.skipWhenInside));
    else
      LOG(LWARNING, ("Ignoring invalid avoid area", a.id));
  }
  return areas;
}

std::vector<AvoidArea> LoadAvoidAreasFile()
{
  std::ifstream in(GetPlatform().WritablePathForFile(std::string(kAvoidAreasFileName)));
  if (!in)
    return {};
  std::string const json((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
  // An area avoided until tonight does not count for a departure chosen tomorrow.
  auto const nowMs = static_cast<int64_t>(GetVoltDepartureTimestamp()) * 1000;
  return ParseAvoidAreasJson(json, nowMs);
}

AvoidAreas RouteAvoidAreas(std::vector<AvoidArea> areas, std::vector<AvoidArea> const & driverAreas,
                           std::vector<ms::LatLon> const & checkpoints)
{
  areas.insert(areas.end(), driverAreas.begin(), driverAreas.end());
  if (areas.empty())
    return {};
  return AvoidAreas(std::move(areas)).RelaxedFor(checkpoints);
}
}  // namespace routing::volt
