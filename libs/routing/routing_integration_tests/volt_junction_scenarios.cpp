#include "testing/testing.hpp"

#include "routing/routing_integration_tests/routing_test_tools.hpp"

#include "routing/route.hpp"
#include "routing/turns.hpp"
#include "routing/volt_junction_view.hpp"

#include "geometry/mercator.hpp"

#include "base/logging.hpp"
#include "base/string_utils.hpp"

#include <cstdlib>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

/// VoltNav: writes the junction views of real routes as JSON scenarios (docs/volt/JUNCTION_VIEW.md).
/// A tool run by hand with maps: it does nothing without VOLT_JUNCTION_ROUTES (a TSV file: id, start lat, lon,
/// finish lat, lon) and VOLT_JUNCTION_OUT (the JSON lines to write).
namespace volt_junction_scenarios
{
using namespace routing;

std::string Quoted(std::string const & s)
{
  std::string res = "\"";
  for (char const c : s)
  {
    if (c == '"' || c == '\\')
      res += '\\';
    if (static_cast<unsigned char>(c) >= 0x20)
      res += c;
  }
  return res + '"';
}

std::string ToJson(routing::volt::JunctionRoad const & road)
{
  std::ostringstream out;
  out.precision(1);
  out << std::fixed << "{\"joins\":" << (road.m_joins ? "true" : "false")
      << ",\"link\":" << (road.m_isLink ? "true" : "false") << ",\"lanes\":" << static_cast<int>(road.m_lanes)
      << ",\"exit\":" << Quoted(road.m_exit) << ",\"ref\":" << Quoted(road.m_ref)
      << ",\"destinationRef\":" << Quoted(road.m_destinationRef) << ",\"destination\":" << Quoted(road.m_destination)
      << ",\"points\":[";
  for (size_t i = 0; i < road.m_points.size(); ++i)
    out << (i == 0 ? "" : ",") << road.m_points[i].x << ',' << road.m_points[i].y;
  out << "]}";
  return out.str();
}

std::string ToJson(turns::lanes::LanesInfo const & lanes)
{
  std::string res = "[";
  for (auto const & lane : lanes)
  {
    res += res.size() == 1 ? "{\"ways\":[" : ",{\"ways\":[";
    bool first = true;
    for (auto const way : lane.laneWays.GetActiveLaneWays())
    {
      res += (first ? "" : ",") + Quoted(DebugPrint(way));
      first = false;
    }
    res += "],\"taken\":" + Quoted(DebugPrint(lane.recommendedWay)) + "}";
  }
  return res + "]";
}

UNIT_TEST(VoltJunctionScenarios)
{
  char const * routes = std::getenv("VOLT_JUNCTION_ROUTES");
  char const * path = std::getenv("VOLT_JUNCTION_OUT");
  if (!routes || !path)
    return;

  std::ifstream in(routes);
  std::ofstream out(path);
  for (std::string line; std::getline(in, line);)
  {
    std::istringstream fields(line);
    std::string id;
    ms::LatLon start, finish;
    if (!(fields >> id >> start.m_lat >> start.m_lon >> finish.m_lat >> finish.m_lon))
      continue;

    auto const result =
        integration::CalculateRoute(integration::GetVehicleComponents(VehicleType::Car), mercator::FromLatLon(start),
                                    {0.0, 0.0}, mercator::FromLatLon(finish));
    if (result.second != RouterResultCode::NoError)
    {
      LOG(LWARNING, (id, result.second));
      continue;
    }
    auto const & segments = result.first->GetRouteSegments();
    size_t views = 0;
    for (size_t i = 0; i + 1 < segments.size(); ++i)
    {
      auto const & turn = segments[i].GetTurn();
      auto const & view = turn.m_junctionView;
      if (!view)
        continue;
      ++views;
      auto const at = mercator::ToLatLon(segments[i].GetJunction().GetPoint());
      out.precision(5);
      out << std::fixed << "{\"route\":" << Quoted(id) << ",\"lat\":" << at.m_lat << ",\"lon\":" << at.m_lon
          << ",\"turn\":" << Quoted(DebugPrint(turn.m_turn)) << ",\"side\":" << Quoted(DebugPrint(view->m_side))
          << ",\"lanes\":" << ToJson(turn.m_lanes) << ",\"forkIndex\":" << view->m_forkIndex
          << ",\"lanesBefore\":" << static_cast<int>(view->m_lanesBefore) << ",\"lanesSince\":" << view->m_lanesSinceM
          << ",\"road\":" << ToJson(view->m_route) << ",\"others\":[";
      for (size_t j = 0; j < view->m_others.size(); ++j)
        out << (j == 0 ? "" : ",") << ToJson(view->m_others[j]);
      out << "]}\n";
    }
    LOG(LINFO, (id, "junction views:", views));
  }
}
}  // namespace volt_junction_scenarios
