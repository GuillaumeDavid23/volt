#include "testing/testing.hpp"

#include "routing/route.hpp"
#include "routing/routing_helpers.hpp"
#include "routing/routing_options.hpp"
#include "routing/routing_settings.hpp"
#include "routing/segment.hpp"
#include "routing/turns.hpp"
#include "routing/volt_eta.hpp"
#include "routing/volt_route_profile.hpp"
#include "routing/volt_stops.hpp"

#include "routing/routing_tests/tools.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/mwm_set.hpp"

#include "platform/location.hpp"
#include "platform/measurement_utils.hpp"

#include "routing_common/maxspeed_conversion.hpp"

#include "geometry/mercator.hpp"
#include "geometry/point2d.hpp"
#include "geometry/point_with_altitude.hpp"

#include <memory>
#include <string>
#include <vector>

namespace route_tests
{
using namespace routing;
using namespace std;

// For all test geometry: geometry[0] == geometry[1], since info about 1st point will be lost.
static vector<m2::PointD> const kTestGeometry = {{0, 0}, {0, 0}, {1, 1}, {1, 2}, {1, 3}, {1, 4}};
static vector<Segment> const kTestSegments = {
    {0, 0, 0, true}, {0, 0, 1, true}, {0, 0, 2, true}, {0, 0, 3, true}, {0, 0, 4, true}};
static vector<turns::TurnItem> const kTestTurns({turns::TurnItem(1, turns::CarDirection::None),
                                                 turns::TurnItem(2, turns::CarDirection::TurnLeft),
                                                 turns::TurnItem(3, turns::CarDirection::TurnRight),
                                                 turns::TurnItem(4, turns::CarDirection::None),
                                                 turns::TurnItem(5, turns::CarDirection::ReachedYourDestination)});
static vector<double> const kTestTimes = {0.0, 7.0, 10.0, 19.0, 20.0};
static vector<RouteSegment::RoadNameInfo> const kTestNames = {{"Street0"}, {"Street1"}, {"Street2"}, {""}, {"Street3"}};

void GetTestRouteSegments(vector<m2::PointD> const & routePoints, vector<turns::TurnItem> const & turns,
                          vector<RouteSegment::RoadNameInfo> const & streets, vector<double> const & times,
                          vector<RouteSegment> & routeSegments)
{
  RouteSegmentsFrom({}, routePoints, turns, streets, routeSegments);
  FillSegmentInfo(kTestTimes, routeSegments);
}

location::GpsInfo GetGps(double x, double y)
{
  location::GpsInfo info;
  info.m_latitude = mercator::YToLat(y);
  info.m_longitude = mercator::XToLon(x);
  info.m_horizontalAccuracy = 2;
  return info;
}

vector<vector<Segment>> const GetSegments()
{
  auto const segmentsAllReal = kTestSegments;
  vector<Segment> const segmentsAllFake = {{kFakeNumMwmId, 0, 0, true},
                                           {kFakeNumMwmId, 0, 1, true},
                                           {kFakeNumMwmId, 0, 2, true},
                                           {kFakeNumMwmId, 0, 3, true},
                                           {kFakeNumMwmId, 0, 4, true}};
  vector<Segment> const segmentsFakeHeadAndTail = {
      {kFakeNumMwmId, 0, 0, true}, {0, 0, 1, true}, {0, 0, 2, true}, {0, 0, 3, true}, {kFakeNumMwmId, 0, 4, true}};
  return {segmentsAllReal, segmentsFakeHeadAndTail, segmentsAllFake};
}

UNIT_TEST(RouteAltitudeProfileIncludesFirstNonemptySubrouteStart)
{
  geometry::PointWithAltitude const finish({19.001, 0}, 110);
  geometry::PointWithAltitude const passed({18.999, 0}, geometry::kInvalidAltitude);
  Route route;
  m2::PointD const points[] = {{19, 0}, finish.GetPoint()};
  route.SetGeometry(std::begin(points), std::end(points));
  vector<RouteSegment> segments;
  segments.emplace_back(Segment(), turns::TurnItem(), finish, RouteSegment::RoadNameInfo{});
  route.SetRouteSegments(std::move(segments));

  for (auto const altitude : {geometry::kInvalidAltitude, geometry::Altitude{0}})
  {
    geometry::PointWithAltitude const start({19, 0}, altitude);
    route.SetSubroutes(vector<Route::SubrouteAttrs>{{passed, start, 0, 0}, {start, finish, 0, 1}}, 1);
    TEST(route.IsValid(), ());
    TEST_EQUAL(route.HaveAltitudes(), altitude == 0, ());
    geometry::Altitudes altitudes;
    route.GetAltitudes(altitudes);
    TEST_EQUAL(altitudes, (geometry::Altitudes{altitude, 110}), ());
  }
}

UNIT_TEST(FinshRouteOnSomeDistanceToTheFinishPointTest)
{
  for (auto const vehicleType : {VehicleType::Car, VehicleType::Bicycle, VehicleType::Pedestrian, VehicleType::Transit})
  {
    auto const settings = GetRoutingSettings(vehicleType);
    for (auto const & segments : GetSegments())
    {
      Route route;
      route.SetRoutingSettings(settings);

      vector<RouteSegment> routeSegments;
      RouteSegmentsFrom(segments, kTestGeometry, kTestTurns, {}, routeSegments);
      FillSegmentInfo(kTestTimes, routeSegments);
      route.SetRouteSegments(std::move(routeSegments));

      route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
      route.SetSubroutes(vector<Route::SubrouteAttrs>(
          {Route::SubrouteAttrs(geometry::PointWithAltitude(kTestGeometry.front(), geometry::kDefaultAltitudeMeters),
                                geometry::PointWithAltitude(kTestGeometry.back(), geometry::kDefaultAltitudeMeters), 0,
                                kTestSegments.size())}));

      // The route should be finished at some distance to the finish point.
      double const distToFinish = settings.m_finishToleranceM;

      route.MoveIterator(GetGps(kTestGeometry.back().x, kTestGeometry.back().y - 0.1));
      TEST(!route.IsSubroutePassed(0), ());
      TEST_GREATER(route.GetCurrentDistanceToEndMeters(), distToFinish, ());

      route.MoveIterator(GetGps(kTestGeometry.back().x, kTestGeometry.back().y - 0.02));
      TEST(!route.IsSubroutePassed(0), ());
      TEST_GREATER(route.GetCurrentDistanceToEndMeters(), distToFinish, ());

      // Finish tolerance value for cars is greater then for other vehicle types.
      // The iterator for other types should be moved closer to the finish point.
      if (vehicleType == VehicleType::Car)
        route.MoveIterator(GetGps(kTestGeometry.back().x, kTestGeometry.back().y - 0.00014));
      else
        route.MoveIterator(GetGps(kTestGeometry.back().x, kTestGeometry.back().y - 0.00011));

      TEST(route.IsSubroutePassed(0), ());
      TEST_LESS(route.GetCurrentDistanceToEndMeters(), distToFinish, ());
    }
  }
}

UNIT_TEST(Volt_RemainingDistancesToCheckpoints)
{
  Route route;
  route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  vector<RouteSegment> routeSegments;
  RouteSegmentsFrom(kTestSegments, kTestGeometry, kTestTurns, {}, routeSegments);
  FillSegmentInfo(kTestTimes, routeSegments);
  double const toIntermediate = routeSegments[1].GetDistFromBeginningMeters();
  double const toFinish = routeSegments.back().GetDistFromBeginningMeters();
  route.SetRouteSegments(std::move(routeSegments));
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());

