#pragma once

#include "geometry/latlon.hpp"
#include "geometry/rect2d.hpp"

#include <string>
#include <vector>

class DataSource;

namespace routing::volt
{
// VoltNav: a rest area (highway=rest_area) or a service area (highway=services) of the map. Which carriageway it is on
// is worked out by the app from the route (android/libs/ev RestAreas).
struct RestArea
{
  ms::LatLon m_center;
  std::string m_name;
  bool m_services = false;
};

// Those whose centre is in |rect|. Reads map data only; any thread.
std::vector<RestArea> GetRestAreas(DataSource const & dataSource, m2::RectD const & rect);

// One line for the app: "services (0/1)<TAB>lat<TAB>lon<TAB>name".
std::string ToLine(RestArea const & area);
}  // namespace routing::volt
