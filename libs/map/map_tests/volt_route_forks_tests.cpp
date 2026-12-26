#include "testing/testing.hpp"

#include "map/volt_route_forks.hpp"

#include "routing/route.hpp"
#include "routing/segment.hpp"
#include "routing/turns.hpp"

#include <utility>
#include <vector>

namespace volt_route_forks_tests
{
using routing::RouteSegment;
using routing::turns::CarDirection;

m2::PointD const kStart(0.0, 0.0);

// Each point of the route with the maneuver there.
std::vector<RouteSegment> MakeSegments(std::vector<std::pair<m2::PointD, CarDirection>> const & points)
{
  std::vector<RouteSegment> segments;
  double distance = 0.0;
  auto prev = kStart;
  for (auto const & [point, direction] : points)
  {
    routing::turns::TurnItem turn;
    turn.m_turn = direction;
    segments.emplace_back(routing::Segment(0, 0, 0, true), turn, geometry::PointWithAltitude(point, 0),
                          RouteSegment::RoadNameInfo());
    distance += point.Length(prev);
    segments.back().SetDistancesAndTime(0.0, distance, 0.0);
    prev = point;
  }
  return segments;
}

UNIT_TEST(VoltRouteForks_ExitsAndForksAtSmallAngle)
{
  auto const forks = volt::GetRouteForks(MakeSegments({{{0.01, 0.0}, CarDirection::ExitHighwayToRight},
                                                       {{0.02, -0.0005}, CarDirection::None},
                                                       {{0.03, -0.0005}, CarDirection::TurnSlightLeft},
                                                       {{0.04, 0.0}, CarDirection::ReachedYourDestination}}),
                                         kStart, 0.0);
  TEST_EQUAL(forks.size(), 2, ());
  TEST(!forks[0].m_toLeft, ());
  TEST_ALMOST_EQUAL_ABS(forks[0].m_distance, 0.01, 1.0E-9, ());
  TEST_EQUAL(forks[0].m_position, m2::PointD(0.01, 0.0), ());
  TEST(forks[1].m_toLeft, ());
  TEST_LESS(forks[0].m_distance, forks[1].m_distance, ());
}

UNIT_TEST(VoltRouteForks_SeenTurnsAreNotMarked)
{
  TEST(volt::GetRouteForks({}, kStart, 0.0).empty(), ());
  for (auto const direction : {CarDirection::None, CarDirection::GoStraight, CarDirection::TurnRight,
                               CarDirection::EnterRoundAbout, CarDirection::LeaveRoundAbout, CarDirection::UTurnLeft})
  {
    TEST(volt::GetRouteForks(MakeSegments({{{0.01, 0.0}, direction}, {{0.02, 0.001}, CarDirection::None}}), kStart, 0.0)
             .empty(),
         (direction));
  }
  // 45 degrees.
  TEST(volt::GetRouteForks(
           MakeSegments({{{0.01, 0.0}, CarDirection::TurnSlightLeft}, {{0.02, 0.01}, CarDirection::None}}), kStart, 0.0)
           .empty(),
       ());
}

UNIT_TEST(VoltRouteForks_NextManeuver)
{
  auto const get = [](double toNext, CarDirection next)
  {
    return volt::GetRouteForks(MakeSegments({{{0.01, 0.0}, CarDirection::TurnSlightLeft},
                                             {{0.01 + toNext, 0.0}, next},
                                             {{0.05, 0.0}, CarDirection::ReachedYourDestination}}),
                               kStart, 0.0);
  };
  TEST(get(0.0005, CarDirection::EnterRoundAbout).empty(), ("The roundabout is just after"));
  TEST_EQUAL(get(0.0005, CarDirection::GoStraight).size(), 1, ());

  auto const forks = get(0.002, CarDirection::TurnRight);
  TEST_EQUAL(forks.size(), 1, ());
  TEST_ALMOST_EQUAL_ABS(forks[0].m_returnLength, 0.002, 1.0E-9, ("Back on the axis at the turn"));
  TEST_LESS(get(0.02, CarDirection::TurnRight)[0].m_returnLength, 0.003, ());
}

UNIT_TEST(VoltRouteForks_DistanceInTheSubroute)
{
  auto const forks = volt::GetRouteForks(MakeSegments({{{0.03, 0.0}, CarDirection::None},
                                                       {{0.04, 0.0}, CarDirection::ExitHighwayToLeft},
                                                       {{0.05, 0.0002}, CarDirection::ReachedYourDestination}}),
                                         kStart, 0.03 /* baseDistance */);
  TEST_EQUAL(forks.size(), 1, ());
  TEST_ALMOST_EQUAL_ABS(forks[0].m_distance, 0.01, 1.0E-9, ());
}
}  // namespace volt_route_forks_tests
