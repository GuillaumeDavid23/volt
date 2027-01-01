#include "testing/testing.hpp"

#include "routing/routing_integration_tests/routing_test_tools.hpp"

#include "routing/features_road_graph.hpp"
#include "routing/route.hpp"
#include "routing/router_delegate.hpp"
#include "routing/routing_session.hpp"

#include "routing_common/car_model.hpp"

#include "indexer/classificator.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/scales.hpp"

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
#include <optional>
#include <random>
#include <sstream>
#include <string>
#include <vector>

/// VoltNav: how many routes a driver gets while looking for the way out of a car park.
/// A tool run by hand with maps: it does nothing without VOLT_CAR_PARKS ("lat lon lat lon count kind": the centre of an
/// area, a destination, how many car parks around the centre, "aisles" or "rows") and VOLT_REPLAY_OUT.
/// "aisles": the car wanders in the mapped aisles at 15 km/h for 90 s and leaves by the first street. "rows": it goes
/// up and down the rows of a parking area for 120 s, whatever the map shows there, then to the closest street. It goes
/// on along the street at 30 km/h. VOLT_WITHOUT_CAR_PARKS=1 is the former rule. Lines: position, routes asked inside,
/// seconds without an instruction inside, seconds from the street to the first fix with an instruction (-1: none in 30
/// s), routes asked on the street.
namespace volt_car_parks
{
using namespace routing;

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
    return m_router.FindClosestProjectionToRoad(point, direction, radius, proj);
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
  m2::PointD m_direction;
  double m_speedMpS = 0.0;
  bool m_onStreet = false;
};

class Bench
{
public:
  Bench()
    : m_components(integration::GetVehicleComponents(VehicleType::Car))
    , m_dataSource(m_components.GetFeaturesFetcher().GetDataSource(), nullptr /* numMwmIDs */)
    , m_graph(m_dataSource, IRoadGraph::Mode::ObeyOnewayTag,
              std::make_shared<CarModelFactory>([](std::string const &) { return std::string(); }))
    , m_service(classif().GetTypeByPath({"highway", "service"}))
    , m_aisle(classif().GetTypeByPath({"highway", "service", "parking_aisle"}))
  {}

  /// An aisle junction of every car park, 400 m apart.
  std::vector<geometry::PointWithAltitude> FindCarParks(ms::LatLon const & center, size_t count)
  {
    std::vector<geometry::PointWithAltitude> parks;
    m_components.GetFeaturesFetcher().GetDataSource().ForEachInRect([&](FeatureType & ft)
    {
      if (parks.size() >= count || ft.GetGeomType() != feature::GeomType::Line ||
          !feature::TypesHolder(ft).Has(m_aisle))
        return;
      ft.ParseGeometry(FeatureType::BEST_GEOMETRY);
      auto const point = ft.GetPoint(0);
      for (auto const & park : parks)
        if (mercator::DistanceOnEarth(park.GetPoint(), point) < 400.0)
          return;
      parks.emplace_back(point);
    }, mercator::RectByCenterXYAndSizeInMeters(mercator::FromLatLon(center), 15000.0), scales::GetUpperScale());
    return parks;
  }

  /// The large parking areas of the map, whether or not their aisles are on it.
  std::vector<m2::RectD> FindParkingAreas(ms::LatLon const & center, size_t count)
  {
    auto const parking = classif().GetTypeByPath({"amenity", "parking"});
    std::vector<m2::RectD> areas;
    m_components.GetFeaturesFetcher().GetDataSource().ForEachInRect([&](FeatureType & ft)
    {
      if (areas.size() >= count || ft.GetGeomType() != feature::GeomType::Area ||
          !feature::TypesHolder(ft).HasWithSubclass(parking))
        return;
      auto const rect = ft.GetLimitRect(FeatureType::BEST_GEOMETRY);
      if (mercator::DistanceOnEarth(rect.LeftBottom(), rect.RightBottom()) >= 90.0 &&
          mercator::DistanceOnEarth(rect.LeftBottom(), rect.LeftTop()) >= 60.0)
        areas.push_back(rect);
    }, mercator::RectByCenterXYAndSizeInMeters(mercator::FromLatLon(center), 15000.0), scales::GetUpperScale());
    return areas;
  }

