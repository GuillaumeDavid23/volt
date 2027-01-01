#include "routing/directions_engine.hpp"

#include "routing/data_source.hpp"
#include "routing/fake_feature_ids.hpp"
#include "routing/lanes/lanes_parser.hpp"
#include "routing/routing_helpers.hpp"
#include "routing/turns.hpp"

#include "indexer/ftypes_matcher.hpp"
#include "indexer/volt_tags.hpp"

#include <algorithm>

namespace routing
{
using namespace ftypes;
using namespace routing::turns;

namespace
{
bool IsFakeFeature(uint32_t featureId)
{
  return FakeFeatureIds::IsGuidesFeature(featureId) || FakeFeatureIds::IsTransitFeature(featureId);
}

feature::Metadata::EType GetLanesMetadataTag(FeatureType & ft, bool isForward)
{
  auto directionTag =
      isForward ? feature::Metadata::FMD_TURN_LANES_FORWARD : feature::Metadata::FMD_TURN_LANES_BACKWARD;
  if (ft.HasMetadata(directionTag))
    return directionTag;
  return feature::Metadata::FMD_TURN_LANES;
}

void LoadLanes(LoadedPathSegment & pathSegment, FeatureType & ft, bool isForward)
{
  auto tag = GetLanesMetadataTag(ft, isForward);
  pathSegment.m_lanes = lanes::ParseLanes(ft.GetMetadata(tag));
}

class IsMotorwayChecker : public BaseCheckerEx
{
  IsMotorwayChecker() : BaseCheckerEx({{"highway", "motorway"}}) {}

public:
  DECLARE_CHECKER_INSTANCE(IsMotorwayChecker);
};
}  // namespace

DirectionsEngine::DirectionsEngine(MwmDataSource & dataSource, std::shared_ptr<NumMwmIds> numMwmIds)
  : m_dataSource(dataSource)
  , m_numMwmIds(numMwmIds)
  , m_linkChecker(IsLinkChecker::Instance())
  , m_roundAboutChecker(IsRoundAboutChecker::Instance())
  , m_onewayChecker(IsOneWayChecker::Instance())
{
  CHECK(m_numMwmIds, ());
}

void DirectionsEngine::Clear()
{
  m_adjacentEdges.clear();
  m_pathSegments.clear();
}

std::unique_ptr<FeatureType> DirectionsEngine::GetFeature(FeatureID const & featureId)
{
  if (IsFakeFeature(featureId.m_index))
    return nullptr;
  return m_dataSource.GetFeature(featureId);
}

void DirectionsEngine::LoadPathAttributes(FeatureID const & featureId, LoadedPathSegment & pathSegment, bool isForward)
{
  if (!featureId.IsValid())
    return;

  auto ft = GetFeature(featureId);
  if (!ft)
    return;

  feature::TypesHolder types(*ft);

  LoadLanes(pathSegment, *ft, isForward);

  pathSegment.m_highwayClass = GetHighwayClass(types);
  ASSERT(pathSegment.m_highwayClass != HighwayClass::Undefined, (featureId));

  pathSegment.m_isLink = m_linkChecker(types);
  pathSegment.m_onRoundabout = m_roundAboutChecker(types);
  pathSegment.m_isOneWay = m_onewayChecker(types);

  pathSegment.m_roadNameInfo.m_mwmId = ft->GetID();
  pathSegment.m_roadNameInfo.m_isLink = pathSegment.m_isLink;
  pathSegment.m_roadNameInfo.m_junction_ref = ft->GetMetadata(feature::Metadata::FMD_JUNCTION_REF);
  pathSegment.m_roadNameInfo.m_destination_ref = ft->GetMetadata(feature::Metadata::FMD_DESTINATION_REF);
  pathSegment.m_roadNameInfo.m_destination = FormatVoltDestination(ft->GetMetadata(feature::Metadata::FMD_DESTINATION));
  /// @todo Should make some better parsing here (@see further use in GetFullRoadName).
  pathSegment.m_roadNameInfo.m_ref = ft->GetRef();
  pathSegment.m_roadNameInfo.m_name = ft->GetDefaultName();
  pathSegment.m_roadNameInfo.m_isNumberedMotorway =
      !pathSegment.m_roadNameInfo.m_ref.empty() && IsMotorwayChecker::Instance()(types);
}

void DirectionsEngine::GetSegmentRangeAndAdjacentEdges(IRoadGraph::EdgeListT const & outgoingEdges, Edge const & inEdge,
                                                       uint32_t startSegId, uint32_t endSegId,
                                                       SegmentRange & segmentRange, TurnCandidates & outgoingTurns)
{
  outgoingTurns.isCandidatesAngleValid = true;
  outgoingTurns.candidates.reserve(outgoingEdges.size());
  segmentRange = SegmentRange(inEdge.GetFeatureId(), startSegId, endSegId, inEdge.IsForward(), inEdge.GetStartPoint(),
                              inEdge.GetEndPoint());
  CHECK(segmentRange.IsCorrect(), ());
  m2::PointD const & ingoingPoint = inEdge.GetStartJunction().GetPoint();
  m2::PointD const & junctionPoint = inEdge.GetEndJunction().GetPoint();

  for (auto const & edge : outgoingEdges)
  {
    if (edge.IsFake())
      continue;

    auto ft = GetFeature(edge.GetFeatureId());
    if (!ft)
      continue;

    feature::TypesHolder types(*ft);

    auto const highwayClass = GetHighwayClass(types);
    ASSERT(highwayClass != HighwayClass::Undefined, (edge.PrintLatLon()));

    double angle = 0;

    double const distToJunction = mercator::DistanceOnEarth(junctionPoint, edge.GetStartJunction().GetPoint());
    ASSERT(
        inEdge.GetFeatureId().m_mwmId != edge.GetFeatureId().m_mwmId || distToJunction < turns::kFeaturesNearTurnMeters,
        (distToJunction));

    // In case of crossing mwm border (inEdge.GetFeatureId().m_mwmId != edge.GetFeatureId().m_mwmId)
    // twins of inEdge.GetFeatureId() are considered as outgoing features. Their geometry is stored
    // in the neighbouring mwm with its own coordinate quantization, but the angle can be calculated
    // the same way if such an edge starts at the junction point.
    if (distToJunction < turns::kFeaturesNearTurnMeters)
    {
      angle =
          math::RadToDeg(turns::PiMinusTwoVectorsAngle(junctionPoint, ingoingPoint, edge.GetEndJunction().GetPoint()));
    }
    else
    {
      // The angle of a turn candidate which does not start at the junction point is invalid
      // and should not be used for turn generation.
      outgoingTurns.isCandidatesAngleValid = false;
    }

    outgoingTurns.candidates.emplace_back(angle, ConvertEdgeToSegment(*m_numMwmIds, edge), highwayClass,
                                          m_linkChecker(types));
  }

  if (outgoingTurns.isCandidatesAngleValid)
    std::sort(outgoingTurns.candidates.begin(), outgoingTurns.candidates.end(), base::LessBy(&TurnCandidate::m_angle));
}

void DirectionsEngine::FillPathSegmentsAndAdjacentEdgesMap(IndexRoadGraph const & graph, RouteJunctions const & path,
                                                           IRoadGraph::EdgeVector const & routeEdges,
                                                           base::Cancellable const & cancellable)
{
  size_t const pathSize = path.size();
  CHECK_GREATER(pathSize, 1, ());
  CHECK_EQUAL(routeEdges.size() + 1, pathSize, ());

  // Filling |m_adjacentEdges|.
  auto constexpr kInvalidSegId = std::numeric_limits<uint32_t>::max();
  // |startSegId| is a value to keep start segment id of a new instance of LoadedPathSegment.
  uint32_t startSegId = kInvalidSegId;

  RouteJunctions prevJunctions;
  std::vector<Segment> prevSegments;
  for (size_t i = 1; i < pathSize; ++i)
  {
    if (cancellable.IsCancelled())
      return;

    auto const & currJunction = path[i];
    bool const isCurrJunctionFinish = (i + 1 == pathSize);

    IRoadGraph::EdgeListT outgoingEdges, ingoingEdges;
    if (!isCurrJunctionFinish)
      graph.GetOutgoingEdges(currJunction, outgoingEdges);
    graph.GetIngoingEdges(currJunction, ingoingEdges);

    Edge const & inEdge = routeEdges[i - 1];
    uint32_t const inSegId = inEdge.GetSegId();

    if (startSegId == kInvalidSegId)
      startSegId = inSegId;

    prevJunctions.push_back(path[i - 1]);
    prevSegments.push_back(ConvertEdgeToSegment(*m_numMwmIds, inEdge));

    // inEdge.FeatureId may be invalid in case of adding fake features. It happens for example near starts and finishes.
    // VoltNav: the next edge continues this one only if it is the next segment of the same feature in
    // the same direction. A U-turn or a loop onto the same feature (possible since turning back at the
    // tip of a median costs a U-turn) broke the contiguity the CHECK below relies on and aborted.
    auto const continuesInEdge = [&inEdge, inSegId](Edge const & next)
    {
      return next.GetFeatureId() == inEdge.GetFeatureId() && next.IsForward() == inEdge.IsForward() &&
             next.GetSegId() == (inEdge.IsForward() ? inSegId + 1 : inSegId - 1);
    };
    if (!isCurrJunctionFinish && inEdge.GetFeatureId().IsValid() && continuesInEdge(routeEdges[i]) &&
        !IsJoint(ingoingEdges, outgoingEdges, inEdge, routeEdges[i]))
    {
      continue;
    }

    CHECK_EQUAL(prevJunctions.size(), static_cast<size_t>(std::abs(int(inSegId) - int(startSegId)) + 1), ());

    prevJunctions.push_back(currJunction);

    AdjacentEdges adjacentEdges(ingoingEdges.size());
    SegmentRange segmentRange;
    GetSegmentRangeAndAdjacentEdges(outgoingEdges, inEdge, startSegId, inSegId, segmentRange,
                                    adjacentEdges.m_outgoingTurns);

    LoadedPathSegment pathSegment;
    pathSegment.m_segmentRange = segmentRange;
    // |prevSegments| contains segments which corresponds to road edges between joints. In case of a
    // fake edge a fake segment is created.
    CHECK_EQUAL(prevSegments.size() + 1, prevJunctions.size(), ());
    pathSegment.m_path = std::move(prevJunctions);
    pathSegment.m_segments = std::move(prevSegments);

    LoadPathAttributes(segmentRange.GetFeature(), pathSegment, inEdge.IsForward());

    if (!segmentRange.IsEmpty())
    {
      /// @todo Controversial CHECK here.
      /// Entry already exists, when start-end points are on the same fake segments.

      // bool const isEmpty = adjacentEdges.m_outgoingTurns.candidates.empty();
      // CHECK(m_adjacentEdges.emplace(segmentRange, std::move(adjacentEdges)).second || isEmpty, ());
      m_adjacentEdges.emplace(segmentRange, std::move(adjacentEdges));
    }

    m_pathSegments.push_back(std::move(pathSegment));

    prevJunctions.clear();
    prevSegments.clear();
    startSegId = kInvalidSegId;
  }
}

bool DirectionsEngine::Generate(IndexRoadGraph const & graph, RouteJunctions const & path,
                                base::Cancellable const & cancellable, std::vector<RouteSegment> & routeSegments)
{
  CHECK(m_numMwmIds, ());

  m_adjacentEdges.clear();
  m_pathSegments.clear();

  CHECK_NOT_EQUAL(m_vehicleType, VehicleType::Count, (m_vehicleType));

  if (m_vehicleType == VehicleType::Transit)
  {
    auto const & segments = graph.GetRouteSegments();
    uint32_t const segsCount = base::asserted_cast<uint32_t>(segments.size());
    for (uint32_t i = 0; i < segsCount; ++i)
    {
      TurnItem turn;
      if (i == segsCount - 1)
        turn = TurnItem(segsCount, turns::PedestrianDirection::ReachedYourDestination);
      routeSegments.emplace_back(segments[i], turn, path[i + 1], RouteSegment::RoadNameInfo());
    }
    return true;
  }

  if (path.size() <= 1)
    return false;

  IndexRoadGraph::EdgeVector routeEdges;
  graph.GetRouteEdges(routeEdges);

  if (routeEdges.empty())
    return false;

  if (cancellable.IsCancelled())
    return false;

  FillPathSegmentsAndAdjacentEdgesMap(graph, path, routeEdges, cancellable);

  if (cancellable.IsCancelled())
    return false;

  MakeTurnAnnotation(routeEdges, routeSegments);

  CHECK_EQUAL(routeSegments.size(), routeEdges.size(), ());

  if (m_vehicleType == VehicleType::Car)
    FillJunctionViews(graph, path, cancellable, routeSegments);

  return true;
}

uint8_t DirectionsEngine::GetLanesCount(FeatureID const & id)
{
  bool found = false;
  auto & lanes = m_lanesCounts.Find(id.m_mwmId, found);
  if (!found)
  {
    auto const & map = m_dataSource.GetHandle(id.m_mwmId).GetValue()->m_cont;
    for (auto const & [feature, value] : indexer::VoltTags::LoadFeatureTag(map, "lanes"))
    {
      // "2;3" or "1.5" tell nothing sure.
      if (value.size() == 1 && value[0] >= '1' && value[0] <= '9')
        lanes.emplace_back(feature, static_cast<uint8_t>(value[0] - '0'));
    }
  }
  auto const it = std::lower_bound(lanes.begin(), lanes.end(), id.m_index,
                                   [](auto const & l, uint32_t index) { return l.first < index; });
  return it != lanes.end() && it->first == id.m_index ? it->second : 0;
}

void DirectionsEngine::FillJunctionViews(IndexRoadGraph const & graph, RouteJunctions const & path,
                                         base::Cancellable const & cancellable,
                                         std::vector<RouteSegment> & routeSegments)
{
  class Source : public volt::JunctionSource
  {
  public:
    Source(DirectionsEngine & engine, IndexRoadGraph const & graph) : m_engine(engine), m_graph(graph) {}

    std::vector<Edge> GetOutgoing(Junction const & junction) const override
    {
      IRoadGraph::EdgeListT edges;
      m_graph.GetOutgoingEdges(junction, edges);
      return Convert(edges);
    }

    std::vector<Edge> GetIngoing(Junction const & junction) const override
    {
      IRoadGraph::EdgeListT edges;
      m_graph.GetIngoingEdges(junction, edges);
      return Convert(edges);
    }

    std::vector<Edge> GetNext(Edge const & edge, bool outgoing) const override
    {
      IRoadGraph::EdgeListT edges;
      m_graph.GetNextEdges(
          routing::Edge::MakeReal(edge.m_feature, edge.m_forward, edge.m_segment, edge.m_start, edge.m_end), outgoing,
          edges);
      return Convert(edges);
    }

    Road GetRoad(Edge const & edge) const override
    {
      LoadedPathSegment segment;
      m_engine.LoadPathAttributes(edge.m_feature, segment, edge.m_forward);
      Road road;
      road.m_class = segment.m_highwayClass;
      road.m_isLink = segment.m_isLink;
      road.m_onRoundabout = segment.m_onRoundabout;
      road.m_lanes = static_cast<uint8_t>(std::min<size_t>(segment.m_lanes.size(), 255));
      road.m_lanesCount = segment.m_isOneWay ? m_engine.GetLanesCount(edge.m_feature) : 0;
      road.m_ref = segment.m_roadNameInfo.m_ref;
      road.m_destinationRef = segment.m_roadNameInfo.m_destination_ref;
      road.m_destination = segment.m_roadNameInfo.m_destination;
      return road;
    }

  private:
    static std::vector<Edge> Convert(IRoadGraph::EdgeListT const & edges)
    {
      std::vector<Edge> res;
      for (auto const & e : edges)
        if (!e.IsFake())
          res.push_back({e.GetFeatureId(), e.GetSegId(), e.IsForward(), e.GetStartJunction(), e.GetEndJunction()});
      return res;
    }

    DirectionsEngine & m_engine;
    IndexRoadGraph const & m_graph;
  };

  Source const source(*this, graph);
  for (size_t i = 0; i + 1 < routeSegments.size() && !cancellable.IsCancelled(); ++i)
  {
    auto const turn = routeSegments[i].GetTurn().m_turn;
    if (!IsGoStraightOrSlightTurn(turn) && !IsHighwayExit(turn))
      continue;
    auto view = volt::BuildJunctionView(path, i + 1, source);
    if (!view)
      continue;
    // The same words as in the instruction.
    auto const & name = routeSegments[i + 1].GetRoadNameInfo();
    view->m_route.m_exit = name.m_junction_ref;
    view->m_route.m_ref = name.m_ref;
    view->m_route.m_destinationRef = name.m_destination_ref;
    view->m_route.m_destination = name.m_destination;
    routeSegments[i].SetJunctionView(std::move(view));
  }
}

/*!
 * \brief Compute turn and time estimation structs for the abstract route result.
 * \param result abstract routing result to annotate.
 * \param delegate Routing callbacks delegate.
 * \param points Storage for unpacked points of the path.
 * \param turnsDir output turns annotation storage.
 * \param streets output street names along the path.
 * \param segments route segments.
 * \return routing operation result code.
 */

// Normally loadedSegments structure is:
// - Start point. Fake loop LoadedPathSegment with 1 segment of zero length.
// - Straight jump from start point to the beginning of real route. LoadedPathSegment with 1 segment.
// - Real route. N LoadedPathSegments, each with arbitrary amount of segments. N >= 1.
// - Straight jump from the end of real route to finish point. LoadedPathSegment with 1 segment.
// - Finish point. Fake loop LoadedPathSegment with 1 segment of zero length.
// So minimal amount of segments is 5.

// Resulting structure of turnsDir:
// No Turn for 0th segment (no ingoing). m_index == 0.
// No Turn for 1st segment (ingoing fake loop) - at start point. m_index == 1.
// No Turn for 2nd (ingoing == jump) - at beginning of real route. m_index == 2.
// Possible turn for next N-1 segments. m_index >= 3.
// No Turn for (2 + N + 1)th segment (outgoing jump) - at finish point. m_index = 3 + M.
// No Turn for (2 + N + 2)th segment (outgoing fake loop) - at finish point. m_index == 4 + M.
// Added ReachedYourDestination - at finish point. m_index == 4 + M.
// Where M - total amount of all segments from all LoadedPathSegments (size of |segments|).
// So minimum m_index of ReachedYourDestination is 5 (real route with single segment),
// and minimal |turnsDir| is - single ReachedYourDestination with m_index == 5.

void DirectionsEngine::MakeTurnAnnotation(IndexRoadGraph::EdgeVector const & routeEdges,
                                          std::vector<RouteSegment> & routeSegments)
{
  CHECK_GREATER_OR_EQUAL(routeEdges.size(), 2, ());

  RoutingEngineResult result(routeEdges, m_adjacentEdges, m_pathSegments);

  routeSegments.reserve(routeEdges.size());

  RoutingSettings const vehicleSettings = GetRoutingSettings(m_vehicleType);

  auto const & loadedSegments = result.GetSegments();  // the same as m_pathSegments

  // First point of first loadedSegment is ignored. This is the reason for:
  // ASSERT_EQUAL(loadedSegments.front().m_path.back(), loadedSegments.front().m_path.front(), ());

  size_t skipTurnSegments = 0;
  for (size_t idxLoadedSegment = 0; idxLoadedSegment < loadedSegments.size(); ++idxLoadedSegment)
  {
    auto const & loadedSegment = loadedSegments[idxLoadedSegment];

    CHECK(loadedSegment.IsValid(), ());
    CHECK_GREATER_OR_EQUAL(loadedSegment.m_segments.size(), 1, ());
    CHECK_EQUAL(loadedSegment.m_segments.size() + 1, loadedSegment.m_path.size(), ());

    auto rni = loadedSegment.m_roadNameInfo;
    ASSERT_EQUAL(rni.m_isLink, loadedSegment.m_isLink, ());

    for (size_t i = 0; i < loadedSegment.m_segments.size() - 1; ++i)
    {
      auto const & junction = loadedSegment.m_path[i + 1];
      routeSegments.emplace_back(loadedSegment.m_segments[i], TurnItem(), junction, rni);
      if (i == 0)
        rni.ClearUselessStringsForTailSegments();
    }

    // For the last segment of current loadedSegment put info about turn
    // from current loadedSegment to the next one.
    TurnItem turnItem;
    if (skipTurnSegments == 0)
    {
      turnItem.m_index = base::asserted_cast<uint32_t>(routeSegments.size() + 1);
      skipTurnSegments = GetTurnDirection(result, idxLoadedSegment + 1, *m_numMwmIds, vehicleSettings, turnItem);
    }
    else
      --skipTurnSegments;

    routeSegments.emplace_back(loadedSegment.m_segments.back(), turnItem, loadedSegment.m_path.back(), rni);
  }

  // ASSERT_EQUAL(routeSegments.front().GetJunction(), result.GetStartPoint(), ());
  // ASSERT_EQUAL(routeSegments.back().GetJunction(), result.GetEndPoint(), ());

  FixupTurns(routeSegments);
}

}  // namespace routing
