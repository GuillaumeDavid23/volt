#pragma once

#include "geometry/latlon.hpp"
#include "geometry/point2d.hpp"

#include <cstdint>
#include <string>
#include <vector>

class DataSource;

namespace volt
{
// The values are part of the JNI contract (Framework.nativeVoltMotorwayAreasAlong): append, never renumber.
enum MotorwayAreaFacility : uint32_t
{
  Food = 1 << 0,
  Fuel = 1 << 1,
  Toilets = 1 << 2,
};

/// A rest area (highway=rest_area) or a service area (highway=services) near a route.
struct MotorwayArea
{
  /// Along the polyline, at its point closest to the centre of the area.
  double m_distM = 0.0;
  ms::LatLon m_center;
  /// From the centre to the farthest point of the outline; 0 when the map only has a point.
  double m_radiusM = 0.0;
  bool m_services = false;
  /// MotorwayAreaFacility bits found on the map there. A missing bit is not known to be absent.
  uint32_t m_facilities = 0;
  /// Empty when the map has none.
  std::string m_name;
};

/// Areas within a few hundred metres of a route given as mercator points, in driving order. Those of the other
/// carriageway are among them: only the router tells whether a car on the route gets there (routing/volt_access.hpp).
std::vector<MotorwayArea> GetMotorwayAreasAlong(DataSource const & dataSource,
                                                std::vector<m2::PointD> const & polyline);

/// "distM;lat;lon;radiusM;services (0/1);facilities;name", the name last as it may hold any character.
std::string ToLine(MotorwayArea const & area);
}  // namespace volt
