#include "testing/testing.hpp"

#include "routing/routing_integration_tests/routing_test_tools.hpp"

#include "routing/following_info.hpp"
#include "routing/route.hpp"
#include "routing/routing_session.hpp"
#include "routing/turns.hpp"

#include "platform/location.hpp"

#include "geometry/mercator.hpp"

#include "base/logging.hpp"

#include <cstdlib>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

/// VoltNav: drives real routes at the speed of the engine and writes what the guidance says and shows.
/// A tool run by hand with maps: it does nothing without VOLT_REPLAY_ROUTES (a TSV file: id, start lat, lon,
/// finish lat, lon) and VOLT_REPLAY_OUT (the lines to write: id, seconds, km, km/h, distance to the turn, what).
namespace volt_guidance_replay
{
using namespace routing;

void Drive(std::string const & id, Route const & route, bool streets, std::ofstream & out)
{
  RoutingSession session;
  session.Init(nullptr /* pointCheckCallback */);
  session.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  session.EnableTurnNotifications(true);
  session.SetTurnNotificationsUnits(measurement_utils::Units::Metric);
  session.SetTurnNotificationsLocale("fr");
  session.AssignRouteForTesting(Route(route), RouterResultCode::NoError);
  TEST(session.EnableFollowMode(), (id));

  auto const & segments = route.GetRouteSegments();
  auto from = segments.front().GetJunction().GetPoint();
  double routeS = 0.0;  // Clock of the route.
  double fromS = 0.0;   // Clock of the drive.
  double second = 0.0;
  turns::CarDirection shown = turns::CarDirection::Count;
  size_t lanes = 0;
  bool view = false;
  double distM = 0.0;
  for (auto const & segment : segments)
  {
    auto const to = segment.GetJunction().GetPoint();
    double const lengthM = mercator::DistanceOnEarth(from, to);
    // The way from the last road to the destination has no time.
    double constexpr kUntimedSpeedMpS = 3.0;
    double const segmentS = segment.GetTimeFromBeginningSec() - routeS;
    double const lastsS = segmentS > 0.0 ? segmentS : lengthM / kUntimedSpeedMpS;
    double const toS = fromS + lastsS;
    double const speed = lastsS > 0.0 ? lengthM / lastsS : 0.0;
    for (; second <= toS && toS > fromS; second += 1.0)
    {
      double const part = (second - fromS) / (toS - fromS);
      auto const at = mercator::ToLatLon(from + (to - from) * part);
      location::GpsInfo info;
      info.m_source = location::EAndroidNative;
      info.m_timestamp = 1.0 + second;
      info.m_latitude = at.m_lat;
      info.m_longitude = at.m_lon;
      info.m_horizontalAccuracy = 5.0;
      info.m_speed = speed;
      session.OnLocationPositionChanged(info);

      FollowingInfo following;
      session.GetRouteFollowingInfo(following);
      std::vector<std::string> said;
      session.GenerateNotifications(said, streets);

      auto const line = [&](std::string const & what)
      {
        out << id << '\t' << static_cast<int>(second) << '\t' << (distM + lengthM * part) / 1000.0 << '\t'
            << static_cast<int>(speed * 3.6) << '\t' << following.m_distToTurn.ToString() << '\t' << what << '\n';
      };
      if (following.m_turn != shown)
      {
        shown = following.m_turn;
        std::ostringstream what;
        what << "SHOWN " << DebugPrint(shown) << " exit " << following.m_exitNum << " then "
             << DebugPrint(following.m_nextTurn) << " [" << following.m_nextStreetName << "]";
        line(what.str());
      }
      if (lanes != following.m_lanes.size())
      {
        lanes = following.m_lanes.size();
        line("LANES " + std::to_string(lanes));
      }
      if (view != (following.m_junctionView != nullptr))
      {
        view = !view;
        line(view ? "VIEW opens" : "VIEW closes");
      }
      for (auto const & text : said)
        line("SAID " + text);
    }
    distM += lengthM;
    from = to;
    fromS = toS;
    routeS = segment.GetTimeFromBeginningSec();
  }
  out << id << "\tend\t" << DebugPrint(session.IsFinished()) << '\n';
}

UNIT_TEST(VoltGuidanceReplay)
{
  char const * routes = std::getenv("VOLT_REPLAY_ROUTES");
  char const * path = std::getenv("VOLT_REPLAY_OUT");
  if (!routes || !path)
    return;

  std::ifstream in(routes);
  std::ofstream out(path);
  bool const streets = std::getenv("VOLT_REPLAY_STREETS") != nullptr;
  for (std::string row; std::getline(in, row);)
  {
    std::istringstream fields(row);
    std::string id;
    ms::LatLon start, finish;
    if (!(fields >> id >> start.m_lat >> start.m_lon >> finish.m_lat >> finish.m_lon))
      continue;
    auto const result =
        integration::CalculateRoute(integration::GetVehicleComponents(VehicleType::Car), mercator::FromLatLon(start),
                                    {0.0, 0.0}, mercator::FromLatLon(finish));
    if (result.second == RouterResultCode::NoError)
      Drive(id, *result.first, streets, out);
    else
      LOG(LWARNING, (id, result.second));
  }
}
}  // namespace volt_guidance_replay
