#include "testing/testing.hpp"

#include "routing/routing_integration_tests/routing_test_tools.hpp"

#include "routing/features_road_graph.hpp"
#include "routing/route.hpp"
#include "routing/routing_session.hpp"

#include "routing_common/car_model.hpp"

#include "platform/location.hpp"

#include "geometry/angles.hpp"
#include "geometry/mercator.hpp"

#include "base/logging.hpp"
#include "base/math.hpp"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <fstream>
#include <memory>
#include <random>
#include <sstream>
#include <string>
#include <vector>

/// VoltNav: how long the guidance takes to see that the car left its route, and how often it is wrong about it.
/// A tool run by hand with maps: it does nothing without VOLT_REPLAY_ROUTES (a TSV file: id, start lat, lon,
/// finish lat, lon) and VOLT_REPLAY_OUT. Every route is driven whole with GPS errors (nothing may be seen), then every
/// turn of it is missed by going straight on. VOLT_GPS_ERROR is the usual error in meters (4 by default).
/// Lines: id, "drive", km, wrong departures; id, "miss", km/h, seconds and meters from the fork, -1 when never seen.
namespace volt_missed_exits
{
using namespace routing;

/// Forwards to the router of the components, which the session would otherwise own.
class SharedRouter : public IRouter
{
public:
  explicit SharedRouter(IRouter & router) : m_router(router) {}
  std::string GetName() const override { return m_router.GetName(); }
  void ClearState() override {}
  void SetGuides(GuidesTracks &&) override {}
  RouterResultCode CalculateRoute(Checkpoints const &, m2::PointD const &, bool, bool, RouterDelegate const &,
                                  RoutesResult &) override
  {
    return RouterResultCode::RouteNotFound;
  }
  bool FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                   EdgeProj & proj) override
  {
    static bool const without = std::getenv("VOLT_WITHOUT_ROADS") != nullptr;
    return !without && m_router.FindClosestProjectionToRoad(point, direction, radius, proj);
  }
  bool FindVoltRoadsAround(m2::PointD const & point, m2::PointD const & direction, double radiusM,
                           routing::volt::RoadsAround & roads) override
  {
    static bool const without = std::getenv("VOLT_WITHOUT_CAR_PARKS") != nullptr;
    return !without && m_router.FindVoltRoadsAround(point, direction, radiusM, roads);
  }

private:
  IRouter & m_router;
};

struct Fix
{
  m2::PointD m_point;
  double m_bearingDeg = 0.0;
  double m_speedMpS = 0.0;
};

/// The errors of a receiver last: each one keeps most of the one before.
class GpsError
{
public:
  GpsError(double errorM, uint32_t seed) : m_errorM(errorM), m_random(seed), m_x(Draw()), m_y(Draw()) {}

  location::GpsInfo Next(Fix const & fix, double second)
  {
    double constexpr kKept = 0.9;
    double const fresh = std::sqrt(1.0 - kKept * kKept);
    m_x = kKept * m_x + fresh * Draw();
    m_y = kKept * m_y + fresh * Draw();
    auto const at = mercator::ToLatLon(mercator::GetSmPoint(fix.m_point, m_x, m_y));
    location::GpsInfo info;
    info.m_source = location::EAndroidNative;
    info.m_timestamp = 1.0 + second;
    info.m_latitude = at.m_lat;
    info.m_longitude = at.m_lon;
    // Radius of 68 % for an error of |m_errorM| on each axis.
    info.m_horizontalAccuracy = 1.5 * m_errorM;
    info.m_speed = fix.m_speedMpS;
    double constexpr kBearingErrorDeg = 4.0;
    info.m_bearing = std::fmod(fix.m_bearingDeg + kBearingErrorDeg * m_normal(m_random) + 360.0, 360.0);
    return info;
  }

private:
  double Draw() { return m_errorM * m_normal(m_random); }

  double m_errorM;
  std::mt19937 m_random;
  std::normal_distribution<double> m_normal;
  double m_x;
  double m_y;
};

double Bearing(m2::PointD const & from, m2::PointD const & to)
{
  return location::AngleToBearing(math::RadToDeg(ang::AngleTo(from, to)));
}

