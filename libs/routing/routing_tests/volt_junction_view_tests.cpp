#include "testing/testing.hpp"

#include "routing/volt_junction_view.hpp"

#include "geometry/mercator.hpp"

#include <algorithm>
#include <vector>

namespace volt_junction_view_tests
{
using namespace routing::volt;
using ftypes::HighwayClass;
using Junction = JunctionSource::Junction;

/// Meters around a point of the plane, x to the east and y to the north.
Junction At(double x, double y)
{
  return Junction(mercator::GetSmPoint(mercator::FromLatLon(50.0, 3.0), x, y), 0 /* altitude */);
}

/// One-way roads given by their points.
class TestSource : public JunctionSource
{
public:
  void Add(std::vector<Junction> const & points, Road const & road)
  {
    m_roads.push_back(road);
    FeatureID const id({}, static_cast<uint32_t>(m_roads.size() - 1));
    for (size_t i = 1; i < points.size(); ++i)
      m_edges.push_back({id, static_cast<uint32_t>(i - 1), true, points[i - 1], points[i]});
  }

  /// Like IndexRoadGraph, which stops the app when it is asked about a junction that is not on the route.
  std::vector<Edge> GetOutgoing(Junction const & junction) const override
  {
    CheckInside(junction);
    return Find([&](Edge const & e) { return Same(e.m_start, junction); });
  }

  std::vector<Edge> GetIngoing(Junction const & junction) const override
  {
    CheckInside(junction);
    return Find([&](Edge const & e) { return Same(e.m_end, junction); });
  }

  std::vector<Edge> GetNext(Edge const & edge, bool outgoing) const override
  {
    return Find([&](Edge const & e) { return outgoing ? Same(e.m_start, edge.m_end) : Same(e.m_end, edge.m_start); });
  }

  JunctionViewPtr Build(std::vector<Junction> const & path, size_t index)
  {
    m_path = path;
    return BuildJunctionView(path, index, *this);
  }

  Road GetRoad(Edge const & edge) const override { return m_roads[edge.m_feature.m_index]; }

private:
  void CheckInside(Junction const & junction) const
  {
    bool const inside = m_path.size() > 2 && std::any_of(m_path.begin() + 1, m_path.end() - 1,
                                                         [&](Junction const & j) { return Same(j, junction); });
    TEST(inside, (junction));
  }

  static bool Same(Junction const & a, Junction const & b)
  {
    return a.GetPoint().EqualDxDy(b.GetPoint(), mercator::kPointEqualityEps);
  }

  template <typename Fn>
  std::vector<Edge> Find(Fn && fn) const
  {
    std::vector<Edge> res;
    for (auto const & e : m_edges)
      if (fn(e))
        res.push_back(e);
    return res;
  }

