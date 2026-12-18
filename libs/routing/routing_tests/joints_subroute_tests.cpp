#include "testing/testing.hpp"

#include "generator/generator_tests_support/routing_helpers.hpp"

#include "traffic/traffic_cache.hpp"

#include "routing/routing_tests/index_graph_tools.hpp"

#include "routing/base/astar_algorithm.hpp"
#include "routing/index_graph_starter_joints.hpp"
#include "routing/joint_segment.hpp"
#include "routing/routing_helpers.hpp"

#include <memory>
#include <vector>

namespace joints_subroute_tests
{
using namespace routing;
using namespace routing_test;
using namespace std;

// Calculates a sub-route between two real segments, as a leap of the cross-mwm routing does
// (IndexRouter::RoutesCalculator::Calc and ProcessJoints).
vector<Segment> CalcSubroute(IndexGraphStarter & starter, Segment const & from, Segment const & to)
{
  using JointsStarter = IndexGraphStarterJoints<IndexGraphStarter>;
  using JointsAlgorithm = AStarAlgorithm<JointSegment, JointEdge, RouteWeight>;

  starter.GetGraph().SetMode(WorldGraphMode::JointSingleMwm);
  JointsStarter jointsStarter(starter, from, to);
  JointsAlgorithm::ParamsForTests<AStarLengthChecker> params(
      jointsStarter, jointsStarter.GetStartJoint(), jointsStarter.GetFinishJoint(), AStarLengthChecker(starter));
  RoutingResult<JointSegment, RouteWeight> result;
  TEST_EQUAL(JointsAlgorithm().FindPathBidirectional(params, result), JointsAlgorithm::Result::OK, (from, to));

  vector<Segment> route;
  for (auto const & joint : result.m_path)
    for (auto const & segment : jointsStarter.ReconstructJoint(joint))
      if (route.empty() || route.back() != segment)
        route.push_back(segment);
  return route;
}

// F0 runs 0 -> 3 with no joint at its inner points, F1 continues it:
//   *--s0--*--s1--*--s2--*--F1--*
UNIT_CLASS_TEST(RestrictionTest, JointsSubroute_KeepsRealFinishSegment)
{
  auto loader = make_unique<TestGeometryLoader>();
  loader->AddRoad(0, true /* oneWay */, 50.0, RoadGeometry::Points({{0, 0}, {0.001, 0}, {0.002, 0}, {0.003, 0}}));
  loader->AddRoad(1, true /* oneWay */, 50.0, RoadGeometry::Points({{0.003, 0}, {0.004, 0}}));
  loader->SetHighwayType(0, HighwayType::HighwayResidential);
  loader->SetHighwayType(1, HighwayType::HighwayResidential);
  traffic::TrafficCache const trafficCache;
  Init(BuildWorldGraph(std::move(loader), CreateEstimatorForCar(trafficCache),
                       {MakeJoint({{0, 0}}), MakeJoint({{0, 3}, {1, 0}}), MakeJoint({{1, 1}})}));
  SetStarter(MakeFakeEnding(0, 0, {0.0005, 0}, *m_graph), MakeFakeEnding(1, 0, {0.0035, 0}, *m_graph));

  auto const seg = [](uint32_t feature, uint32_t idx) { return Segment(kTestNumMwmId, feature, idx, true); };

  // Adjacent segments: the finish is reached before any joint. It was dropped, so the next leap,
  // which skips its first segment (the twin of this finish), left a hole in the route
  // (CHECK in DirectionsEngine::FillPathSegmentsAndAdjacentEdgesMap).
  TEST_EQUAL(CalcSubroute(*m_starter, seg(0, 0), seg(0, 1)), vector<Segment>({seg(0, 0), seg(0, 1)}), ());
  TEST_EQUAL(CalcSubroute(*m_starter, seg(0, 0), seg(0, 2)), vector<Segment>({seg(0, 0), seg(0, 1), seg(0, 2)}),
             ());
  // Through a joint.
  TEST_EQUAL(CalcSubroute(*m_starter, seg(0, 1), seg(1, 0)), vector<Segment>({seg(0, 1), seg(0, 2), seg(1, 0)}),
             ());
}
}  // namespace joints_subroute_tests