  auto const at = [](m2::PointD const & p) { return geometry::PointWithAltitude(p, geometry::kDefaultAltitudeMeters); };
  // An intermediate point after the second segment, then the finish.
  route.SetSubroutes(
      vector<Route::SubrouteAttrs>{{at(kTestGeometry[0]), at(kTestGeometry[2]), 0, 2},
                                   {at(kTestGeometry[2]), at(kTestGeometry.back()), 2, kTestSegments.size()}});

  auto distances = route.GetRemainingDistancesToCheckpointsM();
  TEST_EQUAL(distances.size(), 2, ());
  TEST_ALMOST_EQUAL_ABS(distances[0], toIntermediate, 1e-6, ());
  TEST_ALMOST_EQUAL_ABS(distances[1], toFinish, 1e-6, ());

  // Once the intermediate point is passed, only the finish is left.
  route.PassNextSubroute();
  distances = route.GetRemainingDistancesToCheckpointsM();
  TEST_EQUAL(distances.size(), 1, ());
  TEST_LESS_OR_EQUAL(distances[0], toFinish, ());
}

UNIT_TEST(Volt_RouteEnergyProfile)
{
  Route route;
  route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  vector<RouteSegment> routeSegments;
  RouteSegmentsFrom(kTestSegments, kTestGeometry, kTestTurns, {}, routeSegments);
  FillSegmentInfo(kTestTimes, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());

  auto const profile = volt::GetRouteEnergyProfile(route);
  auto const & segments = route.GetRouteSegments();
  TEST_EQUAL(profile.size(), segments.size() + 1, ());
  TEST(profile.front().m_latLon.EqualDxDy(mercator::ToLatLon(kTestGeometry.front()), 1e-9), ());
  TEST_EQUAL(profile.front().m_distM, 0.0, ());
  for (size_t i = 0; i < segments.size(); ++i)
  {
    TEST_EQUAL(profile[i + 1].m_distM, segments[i].GetDistFromBeginningMeters(), ());
    TEST_EQUAL(profile[i + 1].m_timeS, segments[i].GetTimeFromBeginningSec(), ());
    TEST_LESS_OR_EQUAL(profile[i].m_distM, profile[i + 1].m_distM, ());
  }
}

// The measured motorway speeds (volt_eta.hpp) lengthen the ETA only: the energy profile keeps the cruise times.
UNIT_TEST(Volt_RouteEnergyProfile_KeepsTheCruiseSpeed)
{
  auto const makeRoute = [](bool measured)
  {
    Route route;
    route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
    vector<RouteSegment> routeSegments;
    RouteSegmentsFrom(kTestSegments, kTestGeometry, kTestTurns, {}, routeSegments);
    FillSegmentInfo(kTestTimes, routeSegments);
    for (auto & s : routeSegments)
    {
      s.SetRoadTypes(RoutingOptions(RoutingOptions::Road::Motorway));
      // Fast enough for every test segment to be slowed down.
      s.SetSpeedLimit(Maxspeed(measurement_utils::Units::Metric, 130, kInvalidSpeed));
    }
    if (measured)
      volt::ApplyMeasuredMotorwaySpeeds(routeSegments, 1798416000 /* any time */);
    route.SetRouteSegments(std::move(routeSegments));
    route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
    return route;
  };
  Route const before = makeRoute(false);
  Route const after = makeRoute(true);
  TEST_GREATER(after.GetTotalTimeSec(), before.GetTotalTimeSec(), ());

  auto const p0 = volt::GetRouteEnergyProfile(before);
  auto const p1 = volt::GetRouteEnergyProfile(after);
  TEST_EQUAL(p0.size(), p1.size(), ());
  for (size_t i = 0; i < p0.size(); ++i)
  {
    TEST_EQUAL(p0[i].m_distM, p1[i].m_distM, (i));
    TEST_ALMOST_EQUAL_ABS(p0[i].m_timeS, p1[i].m_timeS, 1e-9, (i));
  }
}

