#pragma once

#include "geometry/point2d.hpp"

#include <string>
#include <vector>

class DataSource;

namespace volt
{
/// Names of the toll booths (barrier=toll_booth) lying on a route, in driving order. A booth counts when it is within
/// a few metres of the polyline (mercator points). Unnamed booths come back as empty names, so a caller knows the
/// route crosses a booth it cannot price.
std::vector<std::string> GetTollBoothsAlong(DataSource const & dataSource, std::vector<m2::PointD> const & polyline);
}  // namespace volt