  /// Up and down the rows of an area, whatever the map shows there, then along the closest street.
  std::vector<Fix> Rows(m2::RectD const & area)
  {
    double constexpr kSpeedMpS = 5.0;
    double constexpr kRowM = 16.0;
    size_t constexpr kInsideSec = 120;
    double const widthM = mercator::DistanceOnEarth(area.LeftBottom(), area.RightBottom());
    double const heightM = mercator::DistanceOnEarth(area.LeftBottom(), area.LeftTop());
    std::vector<m2::PointD> path;
    bool east = true;
    for (double y = 0.0; y <= heightM; y += kRowM, east = !east)
      for (double const x : {east ? 0.0 : widthM, east ? widthM : 0.0})
        path.push_back(mercator::GetSmPoint(area.LeftBottom(), x, y));
    std::vector<Fix> fixes;
    double leftM = 0.0;
    auto const drive = [&](m2::PointD const & from, m2::PointD const & to, double speed, bool onStreet)
    {
      double const lengthM = mercator::DistanceOnEarth(from, to);
      double atM = leftM;
      for (; atM < lengthM; atM += speed)
        fixes.push_back({from + (to - from) * (atM / lengthM), to - from, speed, onStreet});
      leftM = atM - lengthM;
    };
    for (size_t i = 0; i + 1 < path.size() && fixes.size() < kInsideSec; ++i)
      drive(path[i], path[i + 1], kSpeedMpS, false);

    std::vector<std::pair<Edge, geometry::PointWithAltitude>> edges;
    m_graph.FindClosestEdges(mercator::RectByCenterXYAndSizeInMeters(fixes.back().m_point, 300.0), 100, edges);
    for (auto const & [edge, projection] : edges)
    {
      if (IsService(edge.GetFeatureId()))
        continue;
      drive(fixes.back().m_point, projection.GetPoint(), kSpeedMpS, false);
      size_t const end = fixes.size() + 30;
      auto at = edge;
      auto from = projection.GetPoint();
      while (fixes.size() < end)
      {
        drive(from, at.GetEndPoint(), 8.3, true);
        from = at.GetEndPoint();
        IRoadGraph::EdgeListT next;
        m_graph.GetOutgoingEdges(at.GetEndJunction(), next);
        auto const back = at.GetStartPoint();
        auto const it = std::find_if(next.begin(), next.end(), [&](Edge const & e)
        { return !e.GetEndPoint().EqualDxDy(back, mercator::kPointEqualityEps) && !IsService(e.GetFeatureId()); });
        if (it == next.end())
          break;
        at = *it;
      }
      break;
    }
    return fixes;
  }

  void Run(std::ofstream & out, std::vector<Fix> const & fixes, m2::PointD const & finish, uint32_t seed)
  {
    if (fixes.empty() || !fixes.back().m_onStreet)
      return;

    RoutingSession session;
    session.Init(nullptr /* pointCheckCallback */);
    session.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
    session.SetRouter(std::make_unique<SharedRouter>(m_components.GetRouter()), nullptr);
    if (!Reroute(session, fixes.front().m_point, m2::PointD::Zero(), finish))
      return;
    TEST(session.EnableFollowMode(), ());

    std::mt19937 random(seed);
    std::normal_distribution<double> normal;
    double x = 0.0;
    double y = 0.0;
    size_t inside = 0;
    size_t outside = 0;
    size_t silentSec = 0;
    int backSec = -1;
    int streetSec = 0;
    for (size_t i = 0; i < fixes.size(); ++i)
    {
      auto const & fix = fixes[i];
      // A 4 m error that lasts.
      x = 0.9 * x + 1.7 * normal(random);
      y = 0.9 * y + 1.7 * normal(random);
      auto const point = mercator::GetSmPoint(fix.m_point, x, y);
      auto const at = mercator::ToLatLon(point);
      location::GpsInfo info;
      info.m_source = location::EAndroidNative;
      info.m_timestamp = 1000.0 + static_cast<double>(i);
      info.m_latitude = at.m_lat;
      info.m_longitude = at.m_lon;
      info.m_horizontalAccuracy = 6.0;
      info.m_speed = fix.m_speedMpS;
      info.m_bearing = location::AngleToBearing(math::RadToDeg(ang::AngleTo(m2::PointD::Zero(), fix.m_direction)));
      auto const state = session.OnLocationPositionChanged(info);
      if (state == SessionState::RouteNeedRebuild)
      {
        ++(fix.m_onStreet ? outside : inside);
        // The answer comes a second later in the app.
        Reroute(session, point, fix.m_direction, finish);
      }
      FollowingInfo following;
      session.GetRouteFollowingInfo(following);
      bool const told = state != SessionState::RouteNeedRebuild && following.m_distToTurn.IsValid();
      if (!fix.m_onStreet)
        silentSec += !told;
      else if (++streetSec && told && backSec < 0)
        backSec = streetSec;
    }
    out << DebugPrint(mercator::ToLatLon(fixes.front().m_point)) << '\t' << inside << '\t' << silentSec << '\t'
        << backSec << '\t' << outside << std::endl;
  }

private:
  bool Reroute(RoutingSession & session, m2::PointD const & from, m2::PointD const & direction,
               m2::PointD const & finish)
  {
    RouterDelegate delegate;
    RoutesResult result("mapsme", 0 /* routesId */);
    auto const code = m_components.GetRouter().CalculateRoute(Checkpoints(from, finish), direction, false /* adjust */,
                                                              false /* needAlternatives */, delegate, result);
    if (code != RouterResultCode::NoError || !result.IsValid())
      return false;
    session.AssignRouteForTesting(Route(result.GetActive()), RouterResultCode::NoError);
    return true;
  }