UNIT_TEST(Volt_RouteRoadProfile)
{
  Route route;
  route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  vector<RouteSegment> routeSegments;
  RouteSegmentsFrom(kTestSegments, kTestGeometry, kTestTurns, {}, routeSegments);
  FillSegmentInfo(kTestTimes, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());

  size_t calls = 0;
  auto const profile = volt::GetRouteEnergyProfile(route, [&calls](FeatureID const &)
  {
    ++calls;
    return volt::RoadInfo{volt::RoadKind::Primary, true};
  });
  TEST_EQUAL(calls, route.GetRouteSegments().size(), ());
  TEST_EQUAL(profile.front().m_road.m_kind, volt::RoadKind::Unknown, ());
  for (size_t i = 1; i < profile.size(); ++i)
  {
    TEST_EQUAL(profile[i].m_road.m_kind, volt::RoadKind::Primary, ());
    TEST(profile[i].m_road.m_inCity, ());
  }
  // Without a reader, the energy profile is unchanged and every road is unknown.
  for (auto const & p : volt::GetRouteEnergyProfile(route))
    TEST_EQUAL(p.m_road.m_kind, volt::RoadKind::Unknown, ());
}

UNIT_TEST(Volt_RoadKind)
{
  classificator::Load();
  auto const & c = classif();
  auto const kind = [&c](std::vector<std::string_view> const & path)
  {
    feature::TypesHolder types;
    types.Add(c.GetTypeByPath(path));
    return volt::GetRoadKind(types);
  };
  TEST_EQUAL(kind({"highway", "motorway"}), volt::RoadKind::Motorway, ());
  TEST_EQUAL(kind({"highway", "motorway_link"}), volt::RoadKind::Motorway, ());
  TEST_EQUAL(kind({"highway", "trunk"}), volt::RoadKind::Trunk, ());
  TEST_EQUAL(kind({"highway", "secondary_link"}), volt::RoadKind::Secondary, ());
  TEST_EQUAL(kind({"highway", "residential"}), volt::RoadKind::Minor, ());
  TEST_EQUAL(kind({"highway", "service", "parking_aisle"}), volt::RoadKind::Service, ());
  TEST_EQUAL(kind({"highway", "track"}), volt::RoadKind::Service, ());
  TEST_EQUAL(kind({"route", "ferry"}), volt::RoadKind::Other, ());
}

UNIT_TEST(Volt_StopsAlongRoute)
{
  Route route;
  route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  vector<RouteSegment> routeSegments;
  RouteSegmentsFrom(kTestSegments, kTestGeometry, kTestTurns, {}, routeSegments);
  FillSegmentInfo(kTestTimes, routeSegments);
  vector<double> along;
  for (auto const & s : routeSegments)
    along.push_back(s.GetDistFromBeginningMeters());
  route.SetRouteSegments(std::move(routeSegments));
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
  auto const at = [](m2::PointD const & p) { return geometry::PointWithAltitude(p, geometry::kDefaultAltitudeMeters); };
  // One intermediate stop at (1, 1), the end of the second segment.
  route.SetSubroutes(
      vector<Route::SubrouteAttrs>{{at(kTestGeometry[0]), at(kTestGeometry[2]), 0, 2},
                                   {at(kTestGeometry[2]), at(kTestGeometry.back()), 2, kTestSegments.size()}});

  auto const stops = volt::GetStopsAlongRouteM(route);
  TEST_EQUAL(stops.size(), 1, ());
  TEST_ALMOST_EQUAL_ABS(stops[0], along[1], 1e-6, ());

  // A point beside the route near (1, 3) projects after the existing stop; one near (0.5, 0.5) before it.
  double const late = volt::ProjectAlongRouteM(route, {1.01, 3.0});
  TEST_ALMOST_EQUAL_ABS(late, along[3], 1.0, ());
  TEST_EQUAL(volt::PlaceStopAlongRoute(stops, late), 1, ("after the existing stop"));
  double const early = volt::ProjectAlongRouteM(route, {0.51, 0.49});
  TEST_GREATER(early, 0.0, ());
  TEST_LESS(early, stops[0], ());
  TEST_EQUAL(volt::PlaceStopAlongRoute(stops, early), 0, ("before the existing stop"));
  TEST_EQUAL(volt::PlaceStopAlongRoute({}, early), 0, ());

  auto const summary = volt::GetRouteSummary(route);
  TEST_ALMOST_EQUAL_ABS(summary.m_distanceM, along.back(), 1e-6, ());
  TEST_EQUAL(summary.m_tollM, 0.0, ());
  TEST_ALMOST_EQUAL_ABS(summary.m_timeS, route.GetTotalTimeSec(), 1e-6, ());
}

class RegisteredMwmInfo : public MwmInfo
{
public:
  RegisteredMwmInfo() { SetStatus(STATUS_REGISTERED); }
};

UNIT_TEST(Volt_RoadLengths)
{
  RouteSegment::RoadNameInfo motorway("Autoroute");
  motorway.m_ref = "A 29;E 44";
  motorway.m_mwmId = FeatureID(MwmSet::MwmId(make_shared<RegisteredMwmInfo>()), 1);
  auto tail = motorway;
  tail.ClearUselessStringsForTailSegments();
  RouteSegment::RoadNameInfo link("Bretelle");
  link.m_isLink = true;
  vector<RouteSegment> segments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, {motorway, tail, link, {""}, {"Rue"}}, kTestTimes, segments);
  vector<double> along;
  for (auto const & s : segments)
    along.push_back(s.GetDistFromBeginningMeters());
  Route route;
  route.SetRouteSegments(std::move(segments));

  auto const roads = volt::GetRoadLengths(route);
  TEST_EQUAL(roads.size(), 2, ());
  TEST_EQUAL(roads[0].m_name, "A 29", ());
  TEST_ALMOST_EQUAL_ABS(roads[0].m_lengthM, along[1], 1e-6, ("the tail segment keeps the number"));
  TEST_EQUAL(roads[1].m_name, "Rue", ());
  TEST_ALMOST_EQUAL_ABS(roads[1].m_lengthM, along[4] - along[3], 1e-6, ());
}

