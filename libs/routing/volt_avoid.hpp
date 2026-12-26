#pragma once

#include "geometry/latlon.hpp"
#include "geometry/rect2d.hpp"

#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

// VoltNav: areas the driver asks to avoid (a city, a drawn circle or polygon). They only raise the
// selection weight of the segments inside (Purpose::Weight, factor >= 1), so A* stays admissible, the
// ETA stays real and a route still exists when the area cannot be bypassed: the caller then reports
// how much of the route crosses the area instead of failing. See docs/volt/ROUTING_ENGINE_REVIEW.md §11.
namespace routing::volt
{
enum class AvoidMode
{
  // Crossed only when no other route exists (the start, finish or a stop is inside, or the area cuts
  // every road).
  Strict,
  // Crossed when the detour costs more than kPreferAvoidFactor times the time inside.
  Prefer,
};

std::string_view ToString(AvoidMode mode);
std::string DebugPrint(AvoidMode mode);

// Weight factor of a segment inside a Strict area: about 20 h per 100 m at 50 km/h, the same order
// as the inherited traffic TempBlock factor.
double constexpr kStrictAvoidFactor = 1.0E4;
double constexpr kPreferAvoidFactor = 3.0;

class AvoidArea
{
public:
  static AvoidArea Circle(ms::LatLon const & center, double radiusM, AvoidMode mode);
  // Simple polygon (no self-intersection), at least 3 vertices, not crossing the antimeridian.
  static AvoidArea Polygon(std::vector<ms::LatLon> polygon, AvoidMode mode);

  bool IsValid() const;
  bool Contains(ms::LatLon const & p) const;
  // True when the segment |a|-|b| has a point inside the area, even with both ends and its middle outside.
  bool Intersects(ms::LatLon const & a, ms::LatLon const & b) const;
  AvoidMode GetMode() const { return m_mode; }
  AvoidArea WithMode(AvoidMode mode) const;
  // Dropped, not relaxed, when a checkpoint is inside: a ready-made area (« avoid Paris ») is meant for
  // journeys passing by, not for one that starts, stops or ends there.
  bool SkipsWhenInside() const { return m_skipWhenInside; }
  AvoidArea WithSkipWhenInside(bool skip) const;
  // Lon as x, lat as y.
  m2::RectD const & GetLimitRect() const { return m_rect; }

  bool operator==(AvoidArea const & rhs) const;

private:
  AvoidMode m_mode = AvoidMode::Strict;
  ms::LatLon m_center;
  double m_radiusM = 0.0;
  std::vector<ms::LatLon> m_polygon;
  m2::RectD m_rect;
  bool m_skipWhenInside = false;
};

std::string DebugPrint(AvoidArea const & area);

class AvoidAreas
{
public:
  AvoidAreas() = default;
  explicit AvoidAreas(std::vector<AvoidArea> areas);

  bool IsEmpty() const { return m_areas.empty(); }
  std::vector<AvoidArea> const & Get() const { return m_areas; }

  // Weight factor (>= 1) of the segment |a|-|b|: the factor of the strictest area that it enters, 1 outside
  // every area.
  double CalcFactor(ms::LatLon const & a, ms::LatLon const & b) const;
  // Index of the first area containing |p|.
  std::optional<size_t> FindArea(ms::LatLon const & p) const;
  // Strict areas that contain a checkpoint become Prefer: a route must be able to leave the start and
  // reach the finish and stops. Areas that skip when inside are dropped instead.
  AvoidAreas RelaxedFor(std::vector<ms::LatLon> const & checkpoints) const;

  bool operator==(AvoidAreas const & rhs) const { return m_areas == rhs.m_areas; }
  bool operator!=(AvoidAreas const & rhs) const { return !(*this == rhs); }

private:
  std::vector<AvoidArea> m_areas;
  m2::RectD m_rect;
};

// Areas the driver created, stored by the app in a platform-neutral file of the writable directory (format in
// docs/volt/AVOID_AREAS.md). Disabled, expired and invalid areas are skipped; a broken file gives no area.
std::string_view constexpr kAvoidAreasFileName = "volt_avoid_areas.json";
std::vector<AvoidArea> ParseAvoidAreasJson(std::string_view json, int64_t nowMs);
std::vector<AvoidArea> LoadAvoidAreasFile();

// Areas of a car route: the caller's (benchmark) and the driver's, whatever the navigation profile (the driver added
// them on purpose), relaxed for the checkpoints. No area at all: an empty set, so the route is the one without.
AvoidAreas RouteAvoidAreas(std::vector<AvoidArea> areas, std::vector<AvoidArea> const & driverAreas,
                           std::vector<ms::LatLon> const & checkpoints);
}  // namespace routing::volt