  bool IsService(FeatureID const & id) const
  {
    feature::TypesHolder types;
    m_graph.GetFeatureTypes(id, types);
    return types.HasWithSubclass(m_service);
  }

public:
  std::vector<Fix> Wander(geometry::PointWithAltitude junction, uint32_t seed)
  {
    std::mt19937 random(seed);
    std::vector<Fix> fixes;
    std::optional<size_t> street;
    m2::PointD direction = m2::PointD::Zero();
    double leftM = 0.0;
    for (size_t step = 0; step < 2000; ++step)
    {
      if (street ? fixes.size() >= *street + 30 : fixes.size() > 400)
        break;
      IRoadGraph::EdgeListT edges;
      m_graph.GetOutgoingEdges(junction, edges);
      // No U-turn unless the aisle ends, and no street during the first 90 s.
      std::vector<Edge> choices;
      std::vector<Edge> streets;
      std::vector<Edge> back;
      for (auto const & edge : edges)
      {
        auto const along = edge.GetEndPoint() - edge.GetStartPoint();
        if (along.IsAlmostZero())
          continue;
        if (!direction.IsAlmostZero() && m2::DotProduct(along.Normalize(), direction.Normalize()) < -0.9)
          back.push_back(edge);
        else if (!IsService(edge.GetFeatureId()))
          streets.push_back(edge);
        else
          choices.push_back(edge);
      }
      if (!streets.empty() && (street || fixes.size() >= 90))
        choices = streets;
      if (choices.empty())
        choices = back;
      if (choices.empty())
        break;
      auto const & edge = choices[random() % choices.size()];
      bool const onStreet = !IsService(edge.GetFeatureId());
      if (onStreet && !street && fixes.size() >= 90)
        street = fixes.size();
      direction = edge.GetEndPoint() - edge.GetStartPoint();
      double const lengthM = mercator::DistanceOnEarth(edge.GetStartPoint(), edge.GetEndPoint());
      double const speed = street ? 8.3 : 4.2;
      double atM = leftM;
      for (; atM < lengthM; atM += speed)
        fixes.push_back({edge.GetStartPoint() + direction * (atM / lengthM), direction, speed, street.has_value()});
      leftM = atM - lengthM;
      junction = edge.GetEndJunction();
    }
    return fixes;
  }

private:
  integration::IRouterComponents & m_components;
  MwmDataSource m_dataSource;
  FeaturesRoadGraph m_graph;
  uint32_t m_service;
  uint32_t m_aisle;
};

UNIT_TEST(VoltCarParks)
{
  char const * area = std::getenv("VOLT_CAR_PARKS");
  char const * path = std::getenv("VOLT_REPLAY_OUT");
  if (!area || !path)
    return;

  std::istringstream fields(area);
  ms::LatLon center, finish;
  size_t count = 0;
  std::string kind;
  TEST(fields >> center.m_lat >> center.m_lon >> finish.m_lat >> finish.m_lon >> count >> kind, (area));
  std::ofstream out(path);
  Bench bench;
  uint32_t seed = 0;
  if (kind == "aisles")
    for (auto const & park : bench.FindCarParks(center, count))
      bench.Run(out, bench.Wander(park, ++seed), mercator::FromLatLon(finish), seed);
  else
    for (auto const & area : bench.FindParkingAreas(center, count))
      bench.Run(out, bench.Rows(area), mercator::FromLatLon(finish), ++seed);
}
}  // namespace volt_car_parks