UNIT_TEST(Volt_TellingRoads)
{
  using Names = vector<string>;
  auto const telling = [](vector<vector<volt::RoadLength>> const & routes) { return volt::GetTellingRoads(routes); };

  // The shared motorway does not tell the routes apart, the roads after it do.
  auto const apart = telling({{{"D 1", 9e3}, {"A 1", 50e3}, {"N 25", 30e3}, {"D 2", 20e3}},
                              {{"D 1", 9e3}, {"A 1", 50e3}, {"D 929", 45e3}, {"Rue", 500}}});
  TEST_EQUAL(apart[0], Names({"N 25", "D 2"}), ());
  TEST_EQUAL(apart[1], Names({"A 1", "D 929"}), ("driving order, short roads left out"));

  // A road the other route follows for a while only still tells which way this one goes.
  auto const longer = telling({{{"A 1", 80e3}, {"D 5", 10e3}}, {{"A 1", 20e3}, {"D 7", 60e3}}});
  TEST_EQUAL(longer[0], Names({"A 1", "D 5"}), ());

  TEST_EQUAL(telling({{}, {{"Rue", 1.0}}}), (vector<Names>{{}, {"Rue"}}), ());
  TEST(telling({}).empty(), ());
}

UNIT_TEST(DistanceAndTimeToCurrentTurnTest)
{
  // |curTurn.m_index| is an index of the point of |curTurn| at polyline |route.m_poly|.

  Route route;
  vector<RouteSegment> routeSegments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, {}, kTestTimes, routeSegments);
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
  vector<turns::TurnItem> turns(kTestTurns);

  route.SetRouteSegments(std::move(routeSegments));

  double distance;
  turns::TurnItem turn;

  {
    // Initial point.
    auto pos = kTestGeometry[0];

    route.GetNearestTurn(distance, turn);
    size_t currentTurnIndex = 2;  // Turn with m_index == 1 is None.
    TEST_ALMOST_EQUAL_ABS(distance, mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]), 0.1, ());
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    double timePassed = 0;

    double time = route.GetCurrentTimeToEndSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[4] - timePassed, 0.1, ());

    time = route.GetCurrentTimeToNearestTurnSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[currentTurnIndex - 1] - timePassed, 0.1, ());
  }
  {
    // Move between points 1 and 2.
    auto const pos = (kTestGeometry[1] + kTestGeometry[2]) / 2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    route.GetNearestTurn(distance, turn);
    size_t const currentTurnIndex = 2;
    TEST_ALMOST_EQUAL_ABS(distance, mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]), 0.1, ());
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    double const timePassed = (kTestTimes[1 - 1] + kTestTimes[2 - 1]) / 2;

    double time = route.GetCurrentTimeToEndSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[4] - timePassed, 0.1, ());

    time = route.GetCurrentTimeToNearestTurnSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[currentTurnIndex - 1] - timePassed, 0.1, ());
  }
  {
    // Move between points 2 and 3.
    auto const pos = kTestGeometry[2] * 0.8 + kTestGeometry[3] * 0.2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    route.GetNearestTurn(distance, turn);
    size_t const currentTurnIndex = 3;
    TEST_ALMOST_EQUAL_ABS(distance, mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]), 0.1, ());
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    double const timePassed = 0.8 * kTestTimes[2 - 1] + 0.2 * kTestTimes[3 - 1];

    double time = route.GetCurrentTimeToEndSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[4] - timePassed, 0.1, ());

    time = route.GetCurrentTimeToNearestTurnSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[currentTurnIndex - 1] - timePassed, 0.1, ());
  }
  {
    // Move between points 3 and 4.
    auto const pos = kTestGeometry[3] * 0.3 + kTestGeometry[4] * 0.7;
    route.MoveIterator(GetGps(pos.x, pos.y));

    route.GetNearestTurn(distance, turn);
    size_t const currentTurnIndex = 5;  // Turn with m_index == 4 is None.
    TEST_ALMOST_EQUAL_ABS(distance, mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]), 0.1, ());
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    double const timePassed = 0.3 * kTestTimes[3 - 1] + 0.7 * kTestTimes[4 - 1];

    double time = route.GetCurrentTimeToEndSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[4] - timePassed, 0.1, ());

    time = route.GetCurrentTimeToNearestTurnSec();
    TEST_ALMOST_EQUAL_ABS(time, kTestTimes[currentTurnIndex - 1] - timePassed, 0.1, ());
  }
}

UNIT_TEST(NextTurnTest)
{
  Route route;
  vector<RouteSegment> routeSegments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, {}, {}, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());

  double distance, nextDistance;
  turns::TurnItem turn, nextTurn;

  {
    // Initial point.
    size_t const currentTurnIndex = 2;  // Turn with m_index == 1 is None.
    route.GetNearestTurn(distance, turn);
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    size_t const nextTurnIndex = 3;
    route.GetNextTurn(nextDistance, nextTurn);
    TEST_EQUAL(nextTurn, kTestTurns[nextTurnIndex - 1], ());
  }
  {
    // Move between points 1 and 2.
    auto const pos = (kTestGeometry[1] + kTestGeometry[2]) / 2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    size_t const currentTurnIndex = 2;
    route.GetNearestTurn(distance, turn);
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    size_t const nextTurnIndex = 3;
    route.GetNextTurn(nextDistance, nextTurn);
    TEST_EQUAL(nextTurn, kTestTurns[nextTurnIndex - 1], ());
  }
  {
    // Move between points 3 and 4.
    auto const pos = (kTestGeometry[3] + kTestGeometry[4]) / 2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    size_t const currentTurnIndex = 5;  // Turn with m_index == 4 is None.
    route.GetNearestTurn(distance, turn);
    TEST_EQUAL(turn, kTestTurns[currentTurnIndex - 1], ());

    // nextTurn is absent.
    route.GetNextTurn(nextDistance, nextTurn);
    TEST_EQUAL(nextTurn, turns::TurnItem(), ());
  }
}