  std::vector<Junction> m_path;
  std::vector<Road> m_roads;
  std::vector<Edge> m_edges;
};

JunctionSource::Road Motorway(uint8_t lanes = 0)
{
  JunctionSource::Road road;
  road.m_class = HighwayClass::Trunk;
  road.m_lanes = lanes;
  road.m_ref = "A 1";
  return road;
}

JunctionSource::Road Link(std::string const & destination = {})
{
  JunctionSource::Road road;
  road.m_class = HighwayClass::Trunk;
  road.m_isLink = true;
  road.m_destination = destination;
  return road;
}

std::vector<Junction> const kBefore = {At(0, -400), At(0, -200), At(0, -100), At(0, 0)};
std::vector<Junction> const kAhead = {At(0, 0), At(0, 100), At(0, 300)};
std::vector<Junction> const kExit = {At(0, 0), At(8, 50), At(40, 120), At(150, 200)};

std::vector<Junction> Join(std::vector<Junction> a, std::vector<Junction> const & b)
{
  a.insert(a.end(), b.begin() + 1, b.end());
  return a;
}

UNIT_TEST(JunctionView_ExitToTheRight)
{
  TestSource source;
  source.Add(kBefore, Motorway(4));
  source.Add(kAhead, Motorway());
  source.Add(kExit, Link("Bruxelles; Gand"));

  auto const view = source.Build(Join(kBefore, kExit), 3);
  TEST(view, ());
  TEST_EQUAL(view->m_side, ForkSide::Right, ());
  TEST(view->m_route.m_isLink, ());
  TEST_EQUAL(view->m_route.m_destination, "Bruxelles; Gand", ());

  // The frame: fork at the origin, the road behind it on the negative y axis, x to the right.
  auto const & route = view->m_route.m_points;
  TEST_ALMOST_EQUAL_ABS(route[view->m_forkIndex], m2::PointF(0, 0), 0.1f, ());
  TEST_ALMOST_EQUAL_ABS(route.front(), m2::PointF(0, -400), 1.0f, ());
  TEST_ALMOST_EQUAL_ABS(route[view->m_forkIndex + 1], m2::PointF(8, 50), 0.5f, ());

  TEST_EQUAL(view->m_others.size(), 1, ());
  TEST(!view->m_others[0].m_joins, ());
  TEST_EQUAL(view->m_others[0].m_ref, "A 1", ());
  TEST_ALMOST_EQUAL_ABS(view->m_others[0].m_points.back(), m2::PointF(0, 220), 1.0f, ());
}

UNIT_TEST(JunctionView_CountedLanes)
{
  auto before = Motorway();
  before.m_lanesCount = 3;
  auto ahead = Motorway();
  ahead.m_lanesCount = 2;
  auto exit = Link();
  exit.m_lanes = 2;
  exit.m_lanesCount = 1;

  TestSource source;
  source.Add(kBefore, before);
  source.Add(kAhead, ahead);
  source.Add(kExit, exit);

  auto const view = source.Build(Join(kBefore, kExit), 3);
  TEST(view, ());
  TEST_EQUAL(view->m_lanesBefore, 3, ());
  // The count of the map wins over the painted arrows.
  TEST_EQUAL(view->m_route.m_lanes, 1, ());
  TEST_EQUAL(view->m_others.size(), 1, ());
  TEST_EQUAL(view->m_others[0].m_lanes, 2, ());
  TEST_ALMOST_EQUAL_ABS(view->m_lanesSinceM, 400.0f, 1.0f, ());
}

UNIT_TEST(JunctionView_LanesOnlyWhereTheRoadHasThem)
{
  auto const since = [](JunctionSource::Road const & far, JunctionSource::Road const & near)
  {
    TestSource source;
    source.Add({kBefore[0], kBefore[1], kBefore[2]}, far);
    source.Add({kBefore[2], kBefore[3]}, near);
    source.Add(kAhead, Motorway());
    source.Add(kExit, Link());
    auto const view = source.Build(Join(kBefore, kExit), 3);
    TEST(view, ());
    return view->m_lanesSinceM;
  };
  auto const counted = [](uint8_t count, uint8_t arrows = 0)
  {
    auto road = Motorway(arrows);
    road.m_lanesCount = count;
    return road;
  };
  // The lane of the exit opens 100 m before it.
  TEST_ALMOST_EQUAL_ABS(since(counted(3), counted(4)), 100.0f, 1.0f, ());
  // Nothing is known further back.
  TEST_ALMOST_EQUAL_ABS(since(counted(0), counted(4)), 100.0f, 1.0f, ());
  TEST_ALMOST_EQUAL_ABS(since(counted(4), counted(4)), 400.0f, 1.0f, ());
  // Arrows count the lanes too.
  TEST_ALMOST_EQUAL_ABS(since(counted(4), counted(0, 4)), 400.0f, 1.0f, ());
  TEST_ALMOST_EQUAL_ABS(since(counted(0), counted(0, 4)), 100.0f, 1.0f, ());
  TEST_EQUAL(since(counted(3), counted(0)), 0.0f, ());
}

UNIT_TEST(JunctionView_RouteThatStaysOnTheMotorwayIsOnTheLeft)
{
  TestSource source;
  source.Add(kBefore, Motorway());
  source.Add(kAhead, Motorway());
  source.Add(kExit, Link());
  auto const view = source.Build(Join(kBefore, kAhead), 3);
  TEST(view, ());
  TEST_EQUAL(view->m_side, ForkSide::Left, ());
  TEST(!view->m_route.m_isLink, ());
}

UNIT_TEST(JunctionView_TheFrameTurnsWithTheRoad)
{
  // The same exit, driven to the east: the ramp to the south is still on the right.
  TestSource source;
  std::vector<Junction> const before = {At(-300, 0), At(-100, 0), At(0, 0)};
  std::vector<Junction> const exit = {At(0, 0), At(50, -8), At(120, -40)};
  source.Add(before, Motorway());
  source.Add({At(0, 0), At(100, 0), At(300, 0)}, Motorway());
  source.Add(exit, Link());
  auto const view = source.Build(Join(before, exit), 2);
  TEST(view, ());
  TEST_EQUAL(view->m_side, ForkSide::Right, ());
  TEST_ALMOST_EQUAL_ABS(view->m_route.m_points[view->m_forkIndex + 1], m2::PointF(8, 50), 0.5f, ());
}

UNIT_TEST(JunctionView_TheExitJustBeforeAndTheRoadThatJoinsAreShown)
{
  TestSource source;
  source.Add(kBefore, Motorway());
  source.Add(kAhead, Motorway());
  source.Add(kExit, Link("Centre"));
  source.Add({At(0, -100), At(10, -40), At(60, 0)}, Link("Gare"));
  source.Add({At(90, -20), At(60, 40), At(40, 120)}, Link("Port"));
  auto const view = source.Build(Join(kBefore, kExit), 3);
  TEST(view, ());
  TEST_EQUAL(view->m_others.size(), 3, ());
  TEST_EQUAL(view->m_others[0].m_destination, "Gare", ());
  TEST(!view->m_others[0].m_joins, ());
  TEST_EQUAL(view->m_others[2].m_destination, "Port", ());
  TEST(view->m_others[2].m_joins, ());
  // Driving direction: a road that joins ends on the route.
  TEST_ALMOST_EQUAL_ABS(view->m_others[2].m_points.back(), m2::PointF(40, 120), 0.5f, ());
}

UNIT_TEST(JunctionView_NoViewWhenItIsNotAForkOfAFastRoad)
{
  auto const path = Join(kBefore, kExit);
  {
    // A town street.
    TestSource source;
    JunctionSource::Road street;
    street.m_class = HighwayClass::Tertiary;
    source.Add(kBefore, street);
    source.Add(kAhead, street);
    source.Add(kExit, street);
    TEST(!source.Build(path, 3), ());
  }
  {
    // A single road that bends.
    TestSource source;
    source.Add(kBefore, Motorway());
    source.Add(kExit, Motorway());
    TEST(!source.Build(path, 3), ());
  }
  {
    // The other road crosses.
    TestSource source;
    source.Add(kBefore, Link());
    source.Add(kExit, Link());
    source.Add({At(0, 0), At(-100, 0)}, Motorway());
    TEST(!source.Build(path, 3), ());
  }
  {
    // A parking entrance is not a branch.
    TestSource source;
    JunctionSource::Road service;
    service.m_class = HighwayClass::Service;
    source.Add(kBefore, Motorway());
    source.Add(kAhead, service);
    source.Add(kExit, Motorway());
    TEST(!source.Build(path, 3), ());
  }
  {
    // Three branches with the route in the middle: no clear side.
    TestSource source;
    source.Add(kBefore, Motorway());
    source.Add(kAhead, Motorway());
    source.Add(kExit, Link());
    source.Add({At(0, 0), At(20, 50), At(60, 100)}, Link());
    TEST(!source.Build(path, 3), ());
  }
  // The ends of the route.
  TestSource source;
  source.Add(kBefore, Motorway());
  source.Add(kAhead, Motorway());
  source.Add(kExit, Link());
  TEST(!source.Build(path, 0), ());
  TEST(!source.Build(path, path.size() - 1), ());
}
}  // namespace volt_junction_view_tests