/// A fix a second along |points|, |speeds| being those of their segments.
std::vector<Fix> Sample(std::vector<m2::PointD> const & points, std::vector<double> const & speeds)
{
  std::vector<Fix> fixes;
  double leftM = 0.0;
  for (size_t i = 0; i + 1 < points.size(); ++i)
  {
    double const lengthM = mercator::DistanceOnEarth(points[i], points[i + 1]);
    if (lengthM < 0.01)
      continue;
    double atM = leftM;
    for (; atM < lengthM; atM += speeds[i])
    {
      fixes.push_back(
          {points[i] + (points[i + 1] - points[i]) * (atM / lengthM), Bearing(points[i], points[i + 1]), speeds[i]});
    }
    leftM = atM - lengthM;
  }
  return fixes;
}

class Bench
{
public:
  explicit Bench(std::ofstream & out, double errorM)
    : m_out(out)
    , m_errorM(errorM)
    , m_components(integration::GetVehicleComponents(VehicleType::Car))
    , m_dataSource(m_components.GetFeaturesFetcher().GetDataSource(), nullptr /* numMwmIDs */)
    , m_graph(m_dataSource, IRoadGraph::Mode::ObeyOnewayTag,
              std::make_shared<CarModelFactory>([](std::string const &) { return std::string(); }))
  {}

  void Run(std::string const & id, ms::LatLon const & start, ms::LatLon const & finish)
  {
    auto const result = integration::CalculateRoute(m_components, mercator::FromLatLon(start), {0.0, 0.0},
                                                    mercator::FromLatLon(finish));
    if (result.second != RouterResultCode::NoError)
    {
      LOG(LWARNING, (id, result.second));
      return;
    }
    Route const & route = *result.first;
    auto const & segments = route.GetRouteSegments();
    std::vector<m2::PointD> points = {route.GetPoly().Front()};
    std::vector<double> speeds;
    double timeS = 0.0;
    for (auto const & segment : segments)
    {
      auto const to = segment.GetJunction().GetPoint();
      double const lastsS = segment.GetTimeFromBeginningSec() - timeS;
      timeS = segment.GetTimeFromBeginningSec();
      double const lengthM = mercator::DistanceOnEarth(points.back(), to);
      speeds.push_back(math::Clamp(lastsS > 0.0 ? lengthM / lastsS : 8.0, 4.0, 36.0));
      points.push_back(to);
    }

    size_t wrong = 0;
    size_t constexpr kDrives = 5;
    for (uint32_t seed = 0; seed < kDrives; ++seed)
      wrong += CountDepartures(route, Sample(points, speeds), seed);
    m_out << id << "\tdrive\t" << route.GetTotalDistanceMeters() * kDrives / 1000.0 << '\t' << wrong << '\n';

    for (size_t i = 5; i + 5 < segments.size(); ++i)
    {
      auto const & turn = segments[i].GetTurn();
      bool const straightOn = turn.m_turn == turns::CarDirection::GoStraight;
      if (turn.IsTurnNone() || straightOn || turn.m_turn == turns::CarDirection::StayOnRoundAbout ||
          turn.m_turn == turns::CarDirection::EnterRoundAbout || turn.m_turn == turns::CarDirection::LeaveRoundAbout)
        continue;
      Miss(id, route, points, speeds, i + 1, turn.m_junctionView != nullptr);
    }
  }

private:
  std::unique_ptr<RoutingSession> Follow(Route const & route)
  {
    auto session = std::make_unique<RoutingSession>();
    session->Init(nullptr /* pointCheckCallback */);
    session->SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
    session->SetRouter(std::make_unique<SharedRouter>(m_components.GetRouter()), nullptr);
    session->AssignRouteForTesting(Route(route), RouterResultCode::NoError);
    TEST(session->EnableFollowMode(), ());
    return session;
  }

  size_t CountDepartures(Route const & route, std::vector<Fix> const & fixes, uint32_t seed)
  {
    auto session = Follow(route);
    GpsError gps(m_errorM, seed);
    size_t count = 0;
    double second = 0.0;
    for (auto const & fix : fixes)
    {
      auto const info = gps.Next(fix, second++);
      if (session->OnLocationPositionChanged(info) == SessionState::RouteNeedRebuild)
      {
        ++count;
        LOG(LINFO, ("Wrong departure at", mercator::ToLatLon(fix.m_point), "seed", seed));
        // As after a new route from there.
        session = Follow(route);
      }
      if (session->IsFinished())
        break;
    }
    return count;
  }