UNIT_TEST(NextTurnsTest)
{
  Route route;
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
  vector<RouteSegment> routeSegments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, {}, {}, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));

  vector<turns::TurnItem> turns(kTestTurns);
  vector<turns::TurnItemDist> turnsDist;

  {
    // Initial point.
    auto const pos = kTestGeometry[0];

    size_t const currentTurnIndex = 2;  // Turn with m_index == 1 is None.
    size_t const nextTurnIndex = 3;
    TEST(route.GetNextTurns(turnsDist), ());
    TEST_EQUAL(turnsDist.size(), 2, ());
    double const firstSegLenM = mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]);
    double const secondSegLenM =
        mercator::DistanceOnEarth(kTestGeometry[currentTurnIndex], kTestGeometry[nextTurnIndex]);
    TEST_EQUAL(turnsDist[0].m_turnItem, kTestTurns[currentTurnIndex - 1], ());
    TEST_EQUAL(turnsDist[1].m_turnItem, kTestTurns[nextTurnIndex - 1], ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[0].m_distMeters, firstSegLenM, 0.1, ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[1].m_distMeters, firstSegLenM + secondSegLenM, 0.1, ());
  }
  {
    // Move between points 1 and 2.
    auto const pos = (kTestGeometry[1] + kTestGeometry[2]) / 2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    size_t const currentTurnIndex = 2;
    size_t const nextTurnIndex = 3;
    TEST(route.GetNextTurns(turnsDist), ());
    TEST_EQUAL(turnsDist.size(), 2, ());
    double const firstSegLenM = mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]);
    double const secondSegLenM =
        mercator::DistanceOnEarth(kTestGeometry[currentTurnIndex], kTestGeometry[nextTurnIndex]);
    TEST_EQUAL(turnsDist[0].m_turnItem, kTestTurns[currentTurnIndex - 1], ());
    TEST_EQUAL(turnsDist[1].m_turnItem, kTestTurns[nextTurnIndex - 1], ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[0].m_distMeters, firstSegLenM, 0.1, ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[1].m_distMeters, firstSegLenM + secondSegLenM, 0.1, ());
  }
  {
    // Move between points 2 and 3.
    auto const pos = (kTestGeometry[2] + kTestGeometry[3]) / 2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    size_t const currentTurnIndex = 3;
    size_t const nextTurnIndex = 5;  // Turn with m_index == 4 is None.
    TEST(route.GetNextTurns(turnsDist), ());
    TEST_EQUAL(turnsDist.size(), 2, ());
    double const firstSegLenM = mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]);
    double const secondSegLenM =
        mercator::DistanceOnEarth(kTestGeometry[currentTurnIndex], kTestGeometry[nextTurnIndex]);
    TEST_EQUAL(turnsDist[0].m_turnItem, kTestTurns[currentTurnIndex - 1], ());
    TEST_EQUAL(turnsDist[1].m_turnItem, kTestTurns[nextTurnIndex - 1], ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[0].m_distMeters, firstSegLenM, 0.1, ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[1].m_distMeters, firstSegLenM + secondSegLenM, 0.1, ());
  }
  {
    // Move between points 3 and 4.
    auto const pos = (kTestGeometry[3] + kTestGeometry[4]) / 2;
    route.MoveIterator(GetGps(pos.x, pos.y));

    size_t const currentTurnIndex = 5;  // Turn with m_index == 4 is None.
    // nextTurn is absent.
    TEST(route.GetNextTurns(turnsDist), ());
    double const firstSegLenM = mercator::DistanceOnEarth(pos, kTestGeometry[currentTurnIndex]);
    TEST_EQUAL(turnsDist[0].m_turnItem, kTestTurns[currentTurnIndex - 1], ());
    TEST_ALMOST_EQUAL_ABS(turnsDist[0].m_distMeters, firstSegLenM, 0.1, ());
  }
}

//   0.0002          *--------*
//                   |        |
//                   |        |
//        Finish     |        |
//   0.0001  *----------------*
//                   |
//                   |
//                   |
//        0          * Start
//           0  0.0001    0.0002
//
UNIT_TEST(SelfIntersectedRouteMatchingTest)
{
  vector<m2::PointD> const kRouteGeometry = {{0.0001, 0.0},    {0.0001, 0.0},    {0.0001, 0.0002},
                                             {0.0002, 0.0002}, {0.0002, 0.0001}, {0.0, 0.0001}};
  double constexpr kRoundingErrorMeters = 0.001;

  Route route;
  route.SetGeometry(kRouteGeometry.begin(), kRouteGeometry.end());

  vector<RouteSegment> routeSegments;
  GetTestRouteSegments(kRouteGeometry, {}, {}, {}, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));

  auto const testMachedPos =
      [&](location::GpsInfo const & pos, location::GpsInfo const & expectedMatchingPos, size_t expectedIndexInRoute)
  {
    location::RouteMatchingInfo routeMatchingInfo;
    route.MoveIterator(pos);
    location::GpsInfo matchedPos = pos;
    route.MatchLocationToRoute(matchedPos, routeMatchingInfo);
    TEST_LESS(mercator::DistanceOnEarth(m2::PointD(matchedPos.m_latitude, matchedPos.m_longitude),
                                        m2::PointD(expectedMatchingPos.m_latitude, expectedMatchingPos.m_longitude)),
              kRoundingErrorMeters, ());
    TEST_EQUAL(max(size_t(1), routeMatchingInfo.GetIndexInRoute()), expectedIndexInRoute, ());
  };

  // Moving along the route from start point.
  location::GpsInfo const pos1(GetGps(0.0001, 0.0));
  testMachedPos(pos1, pos1, 1 /* expectedIndexInRoute */);
  location::GpsInfo const pos2(GetGps(0.0001, 0.00005));
  testMachedPos(pos2, pos2, 1 /* expectedIndexInRoute */);

  // Moving around the self intersection and checking that position is matched to the first segment of the route.
  location::GpsInfo const selfIntersectionPos(GetGps(0.0001, 0.0001));
  location::GpsInfo const pos3(GetGps(0.00005, 0.0001));
  testMachedPos(pos3, selfIntersectionPos, 1 /* expectedIndexInRoute */);
  location::GpsInfo const pos4(GetGps(0.00015, 0.0001));
  testMachedPos(pos4, selfIntersectionPos, 1 /* expectedIndexInRoute */);

  // Continue moving along the route.
  location::GpsInfo const pos5(GetGps(0.00011, 0.0002));
  testMachedPos(pos5, pos5, 2 /* expectedIndexInRoute */);
  location::GpsInfo const pos6(GetGps(0.0002, 0.00019));
  testMachedPos(pos6, pos6, 3 /* expectedIndexInRoute */);
  location::GpsInfo const pos7(GetGps(0.00019, 0.0001));
  testMachedPos(pos7, pos7, 4 /* expectedIndexInRoute */);

  // Moving around the self intersection and checking that position is matched to the last segment of the route.
  location::GpsInfo const pos8(GetGps(0.0001, 0.00005));
  testMachedPos(pos8, selfIntersectionPos, 4 /* expectedIndexInRoute */);
  location::GpsInfo const pos9(GetGps(0.0001, 0.00015));
  testMachedPos(pos9, selfIntersectionPos, 4 /* expectedIndexInRoute */);
}

// The car waits at (0.0002, 0.0): a link goes west to the road at (0.0, 0.0), then the route goes north.
UNIT_TEST(BearingBesideTheRoad)
{
  vector<m2::PointD> const geometry = {{0.0002, 0.0}, {0.0, 0.0}, {0.0, 0.01}, {0.01, 0.01}};
  vector<Segment> const segments = {{kFakeNumMwmId, 0, 0, true}, {0, 0, 1, true}, {0, 0, 2, true}};
  TEST(!segments[0].IsRealSegment(), ());

  Route route;
  route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  route.SetGeometry(geometry.begin(), geometry.end());
  vector<RouteSegment> routeSegments;
  RouteSegmentsFrom(segments, geometry, {}, {}, routeSegments);
  FillSegmentInfo({1.0, 2.0, 3.0}, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));

  auto const match = [&route](location::GpsInfo info)
  {
    location::RouteMatchingInfo matchingInfo;
    route.MoveIterator(info);
    TEST(!route.MatchLocationToRoute(info, matchingInfo), ("The position stays beside the road"));
    return info;
  };

  auto car = GetGps(0.0002, 0.0);
  TEST(!car.HasBearing(), ());
  auto const shown = match(car);
  TEST_ALMOST_EQUAL_ABS(shown.m_bearing, 0.0, 1e-3, ("Along the road, not along the link"));
  TEST_ALMOST_EQUAL_ABS(shown.m_longitude, car.m_longitude, 1e-9, ());

  car.m_bearing = 123.0;
  TEST_EQUAL(match(car).m_bearing, 123.0, ("A measured bearing is kept"));

  // Far from the route nothing is known.
  TEST(!match(GetGps(0.01, -0.01)).HasBearing(), ());
}

// The bearing shown for a car turns little by little around a corner, not at once on the vertex.
UNIT_TEST(BearingAroundACorner)
{
  double const meter = mercator::MetersToMercator(1.0);
  // 100 m to the north, then 100 m to the east, then back on the same street.
  vector<m2::PointD> const geometry = {
      {0.0, 0.0}, {0.0, 100.0 * meter}, {100.0 * meter, 100.0 * meter}, {50.0 * meter, 100.0 * meter}};
  Route route;
  route.SetRoutingSettings(GetRoutingSettings(VehicleType::Car));
  route.SetGeometry(geometry.begin(), geometry.end());
  vector<RouteSegment> routeSegments;
  RouteSegmentsFrom({{0, 0, 0, true}, {0, 0, 1, true}, {0, 0, 2, true}}, geometry, {}, {}, routeSegments);
  FillSegmentInfo({1.0, 2.0, 3.0}, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));

  auto const getBearing = [&](double xM, double yM, double speed = 5.0)
  {
    auto info = GetGps(xM * meter, yM * meter);
    info.m_speed = speed;
    location::RouteMatchingInfo matchingInfo;
    route.MoveIterator(info);
    TEST(route.MatchLocationToRoute(info, matchingInfo), ());
    return info.m_bearing;
  };

  double constexpr kEps = 0.1;
  TEST_ALMOST_EQUAL_ABS(getBearing(0.0, 0.0), 0.0, kEps, ("The start has nothing behind"));
  TEST_ALMOST_EQUAL_ABS(getBearing(0.0, 93.0), 0.0, kEps, ());
  double previous = 0.0;
  for (double y = 94.0; y < 100.0; y += 1.0)
  {
    double const bearing = getBearing(0.0, y);
    TEST_GREATER_OR_EQUAL(bearing, previous, (y));
    TEST_LESS(bearing - previous, 15.0, (y));
    previous = bearing;
  }
  TEST_ALMOST_EQUAL_ABS(getBearing(0.01, 100.0), 45.0, 1.0, ("Half of the turn on the corner"));
  TEST_ALMOST_EQUAL_ABS(getBearing(7.0, 100.0), 90.0, kEps, ());
  TEST_GREATER(getBearing(7.0, 100.0, 30.0 /* speed */), 65.0, ("A fast car turns on a longer way"));
  TEST_LESS(getBearing(7.0, 100.0, 30.0 /* speed */), 80.0, ());
  // The exact end of a U-turn, where the two halves are on the same line.
  TEST(math::is_finite(getBearing(100.0, 100.0)), ());
}

UNIT_TEST(RouteNameTest)
{
  Route route;

  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
  vector<RouteSegment> routeSegments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, kTestNames, {}, routeSegments);
  route.SetRouteSegments(std::move(routeSegments));

  RouteSegment::RoadNameInfo roadNameInfo;
  route.GetCurrentStreetName(roadNameInfo);
  TEST_EQUAL(roadNameInfo.m_name, "Street0", (roadNameInfo.m_name));

  route.GetClosestStreetNameAfterIdx(1, roadNameInfo);
  TEST_EQUAL(roadNameInfo.m_name, "Street1", (roadNameInfo.m_name));

  route.GetClosestStreetNameAfterIdx(2, roadNameInfo);
  TEST_EQUAL(roadNameInfo.m_name, "Street2", (roadNameInfo.m_name));

  route.GetClosestStreetNameAfterIdx(3, roadNameInfo);
  TEST_EQUAL(roadNameInfo.m_name, "Street3", (roadNameInfo.m_name));

  route.GetClosestStreetNameAfterIdx(4, roadNameInfo);
  TEST_EQUAL(roadNameInfo.m_name, "Street3", (roadNameInfo.m_name));

  location::GpsInfo const pos(GetGps(1.0, 2.0));
  route.MoveIterator(pos);
  route.GetCurrentStreetName(roadNameInfo);
  TEST_EQUAL(roadNameInfo.m_name, "Street2", (roadNameInfo.m_name));
}