  /// Goes straight on at |points[fork]|.
  void Miss(std::string const & id, Route const & route, std::vector<m2::PointD> const & points,
            std::vector<double> const & speeds, size_t fork, bool isFastRoadFork)
  {
    std::vector<m2::PointD> track;
    double beforeM = 0.0;
    size_t first = fork;
    while (first > 1 && beforeM < 400.0)
    {
      beforeM += mercator::DistanceOnEarth(points[first], points[first - 1]);
      --first;
    }
    track.assign(points.begin() + first, points.begin() + fork + 1);
    size_t const forkIndex = track.size() - 1;

    double aheadM = 0.0;
    auto junction = geometry::PointWithAltitude(points[fork]);
    for (size_t step = 0; aheadM < 2500.0; ++step)
    {
      IRoadGraph::EdgeListT edges;
      m_graph.GetOutgoingEdges(junction, edges);
      m2::PointD const from = track[track.size() - 2];
      double best = step == 0 ? 50.0 : 100.0;
      std::optional<geometry::PointWithAltitude> next;
      for (auto const & edge : edges)
      {
        auto const to = edge.GetEndPoint();
        if (step == 0 && to.EqualDxDy(points[fork + 1], mercator::kPointEqualityEps))
          continue;
        double const turnDeg = std::abs(
            math::RadToDeg(ang::GetShortestDistance(ang::AngleTo(from, track.back()), ang::AngleTo(track.back(), to))));
        if (turnDeg < best)
        {
          best = turnDeg;
          next = edge.GetEndJunction();
        }
      }
      if (!next)
        break;
      aheadM += mercator::DistanceOnEarth(track.back(), next->GetPoint());
      track.push_back(next->GetPoint());
      junction = *next;
    }
    if (aheadM < 600.0)
      return;

    double const speed = std::max(8.0, speeds[fork - 1]);
    auto fixes = Sample(track, std::vector<double>(track.size(), speed));
    double forkM = 0.0;
    for (size_t i = 0; i < forkIndex; ++i)
      forkM += mercator::DistanceOnEarth(track[i], track[i + 1]);

    auto session = Follow(route);
    // The session is taken along the route up to there.
    for (size_t i = 1; i <= first; ++i)
    {
      auto const at = mercator::ToLatLon(points[i]);
      location::GpsInfo info;
      info.m_source = location::EAndroidNative;
      info.m_latitude = at.m_lat;
      info.m_longitude = at.m_lon;
      info.m_horizontalAccuracy = 5.0;
      info.m_speed = 1.0;
      session->OnLocationPositionChanged(info);
    }

    GpsError gps(m_errorM, static_cast<uint32_t>(fork));
    double const forkS = forkM / speed;
    double seenS = -1.0;
    for (size_t second = 0; second < fixes.size(); ++second)
    {
      auto const state = session->OnLocationPositionChanged(gps.Next(fixes[second], static_cast<double>(second)));
      if (state == SessionState::RouteNeedRebuild && static_cast<double>(second) > forkS)
      {
        seenS = static_cast<double>(second) - forkS;
        break;
      }
      if (session->IsFinished())
        return;
    }
    m_out << id << '\t' << (isFastRoadFork ? "exit" : "turn") << '\t' << static_cast<int>(speed * 3.6) << '\t' << seenS
          << '\t' << (seenS < 0.0 ? -1.0 : seenS * speed) << '\t' << DebugPrint(mercator::ToLatLon(points[fork]))
          << '\n';
  }

  std::ofstream & m_out;
  double m_errorM;
  integration::IRouterComponents & m_components;
  MwmDataSource m_dataSource;
  FeaturesRoadGraph m_graph;
};

UNIT_TEST(VoltMissedExits)
{
  char const * routes = std::getenv("VOLT_REPLAY_ROUTES");
  char const * path = std::getenv("VOLT_REPLAY_OUT");
  if (!routes || !path)
    return;

  char const * error = std::getenv("VOLT_GPS_ERROR");
  std::ifstream in(routes);
  std::ofstream out(path);
  Bench bench(out, error ? std::atof(error) : 4.0);
  for (std::string row; std::getline(in, row);)
  {
    std::istringstream fields(row);
    std::string id;
    ms::LatLon start, finish;
    if (fields >> id >> start.m_lat >> start.m_lon >> finish.m_lat >> finish.m_lon)
      bench.Run(id, start, finish);
  }
}
}  // namespace volt_missed_exits