UNIT_TEST(Volt_MotorwayIsShownByItsNumber)
{
  RouteSegment::RoadNameInfo motorway("Gourhent");
  motorway.m_ref = "A 39";
  motorway.m_isNumberedMotorway = true;
  auto tail = motorway;
  tail.ClearUselessStringsForTailSegments();
  RouteSegment::RoadNameInfo link;
  link.m_isLink = true;
  RouteSegment::RoadNameInfo street("Rue");
  street.m_ref = "D 905";

  Route route;
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
  vector<RouteSegment> segments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, {street, link, motorway, tail, street}, {}, segments);
  // The name still tells whether the road goes on.
  TEST_EQUAL(segments[3].GetRoadNameInfo().m_name, "Gourhent", ());
  route.SetRouteSegments(std::move(segments));

  auto const at = [&route](size_t i)
  {
    RouteSegment::RoadNameInfo info;
    route.GetClosestStreetNameAfterIdx(i, info);
    return info;
  };
  TEST_EQUAL(at(0).m_name, "Rue", ());
  TEST_EQUAL(at(1).m_name, "", ());
  TEST_EQUAL(at(1).m_destination_ref, "A 39", ());
  for (size_t const i : {2, 3})
  {
    TEST_EQUAL(at(i).m_name, "", ());
    TEST_EQUAL(at(i).m_ref, "A 39", ());
  }
  TEST_EQUAL(at(4).m_name, "Rue", ());
}

UNIT_TEST(Volt_RoadNumberIsShownOnce)
{
  // The number is the name too, written otherwise.
  RouteSegment::RoadNameInfo road("N\u00A01012");
  road.m_ref = "N 1012";
  // The number twice, a name that only holds it.
  RouteSegment::RoadNameInfo twice("Rocade N 1012");
  twice.m_ref = "N 1012;N 12;N1012";
  // An exit towards its own number, then towards a town.
  RouteSegment::RoadNameInfo exit;
  exit.m_isLink = true;
  exit.m_destination_ref = "N 1012;N 1012";
  exit.m_destination = "N 1012";
  auto toTown = exit;
  toTown.m_destination = "Rennes";
  RouteSegment::RoadNameInfo unnumbered("N 1012");

  Route route;
  route.SetGeometry(kTestGeometry.begin(), kTestGeometry.end());
  vector<RouteSegment> segments;
  GetTestRouteSegments(kTestGeometry, kTestTurns, {road, twice, exit, toTown, unnumbered}, {}, segments);
  route.SetRouteSegments(std::move(segments));

  auto const at = [&route](size_t i)
  {
    RouteSegment::RoadNameInfo info;
    route.GetClosestStreetNameAfterIdx(i, info);
    return info;
  };
  TEST_EQUAL(at(0).m_ref, "N 1012", ());
  TEST_EQUAL(at(0).m_name, "", ());
  TEST_EQUAL(at(1).m_ref, "N 1012;N 12", ());
  TEST_EQUAL(at(1).m_name, "Rocade N 1012", ());
  TEST_EQUAL(at(2).m_destination_ref, "N 1012", ());
  TEST_EQUAL(at(2).m_destination, "", ());
  TEST_EQUAL(at(2).m_name, "", ());
  TEST_EQUAL(at(3).m_destination_ref, "N 1012", ());
  TEST_EQUAL(at(3).m_destination, "Rennes", ());
  TEST_EQUAL(at(4).m_name, "N 1012", ());
}

// Builds a Route whose junctions sit at the given path points along the equator. |path[0]| must
// equal |path[1]| per FillSegmentInfo's convention (segment 0 carries dist=0). One Segment per
// (path.size()-1).
Route MakeRoute(vector<m2::PointD> const & path, vector<Segment> const & segments)
{
  CHECK_EQUAL(path.size(), segments.size() + 1, ());
  Route r;
  vector<RouteSegment> segs;
  RouteSegmentsFrom(segments, path, {}, {}, segs);
  FillSegmentInfo(vector<double>(segments.size(), 0.0), segs);
  r.SetRouteSegments(std::move(segs));
  r.SetSubroutes(vector<Route::SubrouteAttrs>{Route::SubrouteAttrs(
      geometry::PointWithAltitude(path.front(), geometry::kDefaultAltitudeMeters),
      geometry::PointWithAltitude(path.back(), geometry::kDefaultAltitudeMeters), 0, segments.size())});
  return r;
}

UNIT_TEST(RouteBase_PromoteWithLeadingEmptySubroute)
{
  m2::PointD const oldStart = {0, 0};
  m2::PointD const routeStart = {0.01, 0};
  m2::PointD const checkpoint = {0.011, 0};
  m2::PointD const finish = {0.012, 0};
  vector<m2::PointD> const path = {routeStart, routeStart, checkpoint, checkpoint, finish};
  vector<Segment> segments;
  for (uint32_t i = 0; i < path.size() - 1; ++i)
    segments.emplace_back(0, 0, i, true);

  auto source = MakeRoute(path, segments);
  auto const withAltitude = [](m2::PointD const & point)
  { return geometry::PointWithAltitude(point, geometry::kDefaultAltitudeMeters); };
  // Rebuilds retain passed checkpoints as empty subroutes. Advancing once more changes currentIdx
  // without removing the earlier route segments, so neither front() nor currentIdx is the geometry origin.
  source.SetSubroutes(
      vector<Route::SubrouteAttrs>{{withAltitude(oldStart), withAltitude(routeStart), 0, 0},
                                   {withAltitude(routeStart), withAltitude(checkpoint), 0, 2},
                                   {withAltitude(checkpoint), withAltitude(finish), 2, segments.size()}},
      2);

  Route route(static_cast<RouteBase const &>(source));
  TEST_EQUAL(route.GetCurrentSubrouteIdx(), 2, ());
  TEST(route.IsSubroutePassed(0), ());
  TEST(route.MoveIterator(GetGps(checkpoint.x, checkpoint.y)), ());
  TEST(!route.IsSubroutePassed(2), ());
  TEST_EQUAL(route.GetPoly().GetPoints(), path, (route.GetPoly().GetPoints()));

  vector<m2::PointD> points;
  source.ForEachPoint([&points](geometry::PointWithAltitude const & point) { points.push_back(point.GetPoint()); });
  TEST_EQUAL(points, path, (points));
  auto const midpoint = source.GetMidpoint(0, 0);
  TEST_EQUAL(midpoint, routeStart, (midpoint));
}

// 10 unit-length segments along the equator with junctions at (0..9, 0). The first FillSegmentInfo
// segment carries dist=0 (the path convention duplicates path[0]==path[1]) so the total geodesic
// length is 9 deg of longitude. The midpoint by distance lands at the (4.5, 0) interpolation
// between junctions (4, 0) and (5, 0).
UNIT_TEST(RouteBase_GetMidpoint_Whole)
{
  vector<m2::PointD> path = {{0, 0}, {0, 0}, {1, 0}, {2, 0}, {3, 0}, {4, 0}, {5, 0}, {6, 0}, {7, 0}, {8, 0}, {9, 0}};
  vector<Segment> segs;
  for (uint32_t i = 0; i < 10; ++i)
    segs.emplace_back(0, 0, i, true);

  auto const route = MakeRoute(path, segs);
  auto const mid = route.GetMidpoint();
  TEST_ALMOST_EQUAL_ABS(mid.x, 4.5, 1e-6, (mid));
  TEST_ALMOST_EQUAL_ABS(mid.y, 0.0, 1e-6, (mid));
}

// Subrange [3, 6] covers segments whose junctions span x = 3..6 (with the run start at segment 3's
// "previous junction" = (2, 0)). Midpoint by distance falls at (4, 0).
UNIT_TEST(RouteBase_GetMidpoint_Subrange)
{
  vector<m2::PointD> path = {{0, 0}, {0, 0}, {1, 0}, {2, 0}, {3, 0}, {4, 0}, {5, 0}, {6, 0}, {7, 0}, {8, 0}, {9, 0}};
  vector<Segment> segs;
  for (uint32_t i = 0; i < 10; ++i)
    segs.emplace_back(0, 0, i, true);

  auto const route = MakeRoute(path, segs);
  auto const mid = route.GetMidpoint(3, 6);
  TEST_ALMOST_EQUAL_ABS(mid.x, 4.0, 1e-6, (mid));
  TEST_ALMOST_EQUAL_ABS(mid.y, 0.0, 1e-6, (mid));
}

// Same featureId set on both sides → every segment matches → no divergence → nullopt.
UNIT_TEST(RouteBase_FindMaxDiffMidpoint_NoDiff)
{
  vector<m2::PointD> path = {{0, 0}, {0, 0}, {1, 0}, {2, 0}, {3, 0}, {4, 0}};
  vector<Segment> segs;
  for (uint32_t i = 0; i < 5; ++i)
    segs.emplace_back(0, 0, i, true);

  auto const route = MakeRoute(path, segs);
  TEST(!route.FindMaxDiffMidpoint(route.GetRouteSegments()).has_value(), ());
}

// 30-segment route; only segment 15 diverges → ~1/29 ≈ 3.4% of total length, below the 5% gate
// that FindMaxDiffMidpoint applies. The single diverging segment is real (not fake), so the
// rejection is purely on the threshold.
UNIT_TEST(RouteBase_FindMaxDiffMidpoint_BelowThreshold)
{
  size_t constexpr kN = 30;
  vector<m2::PointD> path;
  path.reserve(kN + 1);
  path.push_back({0, 0});
  for (size_t i = 0; i < kN; ++i)
    path.push_back({static_cast<double>(i), 0});
  vector<Segment> originSegs;
  vector<Segment> altSegs;
  for (uint32_t i = 0; i < kN; ++i)
  {
    originSegs.emplace_back(0, 0, i, true);
    altSegs.emplace_back(0, i == kN / 2 ? 1 : 0, i, true);
  }
  auto const altRoute = MakeRoute(path, altSegs);
  auto const originRoute = MakeRoute(path, originSegs);

  TEST(!altRoute.FindMaxDiffMidpoint(originRoute.GetRouteSegments()).has_value(), ());
}

// 10 segments; segments [3..6] (4 of them) carry featureId 1 instead of 0. Diff fraction = 4/9 ≈
// 44%, well above the 5% gate. The single diff run is [3, 6], whose midpoint by distance lands at
// x = 4 (start dist = seg[2].dist = 2, end dist = seg[6].dist = 6, mid = 4).
UNIT_TEST(RouteBase_FindMaxDiffMidpoint_AboveThreshold)
{
  vector<m2::PointD> path = {{0, 0}, {0, 0}, {1, 0}, {2, 0}, {3, 0}, {4, 0}, {5, 0}, {6, 0}, {7, 0}, {8, 0}, {9, 0}};
  vector<Segment> originSegs;
  vector<Segment> altSegs;
  for (uint32_t i = 0; i < 10; ++i)
  {
    originSegs.emplace_back(0, 0, i, true);
    altSegs.emplace_back(0, (i >= 3 && i <= 6) ? 1 : 0, i, true);
  }
  auto const altRoute = MakeRoute(path, altSegs);
  auto const originRoute = MakeRoute(path, originSegs);

  auto const mid = altRoute.FindMaxDiffMidpoint(originRoute.GetRouteSegments());
  TEST(mid.has_value(), ());
  TEST_ALMOST_EQUAL_ABS(mid->x, 4.0, 1e-6, (*mid));
  TEST_ALMOST_EQUAL_ABS(mid->y, 0.0, 1e-6, (*mid));
}
}  // namespace route_tests
