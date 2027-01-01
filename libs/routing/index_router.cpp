#include "routing/index_router.hpp"

#include "routing/base/astar_progress.hpp"

#include "routing/car_directions.hpp"
#include "routing/fake_ending.hpp"
#include "routing/index_graph.hpp"
#include "routing/index_graph_loader.hpp"
#include "routing/index_graph_starter.hpp"
#include "routing/index_graph_starter_joints.hpp"
#include "routing/index_road_graph.hpp"
#include "routing/junction_visitor.hpp"
#include "routing/leaps_graph.hpp"
#include "routing/leaps_postprocessor.hpp"
#include "routing/mwm_hierarchy_handler.hpp"
#include "routing/pedestrian_directions.hpp"
#include "routing/road_access.hpp"
#include "routing/route.hpp"
#include "routing/routing_helpers.hpp"
#include "routing/routing_options.hpp"
#include "routing/single_vehicle_world_graph.hpp"
#include "routing/speed_camera_prohibition.hpp"
#include "routing/traffic_stash.hpp"
#include "routing/transit_world_graph.hpp"
#include "routing/vehicle_mask.hpp"
#include "routing/volt_eta.hpp"

#include "routing_common/bicycle_model.hpp"
#include "routing_common/car_model.hpp"
#include "routing_common/num_mwm_tree.hpp"
#include "routing_common/pedestrian_model.hpp"

#include "indexer/classificator.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_covering.hpp"
#include "indexer/feature_data.hpp"
#include "indexer/ftypes_matcher.hpp"
#include "indexer/scales.hpp"

#include "platform/settings.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"
#include "geometry/polyline2d.hpp"
#include "geometry/segment2d.hpp"

#include "base/assert.hpp"
#include "base/exception.hpp"
#include "base/logging.hpp"
#include "base/scope_guard.hpp"
#include "base/stl_helpers.hpp"

#include "defines.hpp"

#include <algorithm>
#include <deque>
#include <iterator>
#include <map>
#include <set>
#include <unordered_set>

namespace routing
{
namespace
{
size_t constexpr kMaxRoadCandidates = 10;
// Minimum number of start/finish snapping candidates to feed A* before it picks the best one. If the
// closest search radius yields fewer, the radius is widened. More valid projections never make the
// route worse (A* still minimizes the total cost); it only trades a bit of search time for the chance
// to snap onto a better segment than the single nearest road.
size_t constexpr kMinRoadCandidates = 2;
uint32_t constexpr kVisitPeriodForLeaps = 10;
uint32_t constexpr kVisitPeriod = 40;

double constexpr kLeapsStageContribution = 0.15;
double constexpr kCandidatesStageContribution = 0.55;
double constexpr kAlmostZeroContribution = 1e-7;
// A* heuristic speed bound for transit; deliberately ignores high-speed rail.
double constexpr kTransitMaxSpeedKMpH = 60.0;

// Distance-biased alternatives must not trade a small distance saving for an excessive ETA.
// Transit alternatives are exempt because they intentionally trade time for less walking.
double constexpr kMaxAltEtaRatio = 1.5;

// Transit has no distance-biased road model: its alternative biases walking legs and boardings
// instead (e.g. a direct bus instead of subway + walk). The boarding penalty is a fixed amount per
// boarding rather than a multiple of the line's expected wait: scaling the wait penalises
// low-frequency lines (900 s default bus interval) instead of the number of transfers and hides a
// direct bus behind a subway + bus combination.
double constexpr kTransitAltWalkFactor = 3.0;
double constexpr kTransitAltBoardingPenaltyS = 5 * 60.0;
// VoltNav: weight factor of the first toll-free route's roads when looking for the second one.
double constexpr kVoltSecondRoutePenalty = 1.4;
// VoltNav: a new request from closer than this to the trip's start (and to the same destination) is the same trip.
double constexpr kVoltSameTripStartM = 300.0;

bool IsAlternativeEtaAcceptable(VehicleType vehicleType, double activeEtaSec, double alternativeEtaSec)
{
  return vehicleType == VehicleType::Transit || alternativeEtaSec <= kMaxAltEtaRatio * activeEtaSec;
}

// The route to follow is built with one strategy and its alternative with the other one. More
// alternatives would need a list of strategies here and an adjust-cache per route in IndexRouter.
RoadRoutingStrategy OtherStrategy(RoadRoutingStrategy strategy)
{
  return strategy == RoadRoutingStrategy::Normal ? RoadRoutingStrategy::DistanceBiased : RoadRoutingStrategy::Normal;
}

// If user left the route within this range(meters), adjust the route. Else full rebuild.
double constexpr kAdjustRangeM = 5000.0;
// Full rebuild if distance(meters) is less.
double constexpr kMinDistanceToFinishM = 10000;
// Near MWMs criteria when choosing routing mode.
double constexpr kCloseMwmPointsDistanceM = 300000;

double CalcMaxSpeed(NumMwmIds const & numMwmIds, VehicleModelFactoryInterface const & vehicleModelFactory,
                    VehicleType vehicleType)
{
  if (vehicleType == VehicleType::Transit)
    return kTransitMaxSpeedKMpH;

  double maxSpeed = 0.0;
  numMwmIds.ForEachId([&](NumMwmId id)
  {
    std::string const & country = numMwmIds.GetFile(id).GetName();
    double const mwmMaxSpeed = vehicleModelFactory.GetVehicleModelForCountry(country)->GetMaxWeightSpeed();
    maxSpeed = std::max(maxSpeed, mwmMaxSpeed);
  });
  CHECK_GREATER(maxSpeed, 0.0, ("Most likely |numMwmIds| is empty."));
  return maxSpeed;
}

SpeedKMpH const & CalcOffroadSpeed(VehicleModelFactoryInterface const & vehicleModelFactory)
{
  return vehicleModelFactory.GetVehicleModel()->GetOffroadSpeed();
}

std::shared_ptr<VehicleModelFactoryInterface> CreateVehicleModelFactory(
    VehicleType vehicleType, CountryParentNameGetterFn const & countryParentNameGetterFn)
{
  switch (vehicleType)
  {
  case VehicleType::Pedestrian:
  case VehicleType::Transit: return std::make_shared<PedestrianModelFactory>(countryParentNameGetterFn);
  case VehicleType::Bicycle: return std::make_shared<BicycleModelFactory>(countryParentNameGetterFn);
  case VehicleType::Car: return std::make_shared<CarModelFactory>(countryParentNameGetterFn);
  case VehicleType::Count: CHECK(false, ("Can't create VehicleModelFactoryInterface for", vehicleType)); return nullptr;
  }
  UNREACHABLE();
}

std::unique_ptr<DirectionsEngine> CreateDirectionsEngine(VehicleType vehicleType, std::shared_ptr<NumMwmIds> numMwmIds,
                                                         MwmDataSource & dataSource)
{
  switch (vehicleType)
  {
  case VehicleType::Pedestrian:
  case VehicleType::Transit: return std::make_unique<PedestrianDirectionsEngine>(dataSource, numMwmIds);
  case VehicleType::Bicycle:
  case VehicleType::Car: return std::make_unique<CarDirectionsEngine>(dataSource, numMwmIds);
  case VehicleType::Count: CHECK(false, ("Can't create DirectionsEngine for", vehicleType)); return nullptr;
  }
  UNREACHABLE();
}

std::shared_ptr<TrafficStash> CreateTrafficStash(VehicleType, std::shared_ptr<NumMwmIds>, traffic::TrafficCache const &)
{
  return nullptr;
  // return (vehicleType == VehicleType::Car ? make_shared<TrafficStash>(trafficCache, numMwmIds) : nullptr);
}

void PushPassedSubroutes(Checkpoints const & checkpoints, std::vector<Route::SubrouteAttrs> & subroutes)
{
  for (size_t i = 0; i < checkpoints.GetPassedIdx(); ++i)
  {
    subroutes.emplace_back(geometry::PointWithAltitude(checkpoints.GetPoint(i), geometry::kInvalidAltitude),
                           geometry::PointWithAltitude(checkpoints.GetPoint(i + 1), geometry::kInvalidAltitude),
                           0 /* beginSegmentIdx */, 0 /* endSegmentIdx */);
  }
}

geometry::PointWithAltitude WithProjectionAltitude(LatLonWithAltitude const & checkpoint,
                                                   LatLonWithAltitude const & projection)
{
  return {mercator::FromLatLon(checkpoint.GetLatLon()), projection.GetRouteAltitude()};
}

bool GetLastRealOrPart(IndexGraphStarter const & starter, std::vector<Segment> const & route, Segment & real)
{
  for (auto rit = route.rbegin(); rit != route.rend(); ++rit)
  {
    real = *rit;
    if (starter.ConvertToReal(real))
      return true;
  }
  return false;
}

// Returns true if seg1 and seg2 have the same geometry.
bool IsTheSameSegments(m2::PointD const & seg1From, m2::PointD const & seg1To, m2::PointD const & seg2From,
                       m2::PointD const & seg2To)
{
  return (seg1From == seg2From && seg1To == seg2To) || (seg1From == seg2To && seg1To == seg2From);
}

bool IsDeadEnd(Segment const & segment, bool isOutgoing, bool useRoutingOptions, WorldGraph & worldGraph,
               std::set<Segment> & visitedSegments)
{
  // Maximum size (in Segment) of an island in road graph which may be found by the method.
  size_t constexpr kDeadEndTestLimit = 250;

  return !CheckGraphConnectivity(segment, isOutgoing, useRoutingOptions, kDeadEndTestLimit, worldGraph,
                                 visitedSegments);
}

bool IsDeadEndCached(Segment const & segment, bool isOutgoing, bool useRoutingOptions, WorldGraph & worldGraph,
                     std::set<Segment> & deadEnds)
{
  if (deadEnds.count(segment) != 0)
    return true;

  std::set<Segment> visitedSegments;
  if (IsDeadEnd(segment, isOutgoing, useRoutingOptions, worldGraph, visitedSegments))
  {
    deadEnds.insert(visitedSegments.begin(), visitedSegments.end());
    return true;
  }

  return false;
}

// Finds point-like barrier features (barrier=gate / barrier=lift_gate / ...) sitting exactly on a
// route vertex and returns them as RouteWarning-s. Runs on the routing worker thread (once per route),
// so the feature reads don't block the GUI thread. The UI layer decides which barrier types to show.
std::vector<RouteWarning> CollectRouteWarnings(std::vector<Segment> const & segments, RouteJunctions const & junctions,
                                               MwmDataSource & dataSource)
{
  ASSERT_EQUAL(junctions.size(), segments.size() + 1, ());

  // Group route vertices by the MWM they belong to, so each MWM is scanned once.
  // Fake segments have no real MWM id, so they are skipped.
  std::map<MwmSet::MwmId, std::vector<m2::PointD>> verticesByMwm;
  for (size_t i = 0; i < segments.size(); ++i)
  {
    if (!segments[i].IsRealSegment())
      continue;
    auto const mwmId = dataSource.GetMwmId(segments[i].GetMwmId());
    if (!mwmId.IsAlive())
      continue;
    auto & vertices = verticesByMwm[mwmId];
    vertices.push_back(junctions[i].GetPoint());
    vertices.push_back(junctions[i + 1].GetPoint());
  }

  if (verticesByMwm.empty())
    return {};

  uint32_t const barrierRoot = classif().GetTypeByPath({"barrier"});

  std::vector<RouteWarning> warnings;
  for (auto const & [mwmId, vertices] : verticesByMwm)
  {
    covering::AggCovering covering(scales::GetUpperScale());
    for (auto const & v : vertices)
      covering.Add(m2::RectD(v, mercator::kPointEqualityEps, mercator::kPointEqualityEps));

    dataSource.ForEachInCovering([&](FeatureType & ft)
    {
      if (ft.GetGeomType() != feature::GeomType::Point)
        return;

      // Keep only barrier nodes; the UI layer maps the concrete type (gate/lift_gate/...) to an icon.
      uint32_t barrierType = 0;
      for (uint32_t const t : feature::TypesHolder(ft))
        if (ftype::Trunc(t, 1) == barrierRoot)
        {
          barrierType = t;
          break;
        }

      if (barrierType == 0)
        return;

      // The barrier feature must sit exactly on one of the route vertices.
      auto const center = ft.GetCenter();
      if (!base::AnyOf(vertices,
                       [&center](m2::PointD const & v) { return center.EqualDxDy(v, mercator::kPointEqualityEps); }))
        return;

      warnings.emplace_back(center, ft.GetID(), barrierType);
    }, covering, mwmId);
  }

  return warnings;
}
}  // namespace

// IndexRouter::BestEdgeComparator ----------------------------------------------------------------
IndexRouter::BestEdgeComparator::BestEdgeComparator(m2::PointD const & point, m2::PointD const & direction)
  : m_point(point)
  , m_direction(direction)
{}

int IndexRouter::BestEdgeComparator::Compare(Edge const & edge1, Edge const & edge2) const
{
  if (IsDirectionValid())
  {
    bool const isEdge1Codirectional = IsAlmostCodirectional(edge1);
    if (isEdge1Codirectional != IsAlmostCodirectional(edge2))
      return isEdge1Codirectional ? -1 : 1;
  }

  double const squaredDistFromEdge1 = GetSquaredDist(edge1);
  double const squaredDistFromEdge2 = GetSquaredDist(edge2);
  if (squaredDistFromEdge1 == squaredDistFromEdge2)
    return 0;

  return squaredDistFromEdge1 < squaredDistFromEdge2 ? -1 : 1;
}

bool IndexRouter::BestEdgeComparator::IsAlmostCodirectional(Edge const & edge) const
{
  CHECK(IsDirectionValid(), ());

  auto const edgeDirection = edge.GetDirection();
  if (edgeDirection.IsAlmostZero())
    return false;

  double const cosAng = m2::DotProduct(m_direction.Normalize(), edgeDirection.Normalize());
  // Note. acos(0.97) ≈ 14 degrees.
  double constexpr kMinCosAngForAlmostCodirectionalVectors = 0.97;
  return cosAng >= kMinCosAngForAlmostCodirectionalVectors;
}

double IndexRouter::BestEdgeComparator::GetSquaredDist(Edge const & edge) const
{
  m2::ParametrizedSegment<m2::PointD> const segment(edge.GetStartJunction().GetPoint(),
                                                    edge.GetEndJunction().GetPoint());
  return segment.SquaredDistanceToPoint(m_point);
}

// IndexRouter ------------------------------------------------------------------------------------
IndexRouter::IndexRouter(VehicleType vehicleType, bool loadAltitudes,
                         CountryParentNameGetterFn const & countryParentNameGetterFn,
                         TCountryFileFn const & countryFileFn, CountryRectFn const & countryRectFn,
                         std::shared_ptr<NumMwmIds> numMwmIds, std::shared_ptr<m4::Tree<NumMwmId>> numMwmTree,
                         traffic::TrafficCache const & trafficCache, DataSource & dataSource)
  : m_vehicleType(vehicleType)
  , m_loadAltitudes(loadAltitudes)
  , m_name("astar-bidirectional-" + ToString(m_vehicleType))
  , m_dataSource(dataSource, numMwmIds)
  , m_vehicleModelFactory(CreateVehicleModelFactory(m_vehicleType, countryParentNameGetterFn))
  , m_countryFileFn(countryFileFn)
  , m_countryRectFn(countryRectFn)
  , m_numMwmIds(std::move(numMwmIds))
  , m_numMwmTree(std::move(numMwmTree))
  , m_trafficStash(CreateTrafficStash(m_vehicleType, m_numMwmIds, trafficCache))
  , m_roadGraph(m_dataSource,
                vehicleType == VehicleType::Pedestrian || vehicleType == VehicleType::Transit
                    ? IRoadGraph::Mode::IgnoreOnewayTag
                    : IRoadGraph::Mode::ObeyOnewayTag,
                m_vehicleModelFactory)
  , m_estimator(EdgeEstimator::Create(m_vehicleType, CalcMaxSpeed(*m_numMwmIds, *m_vehicleModelFactory, m_vehicleType),
                                      CalcOffroadSpeed(*m_vehicleModelFactory), m_trafficStash, &dataSource,
                                      m_numMwmIds))
  , m_directionsEngine(CreateDirectionsEngine(m_vehicleType, m_numMwmIds, m_dataSource))
  , m_countryParentNameGetterFn(countryParentNameGetterFn)
{
  CHECK(!m_name.empty(), ());
  CHECK(m_numMwmIds, ());
  CHECK(m_numMwmTree, ());
  CHECK(m_estimator, ());
  CHECK(m_directionsEngine, ());
}

std::unique_ptr<WorldGraph> IndexRouter::MakeSingleMwmWorldGraph()
{
  auto worldGraph = MakeWorldGraph();
  worldGraph->SetMode(WorldGraphMode::SingleMwm);
  return worldGraph;
}

void IndexRouter::ClearRouteCalculationState()
{
  m_roadGraph.ClearState();
  m_directionsEngine->Clear();
  m_dataSource.FreeHandles();
}

void IndexRouter::RetireRoute(bool driven)
{
  ClearRouteCalculationState();
  if (driven && m_trip)
    m_trip->m_driven = true;

  // Drop the adjust-cache so a later (re)build can't accidentally AdjustRoute against state from a cancelled session.
  m_lastRoute.reset();
  m_lastFakeEdges.reset();
}

void IndexRouter::ClearState()
{
  RetireRoute(false /* driven */);
  m_variants.clear();
  m_activeVariant = 0;
  m_pendingAlternatives.reset();
  m_trip.reset();
  m_activePenalized.reset();
  // A new route starts from the default variant again.
  m_activeStrategy = RoadRoutingStrategy::Normal;
  m_activeAvoidTolls = false;
}

void IndexRouter::SwapAltRouteToActive(size_t idx)
{
  if (idx >= m_variants.size() || idx == m_activeVariant)
    return;
  auto & from = m_variants[m_activeVariant];
  from = {m_activeStrategy, m_activeAvoidTolls, std::move(m_lastRoute), std::move(m_lastFakeEdges),
          std::move(m_activePenalized)};
  auto & to = m_variants[idx];
  m_activeStrategy = to.m_strategy;
  m_activeAvoidTolls = to.m_avoidTolls;
  m_activePenalized = to.m_penalized;
  m_lastRoute = std::move(to.m_route);
  m_lastFakeEdges = std::move(to.m_fakeEdges);
  m_activeVariant = idx;
}

bool IndexRouter::SelectTripVariant(uint64_t tripId, size_t idx)
{
  if (!m_trip || m_trip->m_id != tripId || idx >= m_variants.size())
    return false;
  SwapAltRouteToActive(idx);
  return true;
}

bool IndexRouter::Trip::SameAs(Trip const & other) const
{
  return SameRequest(other) && mercator::DistanceOnEarth(m_start, other.m_start) <= kVoltSameTripStartM &&
         m_departure == other.m_departure;
}

bool IndexRouter::Trip::SameRequest(Trip const & other) const
{
  return mercator::DistanceOnEarth(m_finish, other.m_finish) <= 1.0 && m_options == other.m_options &&
         m_profile == other.m_profile && m_avoidMinorRoads == other.m_avoidMinorRoads && m_areas == other.m_areas;
}

bool IndexRouter::FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                              EdgeProj & proj)
{
  auto const rect = mercator::RectByCenterXYAndSizeInMeters(point, radius);
  std::vector<EdgeProjectionT> candidates;

  uint32_t const count = direction.IsAlmostZero() ? 1 : 4;
  m_roadGraph.FindClosestEdges(rect, count, candidates);

  if (candidates.empty())
    return false;

  if (direction.IsAlmostZero())
  {
    // We have no direction so return the first closest edge.
    proj.m_edge = candidates[0].first;
    proj.m_point = candidates[0].second.GetPoint();
    return true;
  }

  // We have direction so we can find the closest codirectional edge.
  Edge codirectionalEdge;
  if (!PointsOnEdgesSnapping::FindClosestCodirectionalEdge(point, direction, candidates, codirectionalEdge))
    return false;

  for (auto const & [edge, projection] : candidates)
  {
    if (edge == codirectionalEdge)
    {
      proj.m_edge = edge;
      proj.m_point = projection.GetPoint();
      break;
    }
  }

  return true;
}

bool IndexRouter::FindVoltRoadsAround(m2::PointD const & point, m2::PointD const & direction, double radiusM,
                                      volt::RoadsAround & roads)
{
  // A street counts as along the direction of travel up to 45 degrees.
  double constexpr kMinCosine = 0.7;
  // Aisles are short and many: enough edges to get to the street behind them.
  uint32_t constexpr kEdges = 24;

  std::vector<EdgeProjectionT> candidates;
  m_roadGraph.FindClosestEdges(mercator::RectByCenterXYAndSizeInMeters(point, radiusM), kEdges, candidates);
  auto const keepClosest = [](double & closestM, double distM)
  {
    if (closestM < 0.0 || distM < closestM)
      closestM = distM;
  };

  roads = {};
  auto const & service = classif().GetTypeByPath({"highway", "service"});
  for (auto const & [edge, projection] : candidates)
  {
    double const distM = mercator::DistanceOnEarth(projection.GetPoint(), point);
    if (distM > radiusM)
      continue;
    feature::TypesHolder types;
    m_roadGraph.GetFeatureTypes(edge.GetFeatureId(), types);
    if (types.HasWithSubclass(service))
    {
      keepClosest(roads.m_serviceM, distM);
      continue;
    }
    keepClosest(roads.m_streetM, distM);
    auto const along = edge.GetEndPoint() - edge.GetStartPoint();
    if (direction.IsAlmostZero() ||
        (!along.IsAlmostZero() && m2::DotProduct(along.Normalize(), direction.Normalize()) >= kMinCosine))
    {
      keepClosest(roads.m_streetAlongM, distM);
    }
  }
  return true;
}

void IndexRouter::SetGuides(GuidesTracks && guides)
{
  m_guides = GuidesConnections(std::move(guides));
}

RouterResultCode IndexRouter::CalculateRoute(Checkpoints const & checkpoints, m2::PointD const & startDirection,
                                             bool adjustToPrevRoute, bool needAlternatives,
                                             RouterDelegate const & delegate, RoutesResult & result)
{
  m_inlineAlternatives.reset();
  auto const & startPoint = checkpoints.GetStart();
  auto const & finalPoint = checkpoints.GetFinish();

  Route route;
  RouterResultCode code;
  bool fullBuild = false;
  bool userAvoidsTolls = false;

  try
  {
    m_requestRoutingOptions = delegate.GetRoutingOptions();
    if (!m_requestRoutingOptions)
      m_requestRoutingOptions = RoutingOptions::LoadFromSettings(m_vehicleType);
    // VoltNav: car weight profile (see volt_weighting.hpp). Other vehicles keep the upstream weights.
    auto const profile =
        m_vehicleType == VehicleType::Car ? volt::LoadNavigationProfileFromSettings() : volt::NavigationProfile::Fast;
    bool const avoidMinorRoads = m_vehicleType == VehicleType::Car && volt::LoadAvoidMinorRoadsFromSettings();
    m_estimator->SetNavigationProfile(profile, avoidMinorRoads);
    volt::AvoidAreas avoidAreas;
    std::vector<volt::AvoidArea> requestedAreas;
    if (m_vehicleType == VehicleType::Car)
    {
      // Areas set by the caller (benchmark) and the ones the driver created in the app, with every profile: the
      // driver asked for them. Without any, the route is the profile's own.
      std::vector<ms::LatLon> points;
      for (auto const & p : checkpoints.GetPoints())
        points.push_back(mercator::ToLatLon(p));
      auto driverAreas = volt::LoadAvoidAreasFile();
      avoidAreas = volt::RouteAvoidAreas(m_voltAvoidAreas, driverAreas, points);
      requestedAreas = m_voltAvoidAreas;
      requestedAreas.insert(requestedAreas.end(), driverAreas.begin(), driverAreas.end());
    }
    m_estimator->SetVoltAvoidAreas(avoidAreas);
    m_voltClosures = {};
    if (m_vehicleType == VehicleType::Car)
    {
      // What is closed now says nothing of a later departure: the file is only valid for a while.
      auto const nowS = static_cast<int64_t>(GetVoltDepartureTimestamp());
      auto const closed = m_voltClosuresOverride ? *m_voltClosuresOverride : volt::LoadClosuresFile(nowS);
      if (!closed.empty())
      {
        m_voltClosures = volt::Closures(closed, *m_numMwmIds, [this](NumMwmId id) -> std::optional<int64_t>
        {
          auto const mwmId = m_dataSource.GetMwmId(id);
          if (!mwmId.IsAlive())
            return {};
          return mwmId.GetInfo()->GetVersion();
        });
        LOG(LINFO, ("VoltNav closures:", closed.size(), "segments,", m_voltClosures.GetSize(), "on the maps"));
      }
    }

    // VoltNav trip (car): what the driver asked for, start and destination, whatever stops the app adds. Its variants
    // (m_variants) and the one picked survive a request with stops or a new direct one from about the same start.
    // Guidance rebuilds (no alternatives asked) always continue it.
    bool newTrip = false;
    auto const departure = GetVoltPlannedDeparture();
    bool const withStops = checkpoints.GetPoints().size() > 2;
    // The app was closed, or its maps replaced, on a route of this trip: it goes on.
    auto const resumed = m_vehicleType == VehicleType::Car ? volt::TakeResumedRoutePick(finalPoint) : std::nullopt;
    if (m_vehicleType == VehicleType::Car && (needAlternatives || resumed))
    {
      Trip trip{startPoint,        finalPoint,      m_requestRoutingOptions->GetOptions(),
                profile,           avoidMinorRoads, std::move(requestedAreas),
                result.m_routesId, departure};
      newTrip = resumed || !m_trip || !m_trip->SameAs(trip);
      if (newTrip)
      {
        // A stop added or removed on the way: the other routes are searched again from here, the picked one stays.
        trip.m_driven = resumed || (m_trip && m_trip->m_driven && m_trip->SameRequest(trip));
        m_trip = std::move(trip);
        m_pendingAlternatives.reset();
        m_variants.clear();
        m_activeVariant = 0;
        if (resumed || !m_trip->m_driven)
        {
          auto const pick = resumed.value_or(volt::RoutePick());
          m_activeStrategy = pick.m_shorter ? RoadRoutingStrategy::DistanceBiased : RoadRoutingStrategy::Normal;
          m_activeAvoidTolls = pick.m_avoidTolls;
          m_activePenalized = pick.m_secondFrom
                                ? std::make_shared<Corridor const>(Corridor{*pick.m_secondFrom, pick.m_secondBy, {}})
                                : nullptr;
        }
      }
    }
    else if (m_pendingAlternatives)
    {
      // Given up for the guidance: the same trip planned again looks for them again.
      m_pendingAlternatives.reset();
      if (m_trip)
        m_trip->m_searched = false;
    }
    if (m_previousRoutingOptions != m_requestRoutingOptions->GetOptions() || m_previousNavigationProfile != profile ||
        m_previousAvoidAreas != avoidAreas || m_previousAvoidMinorRoads != avoidMinorRoads ||
        m_previousDeparture != departure)
    {
      m_lastRoute.reset();
      m_lastFakeEdges.reset();
      for (auto & v : m_variants)
      {
        v.m_route.reset();
        v.m_fakeEdges.reset();
      }
    }
    m_previousRoutingOptions = m_requestRoutingOptions->GetOptions();
    m_previousNavigationProfile = profile;
    m_previousAvoidMinorRoads = avoidMinorRoads;
    m_previousDeparture = departure;
    // VoltNav: the user follows the toll-free route of the choice below, rebuild it without tolls.
    userAvoidsTolls = m_requestRoutingOptions->Has(RoutingOptions::Road::Toll);
    if (m_activeAvoidTolls)
      m_requestRoutingOptions->Add(RoutingOptions::Road::Toll);
    m_previousAvoidAreas = std::move(avoidAreas);
    SCOPE_GUARD(featureRoadGraphClear, [this]
    {
      // The other routes of the request reuse the loaded roads (VoltNav deferred alternatives).
      if (!m_pendingAlternatives && !m_inlineAlternatives)
        ClearRouteCalculationState();
      m_requestRoutingOptions.reset();
      m_estimator->SetVoltPenalizedSegments({}, 1.0);
    });

    // Both the adjustment and the full build below keep the strategy of the route the user follows.
    // Guides edges are priced at max speed (see SetGuidesGraphParams), above the DistanceBiased cap,
    // so the tighter heuristic is only valid without them. They are not attached to the graph yet,
    // hence IsActive() and not IsAttached().
    m_estimator->SetStrategy(m_activeStrategy, !m_guides.IsActive() /* tightHeuristicAllowed */);
    // The picked variant may be the second toll-free route: keep its corridor (stops added, guidance rebuilds).
    if (m_activePenalized && m_activePenalized->m_segments.empty())
      FindActiveCorridor(startPoint, finalPoint, delegate);
    m_estimator->SetVoltPenalizedSegments(
        m_activePenalized ? m_activePenalized->m_segments : std::unordered_set<uint64_t>{}, kVoltSecondRoutePenalty);

    bool doCalculate = true;
    if (adjustToPrevRoute && m_lastRoute && m_lastFakeEdges && finalPoint == m_lastRoute->GetFinish())
    {
      double const distanceToRoute = m_lastRoute->CalcDistance(startPoint);
      double const distanceToFinish = mercator::DistanceOnEarth(startPoint, finalPoint);
      if (distanceToRoute <= kAdjustRangeM && distanceToFinish >= kMinDistanceToFinishM)
      {
        // AdjustLengthChecker limits routing weight, not ETA. DistanceBiased weights cover less
        // distance on fast roads within that budget, so adjustments can need a full rebuild sooner.
        code = AdjustRoute(checkpoints, startDirection, delegate, route);
        if (code != RouterResultCode::RouteNotFound)
          doCalculate = false;
        else
          LOG(LWARNING,
              ("Can't adjust route, do full rebuild, prev start:", mercator::ToLatLon(m_lastRoute->GetStart()),
               "start:", mercator::ToLatLon(startPoint), "finish:", mercator::ToLatLon(finalPoint)));
      }
    }

    if (doCalculate)
    {
      fullBuild = true;
      code = DoCalculateRoute(checkpoints, startDirection, delegate, route);
      if (volt::RetryPickedVariantWithTolls(code == RouterResultCode::RouteNotFound, m_activeAvoidTolls,
                                            userAvoidsTolls) &&
          !delegate.IsCancelled())
      {
        LOG(LINFO, ("VoltNav: no route without tolls for the picked variant, building it with tolls"));
        m_requestRoutingOptions->Remove(RoutingOptions::Road::Toll);
        route = Route();
        code = DoCalculateRoute(checkpoints, startDirection, delegate, route);
      }

      // VoltNav: the Intelligent profile's detour is bounded by what it gains (see volt::KeepSmootherRoute).
      // Build the route with the upstream weights too and keep it when the smoother one is not worth it.
      if (profile == volt::NavigationProfile::Intelligent &&
          (code == RouterResultCode::NoError || code == RouterResultCode::HasWarnings) && !delegate.IsCancelled())
      {
        auto smootherLastRoute = std::move(m_lastRoute);
        auto smootherLastFakeEdges = std::move(m_lastFakeEdges);
        m_estimator->SetNavigationProfile(volt::NavigationProfile::Fast, avoidMinorRoads);
        Route reference;
        auto const referenceCode = DoCalculateRoute(checkpoints, startDirection, delegate, reference);
        m_estimator->SetNavigationProfile(profile, avoidMinorRoads);
        bool const referenceOk =
            referenceCode == RouterResultCode::NoError || referenceCode == RouterResultCode::HasWarnings;
        auto const referenceSummary = referenceOk ? SummarizeRoute(reference) : volt::DetourSummary();
        auto const smootherSummary = SummarizeRoute(route);
        LOG(LINFO, ("VoltNav detour bound, reference:", referenceSummary.m_distanceM, referenceSummary.m_etaS,
                    referenceSummary.m_minorRoadsM, referenceSummary.m_energyKwh, referenceSummary.m_turns,
                    referenceSummary.m_reversals, "smoother:", smootherSummary.m_distanceM, smootherSummary.m_etaS,
                    smootherSummary.m_minorRoadsM, smootherSummary.m_energyKwh, smootherSummary.m_turns,
                    smootherSummary.m_reversals));
        if (referenceOk && !volt::KeepSmootherRoute(referenceSummary, smootherSummary))
        {
          LOG(LINFO, ("VoltNav: smoother route not worth its detour, keeping the reference one"));
          route = std::move(reference);
          code = referenceCode;
        }
        else
        {
          m_lastRoute = std::move(smootherLastRoute);
          m_lastFakeEdges = std::move(smootherLastFakeEdges);
        }
      }

      bool const ok = code == RouterResultCode::NoError || code == RouterResultCode::HasWarnings;
      bool const car = m_vehicleType == VehicleType::Car;
      // Car: a trip gets its variants from its first direct route found, and keeps them (and the ones being computed).
      // Not from its first request: that one may have been cancelled by the next, have failed or go through stops.
      if (needAlternatives && ok && !delegate.IsCancelled() && (!car || (!m_trip->m_searched && !withStops)))
      {
        if (car)
          m_trip->m_searched = true;
        m_variants.clear();
        m_activeVariant = 0;
        m_variants.push_back({m_activeStrategy, m_activeAvoidTolls, nullptr, nullptr, m_activePenalized});
        AlternativesRequest request{checkpoints,
                                    startDirection,
                                    *m_requestRoutingOptions,
                                    profile,
                                    avoidMinorRoads,
                                    userAvoidsTolls,
                                    route,
                                    car ? m_trip->m_id : result.m_routesId};
        if (m_deferAlternatives && car)
          m_pendingAlternatives = std::move(request);
        else
          m_inlineAlternatives = std::move(request);
      }
      else if (car && newTrip)
      {
        m_variants.clear();
        m_activeVariant = 0;
        m_variants.push_back({m_activeStrategy, m_activeAvoidTolls, nullptr, nullptr, m_activePenalized});
      }
    }
  }
  catch (RootException const & e)
  {
    LOG(LERROR, ("Can't find path from", mercator::ToLatLon(startPoint), "to", mercator::ToLatLon(finalPoint), ":\n ",
                 e.what()));
    return RouterResultCode::InternalError;
  }

  bool const ok = code == RouterResultCode::NoError || code == RouterResultCode::HasWarnings;
  if (ok)
  {
    if (fullBuild && !needAlternatives && m_vehicleType != VehicleType::Car)
    {
      m_variants.clear();
      m_activeVariant = 0;
    }
    if (m_vehicleType == VehicleType::Car)
      route.SetVoltPick(MakeRoutePick(m_activeStrategy, m_activeAvoidTolls, m_activePenalized.get()));
    result.MakeFrom(GetName(), std::move(route));
    result.m_voltTripId = m_vehicleType == VehicleType::Car && m_trip ? m_trip->m_id : 0;
  }
  if (auto request = std::exchange(m_inlineAlternatives, std::nullopt); request && ok)
  {
    // Same request state as the search above (the guard cleared it).
    m_requestRoutingOptions = request->m_options;
    SCOPE_GUARD(clearRequest, [this]
    {
      ClearRouteCalculationState();
      m_requestRoutingOptions.reset();
    });
    std::optional<m2::PointD> activeMidpoint;
    std::vector<RouteBase> extra;
    AddAlternatives(*request, delegate, extra, activeMidpoint);
    if (activeMidpoint)
      result.m_routes.front().SetDiffMidpoint(*activeMidpoint);
    for (auto & r : extra)
      result.m_routes.push_back(std::move(r));
  }

  return code;
}

// static
volt::RoutePick IndexRouter::MakeRoutePick(RoadRoutingStrategy strategy, bool avoidTolls, Corridor const * penalized)
{
  return {avoidTolls, strategy != RoadRoutingStrategy::Normal,
          penalized ? std::make_optional(penalized->m_from) : std::nullopt, penalized ? penalized->m_by : std::nullopt};
}

void IndexRouter::FindActiveCorridor(m2::PointD const & start, m2::PointD const & finish,
                                     RouterDelegate const & delegate)
{
  auto const from = m_activePenalized->m_from;
  auto const by = m_activePenalized->m_by;
  auto const build = [&](m2::PointD const & point) -> std::optional<Route>
  {
    Route route;
    auto const code =
        DoCalculateRoute(Checkpoints(point, finish), m2::PointD::Zero() /* startDirection */, delegate, route);
    m_lastRoute.reset();
    m_lastFakeEdges.reset();
    if (delegate.IsCancelled() || (code != RouterResultCode::NoError && code != RouterResultCode::HasWarnings))
      return {};
    return route;
  };
  auto const goesBy = [&by](std::optional<Route> const & route)
  {
    double const nearby = mercator::RectByCenterXYAndSizeInMeters(*by, 50.0).SizeX() / 2;
    return route && route->GetPoly().CalcMinSquaredDistance(*by).first < nearby * nearby;
  };

  auto first = build(from);
  if (!first && by && !delegate.IsCancelled())
  {
    // No road left where the trip started (its map removed): the two routes are told apart from the car on.
    first = build(start);
    if (goesBy(first))
      return;  // The best one from here is the picked one: nothing to make dearer.
    if (first)
    {
      m_estimator->SetVoltPenalizedSegments(GetVoltSegmentKeys(*first), kVoltSecondRoutePenalty);
      // Neither goes there, the car is past it: dearer roads would only send it on a third route.
      if (!goesBy(build(start)))
        first.reset();
    }
  }
  if (delegate.IsCancelled())
    return;  // The next request of this trip does it.
  if (first)
  {
    m_activePenalized = std::make_shared<Corridor const>(Corridor{from, by, GetVoltSegmentKeys(*first)});
    return;
  }
  LOG(LWARNING, ("VoltNav: the second toll-free route is not found again"));
  m_activePenalized.reset();
}

void IndexRouter::DropAlternatives()
{
  if (!m_pendingAlternatives)
    return;
  m_pendingAlternatives.reset();
  ClearRouteCalculationState();
  // The next request for this trip looks for them again.
  m_trip.reset();
}

void IndexRouter::SuspendAlternatives()
{
  if (m_pendingAlternatives)
    ClearRouteCalculationState();
}

RouterResultCode IndexRouter::CalculateAlternatives(RouterDelegate const & delegate, RoutesResult & result)
{
  if (!m_pendingAlternatives)
    return RouterResultCode::NoError;
  // A copy: a request for the same trip (stops added) cancels this search and keeps it for after its route.
  auto const request = m_pendingAlternatives;
  result.m_routesId = request->m_tripId;
  result.m_voltTripId = request->m_tripId;
  try
  {
    m_requestRoutingOptions = request->m_options;
    m_estimator->SetNavigationProfile(request->m_profile, request->m_avoidMinorRoads);
    m_estimator->SetVoltAvoidAreas(m_previousAvoidAreas);
    SCOPE_GUARD(clearRequest, [this]
    {
      ClearRouteCalculationState();
      m_requestRoutingOptions.reset();
    });
    std::vector<RouteBase> extra;
    AddAlternatives(*request, delegate, extra, result.m_voltActiveDiffMidpoint);
    if (delegate.IsCancelled())
    {
      m_variants.resize(1);
      return RouterResultCode::Cancelled;
    }
    // The trip's variants, its direct route first.
    result.m_routes.emplace_back(static_cast<RouteBase const &>(request->m_active));
    if (result.m_voltActiveDiffMidpoint)
      result.m_routes.front().SetDiffMidpoint(*result.m_voltActiveDiffMidpoint);
    for (auto & r : extra)
      result.m_routes.push_back(std::move(r));
  }
  catch (RootException const & e)
  {
    LOG(LERROR, ("Can't find alternatives:", e.what()));
    m_pendingAlternatives.reset();
    m_variants.resize(1);
    // The trip has one route: said, or the app would wait for the others for ever.
    result.m_routes.clear();
    result.m_routes.emplace_back(static_cast<RouteBase const &>(request->m_active));
    return RouterResultCode::InternalError;
  }
  m_pendingAlternatives.reset();
  return RouterResultCode::NoError;
}

void IndexRouter::AddAlternatives(AlternativesRequest const & request, RouterDelegate const & delegate,
                                  std::vector<RouteBase> & extra, std::optional<m2::PointD> & activeMidpoint)
{
  auto const & checkpoints = request.m_checkpoints;
  auto const & startDirection = request.m_startDirection;
  Route const & active = request.m_active;
  auto const isOk = [](RouterResultCode c)
  { return c == RouterResultCode::NoError || c == RouterResultCode::HasWarnings; };

  // VoltNav: a car route through a stop the app added keeps the variants of the direct trip (the app's).
  if (m_vehicleType == VehicleType::Car && checkpoints.GetPoints().size() > 2)
    return;

  // The routes to show after the active one, each with the variant to rebuild when the user follows it.
  struct Shown
  {
    Route m_route;
    Variant m_variant;
  };
  std::vector<Shown> shown;

  // The searches below overwrite the active route's adjust-cache: keep it.
  auto savedLastRoute = std::move(m_lastRoute);
  auto savedLastFakeEdges = std::move(m_lastFakeEdges);
  SCOPE_GUARD(restoreActive, [&]
  {
    m_estimator->SetStrategy(m_activeStrategy, !m_guides.IsActive() /* tightHeuristicAllowed */);
    m_estimator->SetTransitAltFactors(1.0, 0.0);
    m_estimator->SetVoltPenalizedSegments({}, 1.0);
    m_lastRoute = std::move(savedLastRoute);
    m_lastFakeEdges = std::move(savedLastFakeEdges);
  });
  auto const search = [&](Variant variant) -> std::optional<Shown>
  {
    Route r;
    auto const c = DoCalculateRoute(checkpoints, startDirection, delegate, r);
    variant.m_route = std::move(m_lastRoute);
    variant.m_fakeEdges = std::move(m_lastFakeEdges);
    if (!isOk(c) || !r.IsValid())
      return std::nullopt;
    return Shown{std::move(r), std::move(variant)};
  };

  // Compute an alternative alongside the active route, only within a reasonable distance budget — the alternative
  // search costs about 0.5-1x of the normal one (measured; the tight DistanceBiased heuristic keeps it cheap, see
  // EdgeEstimator::CalcHeuristic). Non-transit profiles get the route of the other strategy; transit gets a
  // less-walking / fewer-transfers alternative (e.g. a direct bus instead of subway + walk).
  double const crowM = mercator::DistanceOnEarth(checkpoints.GetStart(), checkpoints.GetFinish());
  if (delegate.IsCancelled() || (m_vehicleType != VehicleType::Car && crowM > 100'000.0))
    return;

  // VoltNav route choice (volt_route_choice.hpp): a car route with tolls the user did not exclude gets two toll-free
  // routes instead of the other-strategy alternative, so the driver sees what the tolls gain. Only from the default
  // variant: once the user picked a route, rebuilds keep it.
  auto const hasToll = [](Route const & route)
  {
    double prevM = 0.0;
    for (auto const & rs : route.GetRouteSegments())
    {
      double const endM = rs.GetDistFromBeginningMeters();
      if (endM > prevM && rs.GetRoadTypes().Has(RoutingOptions::Road::Toll))
        return true;
      prevM = endM;
    }
    return false;
  };
  bool const tollChoice = m_vehicleType == VehicleType::Car && !request.m_userAvoidsTolls && !m_activeAvoidTolls &&
                          m_activeStrategy == RoadRoutingStrategy::Normal && hasToll(active);
  auto const budget = m_vehicleType == VehicleType::Car ? volt::GetAlternativesBudget(crowM, tollChoice)
                                                        : volt::AlternativesBudget::All;
  if (budget == volt::AlternativesBudget::None)
    return;
  if (tollChoice)
  {
    m_requestRoutingOptions->Add(RoutingOptions::Road::Toll);
    SCOPE_GUARD(restoreTolls, [&] { m_requestRoutingOptions->Remove(RoutingOptions::Road::Toll); });
    m_estimator->SetStrategy(RoadRoutingStrategy::Normal, !m_guides.IsActive() /* tightHeuristicAllowed */);
    std::vector<Shown> tollFreeShown;
    if (auto first = search({RoadRoutingStrategy::Normal, true /* avoidTolls */, nullptr, nullptr}))
    {
      // Second toll-free route, really different: the same search with the first one's roads made dearer
      // (penalty method). Its ETA stays real; ChooseRoutes decides if it is worth showing. Rebuilt without the
      // penalty: its adjust-cache keeps it while the driver follows it, a full rebuild after leaving it gives the
      // best toll-free route from there.
      tollFreeShown.push_back(std::move(*first));
      if (budget == volt::AlternativesBudget::All && !delegate.IsCancelled())
      {
        auto const penalized = std::make_shared<Corridor>(
            Corridor{checkpoints.GetStart(), {}, GetVoltSegmentKeys(tollFreeShown.front().m_route)});
        m_estimator->SetVoltPenalizedSegments(penalized->m_segments, kVoltSecondRoutePenalty);
        if (auto second = search({RoadRoutingStrategy::Normal, true /* avoidTolls */, nullptr, nullptr, penalized}))
        {
          penalized->m_by = second->m_route.FindMaxDiffMidpoint(tollFreeShown.front().m_route.GetRouteSegments());
          tollFreeShown.push_back(std::move(*second));
        }
        m_estimator->SetVoltPenalizedSegments({}, 1.0);
      }
    }
    // The active route stays first regardless of ChooseRoutes' toll recommendation. A single
    // toll-free result always qualifies. Only two results need ETA and overlap comparisons.
    if (tollFreeShown.size() < 2)
      shown = std::move(tollFreeShown);
    else
    {
      std::vector<volt::RouteCandidate> tollFree;
      for (auto const & s : tollFreeShown)
        tollFree.push_back(MakeTollFreeCandidate(s.m_route));
      for (auto const & c : volt::ChooseRoutes(tollFree, {}))
        shown.push_back(std::move(tollFreeShown[c.m_idx]));
    }
  }
  else if (m_vehicleType == VehicleType::Car && !request.m_userAvoidsTolls && m_activeAvoidTolls)
  {
    // The toll-free route picked on the way (see Trip::m_driven): the one with tolls stays on offer.
    m_requestRoutingOptions->Remove(RoutingOptions::Road::Toll);
    SCOPE_GUARD(restoreTolls, [&] { m_requestRoutingOptions->Add(RoutingOptions::Road::Toll); });
    m_estimator->SetStrategy(RoadRoutingStrategy::Normal, !m_guides.IsActive() /* tightHeuristicAllowed */);
    m_estimator->SetVoltPenalizedSegments({}, 1.0);
    if (auto tolled = search({RoadRoutingStrategy::Normal, false /* avoidTolls */, nullptr, nullptr}))
      shown.push_back(std::move(*tolled));
  }
  else
  {
    if (m_vehicleType == VehicleType::Transit)
    {
      // Rewrite walking weights and add a boarding penalty for the alternative route.
      m_estimator->SetTransitAltFactors(kTransitAltWalkFactor, kTransitAltBoardingPenaltyS);
    }
    else
    {
      // Guides edges are priced at max speed (see SetGuidesGraphParams call below), above the
      // DistanceBiased cap, so the tighter heuristic is only valid without attached guides.
      m_estimator->SetStrategy(OtherStrategy(m_activeStrategy), !m_guides.IsAttached() /* tightHeuristicAllowed */);
    }
    // Transit keeps the default weights for its rebuilds (see SwapAltRouteToActive).
    if (auto alt = search({m_vehicleType == VehicleType::Transit ? m_activeStrategy : OtherStrategy(m_activeStrategy),
                           m_activeAvoidTolls, nullptr, nullptr});
        alt && IsAlternativeEtaAcceptable(m_vehicleType, active.GetTotalTimeSec(), alt->m_route.GetTotalTimeSec()))
      shown.push_back(std::move(*alt));
  }

  // Calculate middle point of the longest length-diff part of each alternative and of the active route.
  // Transit is distinguished by fake transit (subway/bus) segments, so compare by geometry;
  // road vehicles compare by real-road feature identity. An alternative equal to the active route is not shown.
  auto const diffMidpoint = [this](RouteBase const & r, RouteBase const & other)
  {
    return m_vehicleType == VehicleType::Transit ? r.FindMaxDiffMidpointByGeometry(other.GetRouteSegments())
                                                 : r.FindMaxDiffMidpoint(other.GetRouteSegments());
  };
  for (auto & s : shown)
  {
    auto const p = diffMidpoint(s.m_route, active);
    if (!p)
      continue;
    s.m_route.SetDiffMidpoint(*p);
    if (m_vehicleType == VehicleType::Car)
      s.m_route.SetVoltPick(
          MakeRoutePick(s.m_variant.m_strategy, s.m_variant.m_avoidTolls, s.m_variant.m_penalized.get()));
    if (extra.empty())
      activeMidpoint = diffMidpoint(active, s.m_route);
    extra.emplace_back(std::move(static_cast<RouteBase &>(s.m_route)));
    m_variants.push_back(std::move(s.m_variant));
  }
}

std::vector<Segment> IndexRouter::GetBestOutgoingSegments(m2::PointD const & checkpoint, WorldGraph & graph)
{
  bool dummy = false;
  std::vector<Segment> segments;

  PointsOnEdgesSnapping snapping(*this, graph);
  snapping.FindBestSegments(checkpoint, m2::PointD::Zero() /* startDirection */, true /* isOutgoing */, segments,
                            dummy);

  return segments;
}

bool IndexRouter::GetBestOutgoingEdges(m2::PointD const & checkpoint, WorldGraph & graph, std::vector<Edge> & edges)
{
  bool dummy = false;
  PointsOnEdgesSnapping snapping(*this, graph);
  return snapping.FindBestEdges(checkpoint, m2::PointD::Zero() /* startDirection */, true /* isOutgoing */,
                                FeaturesRoadGraph::kClosestEdgesRadiusM, edges, dummy);
}

void IndexRouter::AppendPartsOfReal(LatLonWithAltitude const & point1, LatLonWithAltitude const & point2,
                                    uint32_t & startIdx, ConnectionToOsm & link)
{
  uint32_t const fakeFeatureId = FakeFeatureIds::kIndexGraphStarterId;

  FakeVertex vertexForward(m_guides.GetMwmId(), point1 /* from */, point2 /* to */, FakeVertex::Type::PartOfReal);

  FakeVertex vertexBackward(m_guides.GetMwmId(), point2 /* from */, point1 /* to */, FakeVertex::Type::PartOfReal);

  link.m_partsOfReal.emplace_back(vertexForward, Segment(kFakeNumMwmId, fakeFeatureId, startIdx++, true /* forward */));
  link.m_partsOfReal.emplace_back(vertexBackward,
                                  Segment(kFakeNumMwmId, fakeFeatureId, startIdx++, true /* forward */));
}

void IndexRouter::ConnectCheckpointsOnGuidesToOsm(CheckpointsGeometry const & checkpoints, WorldGraph & graph)
{
  for (size_t checkpointIdx = 0; checkpointIdx < checkpoints.size(); ++checkpointIdx)
  {
    if (!m_guides.IsCheckpointAttached(checkpointIdx))
      continue;

    if (m_guides.FitsForDirectLinkToGuide(checkpointIdx, checkpoints.size()))
      continue;

    // Projection of this checkpoint is not connected to OSM.
    if (m_guides.GetOsmConnections(checkpointIdx).empty())
      continue;

    auto const & checkpoint = checkpoints[checkpointIdx];
    auto const & bestSegmentsOsm = GetBestOutgoingSegments(checkpoint, graph);
    if (bestSegmentsOsm.empty())
      continue;

    m_guides.OverwriteFakeEnding(checkpointIdx, MakeFakeEnding(bestSegmentsOsm, checkpoint, graph));
  }
}

uint32_t IndexRouter::ConnectTracksOnGuidesToOsm(CheckpointsGeometry const & checkpoints, WorldGraph & graph)
{
  uint32_t segmentIdx = 0;

  for (size_t checkpointIdx = 0; checkpointIdx < checkpoints.size(); ++checkpointIdx)
  {
    auto osmConnections = m_guides.GetOsmConnections(checkpointIdx);

    if (osmConnections.empty())
      continue;

    bool foundSegmentsForProjection = false;
    for (auto & link : osmConnections)
    {
      geometry::PointWithAltitude const & proj = link.m_projectedPoint;

      auto const & segmentsProj = GetBestOutgoingSegments(proj.GetPoint(), graph);
      if (segmentsProj.empty())
        continue;

      if (link.m_fromCheckpoint)
        foundSegmentsForProjection = true;

      auto newFakeEndingProj = MakeFakeEnding(segmentsProj, proj.GetPoint(), graph);

      if (link.m_fakeEnding.m_projections.empty())
        link.m_fakeEnding = newFakeEndingProj;
      else
        GuidesConnections::ExtendFakeEndingProjections(newFakeEndingProj, link.m_fakeEnding);

      LatLonWithAltitude const loopPoint = link.m_loopVertex.GetJunctionTo();

      if (!(loopPoint == link.m_realFrom))
        AppendPartsOfReal(link.m_realFrom, loopPoint, segmentIdx, link);

      if (!(loopPoint == link.m_realTo))
        AppendPartsOfReal(loopPoint, link.m_realTo, segmentIdx, link);
    }
    if (foundSegmentsForProjection)
      m_guides.UpdateOsmConnections(checkpointIdx, osmConnections);
    else
      m_guides.UpdateOsmConnections(checkpointIdx, {});
  }
  return segmentIdx;
}

void IndexRouter::AddGuidesOsmConnectionsToGraphStarter(size_t checkpointIdxFrom, size_t checkpointIdxTo,
                                                        IndexGraphStarter & starter)
{
  auto linksFrom = m_guides.GetOsmConnections(checkpointIdxFrom);
  auto linksTo = m_guides.GetOsmConnections(checkpointIdxTo);
  for (auto const & link : linksTo)
  {
    auto it = std::find_if(linksFrom.begin(), linksFrom.end(), [&link](ConnectionToOsm const & cur)
    {
      return link.m_fakeEnding.m_originJunction == cur.m_fakeEnding.m_originJunction &&
             link.m_fakeEnding.m_projections == cur.m_fakeEnding.m_projections &&
             link.m_realSegment == cur.m_realSegment && link.m_realTo == cur.m_realTo;
    });

    if (it == linksFrom.end())
      linksFrom.push_back(link);
  }

  for (auto & connOsm : linksFrom)
  {
    if (connOsm.m_fakeEnding.m_projections.empty())
      continue;

    starter.AddEnding(connOsm.m_fakeEnding);

    starter.ConnectLoopToGuideSegments(connOsm.m_loopVertex, connOsm.m_realSegment, connOsm.m_realFrom,
                                       connOsm.m_realTo, connOsm.m_partsOfReal);
  }
}

RouterResultCode IndexRouter::DoCalculateRoute(Checkpoints const & checkpoints, m2::PointD const & startDirection,
                                               RouterDelegate const & delegate, Route & route)
{
  m_lastRoute.reset();

  TrafficStash::Guard guard(m_trafficStash);
  std::unique_ptr<WorldGraph> graph = MakeWorldGraph();

  std::vector<Segment> segments;

  // MwmId used for guides segments in RedressRoute().
  {
    NumMwmId guidesMwmId = kFakeNumMwmId;
    platform::CountryFile const country(m_countryFileFn(checkpoints.GetStart()));
    if (!country.IsEmpty())
      guidesMwmId = m_numMwmIds->GetId(country);

    m_guides.SetGuidesGraphParams(guidesMwmId, m_estimator->GetMaxWeightSpeedMpS());
    m_guides.ConnectToGuidesGraph(checkpoints.GetPoints());
  }

  uint32_t const startIdx = ConnectTracksOnGuidesToOsm(checkpoints.GetPoints(), *graph);
  ConnectCheckpointsOnGuidesToOsm(checkpoints.GetPoints(), *graph);

  size_t subrouteSegmentsBegin = 0;
  std::vector<Route::SubrouteAttrs> subroutes;
  PushPassedSubroutes(checkpoints, subroutes);

  std::unique_ptr<IndexGraphStarter> starter;

  auto progress = std::make_shared<AStarProgress>();
  double const checkpointsLength = checkpoints.GetSummaryLengthBetweenPointsMeters();

  PointsOnEdgesSnapping snapping(*this, *graph);
  std::set<std::string> avoidedClosures;
  size_t const subroutesCount = checkpoints.GetNumSubroutes();
  for (size_t i = checkpoints.GetPassedIdx(); i < subroutesCount; ++i)
  {
    auto const & startCheckpoint = checkpoints.GetPoint(i);
    auto const & finishCheckpoint = checkpoints.GetPoint(i + 1);

    FakeEnding startFakeEnding = m_guides.GetFakeEnding(i);
    FakeEnding finishFakeEnding = m_guides.GetFakeEnding(i + 1);

    bool isStartSegmentStrictForward = (m_vehicleType == VehicleType::Car);
    if (startFakeEnding.m_projections.empty() || finishFakeEnding.m_projections.empty())
    {
      bool const isFirstSubroute = (i == checkpoints.GetPassedIdx());
      bool const isLastSubroute = (i == subroutesCount - 1);

      bool startIsCodirectional = false;
      switch (snapping.Snap(startCheckpoint, finishCheckpoint, startDirection, startFakeEnding, finishFakeEnding,
                            startIsCodirectional))
      {
      case 1: return RouterResultCode::StartPointNotFound;
      case 2: return isLastSubroute ? RouterResultCode::EndPointNotFound : RouterResultCode::IntermediatePointNotFound;
      }

      if (isFirstSubroute)
        isStartSegmentStrictForward = startIsCodirectional;
    }

    GateAccessesT startGateAccesses;
    GateAccessesT finishGateAccesses;
    if (m_vehicleType == VehicleType::Transit)
    {
      if (auto * transitGraph = dynamic_cast<TransitWorldGraph *>(graph.get()))
      {
        double constexpr kGateConnectRadiusM = 150.0;
        auto const collect =
            [&](FakeEnding & ending, m2::PointD const & checkpoint, bool isStart, GateAccessesT & gates)
        {
          if (ending.m_projections.empty())
            return;
          auto const mwmId = ending.m_projections.front().m_segment.GetMwmId();
          transitGraph->GetGatesNear(mwmId, checkpoint, kGateConnectRadiusM, isStart /* isEnter */, gates);
          for (auto const & gate : gates)
          {
            auto const & projection = gate.m_projection;
            if (!base::IsExist(ending.m_projections, projection))
              ending.m_projections.push_back(projection);
          }
        };
        collect(startFakeEnding, startCheckpoint, true /* isStart / entrance gates */, startGateAccesses);
        collect(finishFakeEnding, finishCheckpoint, false /* finish / exit gates */, finishGateAccesses);
      }
    }

    SetServiceEndings(startFakeEnding, &finishFakeEnding, *graph);

    uint32_t const fakeNumerationStart = starter ? starter->GetNumFakeSegments() + startIdx : startIdx;
    IndexGraphStarter subrouteStarter(startFakeEnding, finishFakeEnding, fakeNumerationStart,
                                      isStartSegmentStrictForward, *graph);

    if (m_guides.IsAttached())
    {
      subrouteStarter.SetGuides(m_guides.GetGuidesGraph());
      AddGuidesOsmConnectionsToGraphStarter(i, i + 1, subrouteStarter);
    }

    // Nearby gates are normal start/finish snapping candidates now; connect those candidate
    // projections to their transit board/alight segments.
    subrouteStarter.ConnectGateAccessesToTransit(startGateAccesses, true /* isStart */);
    subrouteStarter.ConnectGateAccessesToTransit(finishGateAccesses, false /* isStart */);

    std::vector<Segment> subroute;
    double contributionCoef = kAlmostZeroContribution;
    if (!AlmostEqualAbs(checkpointsLength, 0.0, 1e-5))
      contributionCoef = mercator::DistanceOnEarth(startCheckpoint, finishCheckpoint) / checkpointsLength;

    AStarSubProgress subProgress(mercator::ToLatLon(startCheckpoint), mercator::ToLatLon(finishCheckpoint),
                                 contributionCoef);
    progress->AppendSubProgress(subProgress);
    SCOPE_GUARD(eraseProgress, [&progress]() { progress->PushAndDropLastSubProgress(); });

    auto const result =
        CalculateSubroute(checkpoints, i, delegate, progress, subrouteStarter, subroute, m_guides.IsAttached());

    if (result != RouterResultCode::NoError)
      return result;

    // VoltNav: a route that runs on a reported closure is built again with the closed pieces priced as
    // a strict avoid area. Without closure on the way nothing changes, and a closed destination stays reachable.
    if (auto const crossed = m_voltClosures.ClosuresOn(subroute); !crossed.empty())
    {
      LOG(LINFO, ("VoltNav: route on closures", crossed, ", building it around them"));
      std::vector<Segment> around;
      m_estimator->SetVoltClosures(&m_voltClosures);
      auto const aroundResult =
          CalculateSubroute(checkpoints, i, delegate, progress, subrouteStarter, around, m_guides.IsAttached());
      m_estimator->SetVoltClosures(nullptr);
      if (aroundResult == RouterResultCode::Cancelled)
        return aroundResult;
      if (aroundResult == RouterResultCode::NoError)
      {
        auto const still = m_voltClosures.ClosuresOn(around);
        for (auto const & id : crossed)
          if (!still.contains(id))
            avoidedClosures.insert(id);
        subroute = std::move(around);
      }
    }

    IndexGraphStarter::CheckValidRoute(subroute);

    segments.insert(segments.end(), subroute.begin(), subroute.end());

    size_t const subrouteSegmentsEnd = segments.size();
    // The edges adjacent to the two synthetic endpoints carry the selected projections.
    auto const routeStart = WithProjectionAltitude(subrouteStarter.GetStartJunction(),
                                                   subrouteStarter.GetJunction(subroute[1], true /* front */));
    auto const routeFinish =
        WithProjectionAltitude(subrouteStarter.GetFinishJunction(),
                               subrouteStarter.GetJunction(subroute[subroute.size() - 2], false /* front */));
    subroutes.emplace_back(routeStart, routeFinish, subrouteSegmentsBegin, subrouteSegmentsEnd);
    if (i + 1 == subroutesCount)
    {
      // The edge before the synthetic finish ends on the projection on the road.
      auto const onRoad = subrouteStarter.GetJunction(subroute[subroute.size() - 2], false /* front */).GetLatLon();
      Route::VoltArrival arrival;
      arrival.m_shiftM = ms::DistanceOnEarth(mercator::ToLatLon(finishCheckpoint), onRoad);
      arrival.m_closedNow = snapping.FinishClosedNow();
      route.SetVoltArrival(arrival);
    }
    subrouteSegmentsBegin = subrouteSegmentsEnd;

    // For every subroute except for the first one the last real segment is used as a next start segment.
    // It's implemented this way to prevent jumping from one road to another one using a via point.
    Segment nextSegment;
    CHECK(GetLastRealOrPart(subrouteStarter, subroute, nextSegment), ("No real or part of real segments in route."));
    snapping.SetNextStartSegment(nextSegment);

    if (!starter)
      starter = std::make_unique<IndexGraphStarter>(std::move(subrouteStarter));
    else
      starter->Append(FakeEdgesContainer(std::move(subrouteStarter)));
  }

  route.SetSubroutes(std::move(subroutes), checkpoints.GetPassedIdx());
  route.SetVoltAvoidedClosures({avoidedClosures.begin(), avoidedClosures.end()});

  IndexGraphStarter::CheckValidRoute(segments);

  // TODO (@gmoryes) https://jira.mail.ru/browse/MAPSME-10694
  //  We should do RedressRoute for each subroute separately.
  auto redressResult = RedressRoute(segments, delegate.GetCancellable(), *starter, route);
  if (redressResult != RouterResultCode::NoError)
    return redressResult;

  LOG(LINFO, ("Route length:", route.GetTotalDistanceMeters(), "meters. ETA:", route.GetTotalTimeSec(), "seconds."));

  m_lastRoute = std::make_unique<SegmentedRoute>(checkpoints.GetStart(), checkpoints.GetFinish(), route.GetSubroutes());
  m_lastRoute->SaveVoltFacts(route);
  for (Segment const & segment : segments)
    m_lastRoute->AddStep(segment, mercator::FromLatLon(starter->GetPoint(segment, true /* front */)));

  m_lastFakeEdges = std::make_unique<FakeEdgesContainer>(std::move(*starter));

  return RouterResultCode::NoError;
}

std::vector<Segment> ProcessJoints(std::vector<JointSegment> const & jointsPath,
                                   IndexGraphStarterJoints<IndexGraphStarter> & jointStarter)
{
  CHECK(!jointsPath.empty(), ());

  std::vector<Segment> path;
  for (auto const & joint : jointsPath)
  {
    std::vector<Segment> jointPath = jointStarter.ReconstructJoint(joint);
    if (jointPath.empty())
      continue;

    if (path.empty())
    {
      path = std::move(jointPath);
      continue;
    }

    auto begIter = jointPath.begin();
    if (path.back() == jointPath.front())
      ++begIter;
    path.insert(path.end(), begIter, jointPath.end());
  }

  return path;
}

RouterResultCode IndexRouter::CalculateSubroute(Checkpoints const & checkpoints, size_t subrouteIdx,
                                                RouterDelegate const & delegate,
                                                std::shared_ptr<AStarProgress> const & progress,
                                                IndexGraphStarter & starter, std::vector<Segment> & subroute,
                                                bool guidesActive /* = false */)
{
  subroute.clear();

  SetupAlgorithmMode(starter, guidesActive);

  WorldGraphMode const mode = starter.GetGraph().GetMode();
  LOG(LINFO, ("Routing in mode:", mode));

  base::ScopedTimerWithLog timer("Route build");
  switch (mode)
  {
  case WorldGraphMode::Joints: return CalculateSubrouteJointsMode(starter, delegate, progress, subroute);
  case WorldGraphMode::NoLeaps: return CalculateSubrouteNoLeapsMode(starter, delegate, progress, subroute);
  case WorldGraphMode::LeapsOnly:
    return CalculateSubrouteLeapsOnlyMode(checkpoints, subrouteIdx, starter, delegate, progress, subroute);
  default: CHECK(false, ("Wrong WorldGraphMode here:", mode));
  }
  UNREACHABLE();
}

RouterResultCode IndexRouter::CalculateSubrouteJointsMode(IndexGraphStarter & starter, RouterDelegate const & delegate,
                                                          std::shared_ptr<AStarProgress> const & progress,
                                                          std::vector<Segment> & subroute)
{
  using JointsStarter = IndexGraphStarterJoints<IndexGraphStarter>;
  JointsStarter jointStarter(starter, starter.GetStartSegment(), starter.GetFinishSegment());

  using Visitor = JunctionVisitor<JointsStarter>;
  Visitor visitor(jointStarter, delegate, kVisitPeriod, progress);

  using Vertex = JointsStarter::Vertex;
  using Edge = JointsStarter::Edge;
  using Weight = JointsStarter::Weight;

  AStarAlgorithm<Vertex, Edge, Weight>::Params<Visitor, AStarLengthChecker> params(
      jointStarter, jointStarter.GetStartJoint(), jointStarter.GetFinishJoint(), delegate.GetCancellable(),
      std::move(visitor), AStarLengthChecker(starter));

  RoutingResult<Vertex, Weight> routingResult;
  RouterResultCode const result = FindPath<Vertex, Edge, Weight>(params, {} /* mwmIds */, routingResult);

  if (result != RouterResultCode::NoError)
    return result;

  LOG(LINFO, ("Result route weight:", routingResult.m_distance));
  subroute = ProcessJoints(routingResult.m_path, jointStarter);
  return result;
}

RouterResultCode IndexRouter::CalculateSubrouteNoLeapsMode(IndexGraphStarter & starter, RouterDelegate const & delegate,
                                                           std::shared_ptr<AStarProgress> const & progress,
                                                           std::vector<Segment> & subroute)
{
  using Vertex = IndexGraphStarter::Vertex;
  using Edge = IndexGraphStarter::Edge;
  using Weight = IndexGraphStarter::Weight;

  using Visitor = JunctionVisitor<IndexGraphStarter>;
  Visitor visitor(starter, delegate, kVisitPeriod, progress);

  AStarAlgorithm<Vertex, Edge, Weight>::Params<Visitor, AStarLengthChecker> params(
      starter, starter.GetStartSegment(), starter.GetFinishSegment(), delegate.GetCancellable(), std::move(visitor),
      AStarLengthChecker(starter));

  RoutingResult<Vertex, Weight> routingResult;
  std::set<NumMwmId> const mwmIds = starter.GetMwms();
  RouterResultCode const result = FindPath<Vertex, Edge, Weight>(params, mwmIds, routingResult);

  if (result != RouterResultCode::NoError)
    return result;

  LOG(LDEBUG, ("Result route weight:", routingResult.m_distance));
  subroute = std::move(routingResult.m_path);
  return result;
}

namespace
{
void CollapseForward_ReverseLoops(std::vector<Segment> & path)
{
  ASSERT_GREATER(path.size(), 1, ());  // was checked on empty beforehand
  for (size_t i = 1; i < path.size() - 2;)
  {
    auto const beg = path.begin() + i;
    auto const end = path.end() - 1;
    auto j = std::find(beg + 1, end, path[i].GetReversed());
    if (j != end)
      path.erase(beg, j + 1);
    else
      ++i;
  }
}
}  // namespace

RouterResultCode IndexRouter::CalculateSubrouteLeapsOnlyMode(Checkpoints const & checkpoints, size_t subrouteIdx,
                                                             IndexGraphStarter & starter,
                                                             RouterDelegate const & delegate,
                                                             std::shared_ptr<AStarProgress> const & progress,
                                                             std::vector<Segment> & subroute)
{
  using Vertex = LeapsGraph::Vertex;
  using Edge = LeapsGraph::Edge;
  using Weight = LeapsGraph::Weight;

  // Get cross-mwm routes-candidates.
  std::vector<RoutingResultT> candidates;
  std::vector<RouteWeight> candidateMidWeights;

  {
    LeapsGraph leapsGraph(starter, MwmHierarchyHandler(m_numMwmIds, m_countryParentNameGetterFn));

    AStarSubProgress leapsProgress(mercator::ToLatLon(checkpoints.GetPoint(subrouteIdx)),
                                   mercator::ToLatLon(checkpoints.GetPoint(subrouteIdx + 1)), kLeapsStageContribution);
    SCOPE_GUARD(progressGuard, [&progress]() { progress->PushAndDropLastSubProgress(); });
    progress->AppendSubProgress(leapsProgress);

    // No need to call CheckLength in cross-mwm routine, thus we avoid calling GetRoadGeometry().
    struct AlwaysTrue
    {
      bool operator()(Weight const &) const { return true; }
    };

    using Visitor = JunctionVisitor<LeapsGraph>;
    AStarAlgorithm<Vertex, Edge, Weight>::Params<Visitor, AlwaysTrue> params(
        leapsGraph, leapsGraph.GetStartSegment(), leapsGraph.GetFinishSegment(), delegate.GetCancellable(),
        Visitor(leapsGraph, delegate, kVisitPeriodForLeaps, progress), AlwaysTrue());

    params.m_badReducedWeight = [](Weight const &, Weight const &)
    {
      /// @see CrossMwmConnector::GetTransition comment.
      /// Unfortunately, reduced weight invariant in LeapsOnly mode doesn't work with the workaround above.
      return false;
    };

    // Use Feature's index as a key to avoid multiple vertices with the same feature but a bit different segment.
    using EdgeKeyT = std::array<uint32_t, 2>;
    std::vector<RoutingResultT> routes;
    std::set<EdgeKeyT> edges;
    std::set<uint32_t> keys[2];  // 0 - end vertex of the first edge; 1 - beg vertex of the last edge

    auto const getBegEnd = [](RoutingResultT const & r) -> EdgeKeyT
    {
      size_t const pathSize = r.m_path.size();
      ASSERT_GREATER(pathSize, 2, ());
      return {r.m_path[1].GetFeatureId(), r.m_path[pathSize - 2].GetFeatureId()};
    };

    /// @todo Looks like there is no big deal in this constant due to the bidirectional search.
    /// But still Zalau -> Tiburg lasts 2 minutes, so set some reasonable timeout.
    size_t constexpr kMaxVertices = 15;
    uint64_t constexpr kTimeoutMilliS = 30 * 1000;
    base::Timer timer;

    using AlgoT = AStarAlgorithm<Vertex, Edge, Weight>;
    auto const result = AlgoT().FindPathBidirectionalEx(params, [&](RoutingResultT && route)
    {
      // Take unique routes by key vertices.
      auto const be = getBegEnd(route);
      if (edges.insert(be).second)
      {
        keys[0].insert(be[0]);
        keys[1].insert(be[1]);
        routes.push_back(std::move(route));
      }

      // Stop if got needed number of vertices.
      if (keys[0].size() >= kMaxVertices && keys[1].size() >= kMaxVertices)
        return true;

      // Stop if have some routes and reached timeout.
      return (!routes.empty() && timer.ElapsedMilliseconds() > kTimeoutMilliS);
    });

    if (routes.empty() || result == AlgoT::Result::Cancelled)
      return ConvertResult<Vertex, Edge, Weight>(result);

    std::sort(routes.begin(), routes.end(),
              [](RoutingResultT const & l, RoutingResultT const & r) { return l.m_distance < r.m_distance; });

    // Additional heuristic to reduce number of candidates.
    // Group candidates by category and accept no more than *2* routes of each.
    // https://github.com/organicmaps/organicmaps/issues/2998
    // https://github.com/organicmaps/organicmaps/issues/3625
    class HighwayCategoryChecker
    {
      IndexGraphStarter const & m_starter;
      std::array<uint8_t, static_cast<uint8_t>(HighwayCategory::Unknown)> m_curr, m_upper;

    public:
      HighwayCategoryChecker(IndexGraphStarter const & starter) : m_starter(starter)
      {
        // Check Germany_Italy_Malcesine test when changing this constants.
        // 2 - max number of leaps candidates per highway category.
        // Total number of candidates will be definitely less than 2 * size(HighwayCategory).
        m_curr.fill(0);
        m_upper.fill(2);
      }
      bool operator()(Segment const & seg)
      {
        HighwayCategory const cat = m_starter.GetHighwayCategory(seg);
        if (cat == HighwayCategory::Unknown)
          return false;

        uint8_t const idx = static_cast<uint8_t>(cat);
        ASSERT_LESS(idx, m_curr.size(), ());
        return ++m_curr[idx] <= m_upper[idx];
      }
    };

    keys[0].clear();
    keys[1].clear();
    HighwayCategoryChecker checkers[2] = {starter, starter};

    for (auto & r : routes)
    {
      Segment const * be[] = {&r.m_path[1], &r.m_path[r.m_path.size() - 2]};
      for (uint8_t idx = 0; idx < 2; ++idx)
      {
        if (keys[idx].insert(be[idx]->GetFeatureId()).second && checkers[idx](*be[idx]))
        {
          uint8_t const nextIdx = (idx + 1) % 2;
          keys[nextIdx].insert(be[nextIdx]->GetFeatureId());
          checkers[nextIdx](*be[nextIdx]);

          candidates.push_back(std::move(r));
          break;
        }
      }
    }

    LOG(LINFO, ("Filtered candidates count =", candidates.size()));
    candidateMidWeights.reserve(candidates.size());
    for (auto & c : candidates)
    {
      CollapseForward_ReverseLoops(c.m_path);
      candidateMidWeights.push_back(leapsGraph.CalcMiddleCrossMwmWeight(c.m_path));
    }
  }

  // Purge cross-mwm-graph cache memory before calculating subroutes for each MWM.
  // CrossMwmConnector takes a lot of memory with its weights matrix now.
  starter.GetGraph().GetCrossMwmGraph().Purge();

  RoutesCalculator calculator(starter, delegate);
  // VoltNav: estimated weights of the candidates, to refine the closest ones and keep the really best.
  std::vector<std::pair<RouteWeight, size_t>> estimates;

  {
    SCOPE_GUARD(progressGuard, [&progress]() { progress->PushAndDropLastSubProgress(); });
    progress->AppendSubProgress(AStarSubProgress(kCandidatesStageContribution));
    double const candidateContribution = kCandidatesStageContribution / (2 * candidates.size());

    // Select best candidate by calculating start/end sub-routes and using candidateMidWeights.
    for (size_t i = 0; i < candidates.size(); ++i)
    {
      auto const & c = candidates[i];
      LOG(LDEBUG, ("Process leaps:", c.m_distance, c.m_path));

      size_t const sz = c.m_path.size();
      auto const * r1 = calculator.Calc2Times(c.m_path[0], c.m_path[1], progress, candidateContribution);
      auto const * r2 = calculator.Calc2Times(c.m_path[sz - 2], c.m_path[sz - 1], progress, candidateContribution);

      if (r1 && r2)
        estimates.emplace_back(r1->m_distance + candidateMidWeights[i] + r2->m_distance, i);
    }
  }

  SCOPE_GUARD(progressGuard, [&progress]() { progress->PushAndDropLastSubProgress(); });
  progress->AppendSubProgress(AStarSubProgress(1 - kLeapsStageContribution - kCandidatesStageContribution));

  if (estimates.empty())
    return RouterResultCode::RouteNotFound;

  // VoltNav: the middle of a candidate is estimated with precomputed cross-mwm weights, which can be off by
  // more than the gap between the best candidates (z1-110: +28 km, +158 s). Build the candidates whose
  // estimate is close to the best one and keep the lightest real route.
  size_t constexpr kMaxRefinedCandidates = 3;
  double constexpr kRefineMargin = 1.03;
  std::sort(estimates.begin(), estimates.end(), [](auto const & l, auto const & r) { return l.first < r.first; });
  size_t refinedCount = 1;
  while (refinedCount < estimates.size() && refinedCount < kMaxRefinedCandidates &&
         estimates[refinedCount].first.GetWeight() <= estimates[0].first.GetWeight() * kRefineMargin)
  {
    ++refinedCount;
  }
  RoutingResultT result;
  for (size_t k = 0; k < refinedCount; ++k)
  {
    // Each refined candidate gets its share of this stage: the progress must not pass kMaxPercent.
    progress->AppendSubProgress(AStarSubProgress(1.0 / refinedCount));
    SCOPE_GUARD(refineGuard, [&progress]() { progress->PushAndDropLastSubProgress(); });
    RoutingResultT refined;
    ProcessLeapsJoints(candidates[estimates[k].second].m_path, starter, progress, calculator, refined);
    if (!refined.Empty() && (result.Empty() || refined.m_distance < result.m_distance))
      result = std::move(refined);
  }

  if (result.Empty())
  {
    // VoltNav: precomputed leaps ignore the roads the driver avoids, so with "no motorway" every candidate can
    // run through a motorway that cannot be rebuilt (Paris-Macon). Search the real graph rather than fail.
    if (!m_requestRoutingOptions || m_requestRoutingOptions->GetOptions() == 0 || delegate.IsCancelled())
      return RouterResultCode::RouteNotFound;
    LOG(LINFO, ("VoltNav: no leaps candidate without the avoided roads, searching the whole graph"));
    starter.GetGraph().SetMode(WorldGraphMode::Joints);
    return CalculateSubrouteJointsMode(starter, delegate, progress, subroute);
  }

  LOG(LDEBUG, ("Result route weight:", result.m_distance));

  /// @todo This routine is buggy and should be revised, I'm not sure if it's still needed ...
  /// Russia_UseDonMotorway test coordinates makes valid route until this point, but LeapsPostProcessor
  /// adds highway=service detour in this coordinates (53.8782154, 38.0483006) instead of keeping "Дон" motorway.
  //  LeapsPostProcessor leapsPostProcessor(result.m_path, starter);
  //  subroute = leapsPostProcessor.GetProcessedPath();
  subroute = std::move(result.m_path);

  return RouterResultCode::NoError;
}

void IndexRouter::SetServiceEndings(FakeEnding const & start, FakeEnding const * finish, WorldGraph & graph)
{
  // Only the car routing has the turn penalty, see EdgeEstimator::GetTurnPenaltyFactor().
  if (m_vehicleType != VehicleType::Car)
    return;

  auto const getServiceEnding = [&graph](FakeEnding const * ending) -> std::optional<ms::LatLon>
  {
    if (!ending || ending->m_projections.empty())
      return {};

    // The projections are sorted by the distance to the ending.
    auto const & segment = ending->m_projections.front().m_segment;
    if (IndexGraphStarter::IsGuidesSegment(segment))
      return {};

    auto const type = graph.GetIndexGraph(segment.GetMwmId()).GetRoadGeometry(segment.GetFeatureId()).GetHighwayType();
    if (!type || !IsServiceOrLivingStreet(*type))
      return {};
    return ending->m_originJunction.GetLatLon();
  };
  m_estimator->SetServiceEndings({getServiceEnding(&start), getServiceEnding(finish)});
}

RouterResultCode IndexRouter::AdjustRoute(Checkpoints const & checkpoints, m2::PointD const & startDirection,
                                          RouterDelegate const & delegate, Route & route)
{
  base::Timer timer;
  TrafficStash::Guard guard(m_trafficStash);
  auto graph = MakeWorldGraph();
  graph->SetMode(WorldGraphMode::NoLeaps);

  std::vector<Segment> startSegments;
  m2::PointD const & pointFrom = checkpoints.GetPointFrom();
  bool bestSegmentIsAlmostCodirectional = false;
  PointsOnEdgesSnapping snapping(*this, *graph);
  if (!snapping.FindBestSegments(pointFrom, startDirection, true /* isOutgoing */, startSegments,
                                 bestSegmentIsAlmostCodirectional))
  {
    return RouterResultCode::StartPointNotFound;
  }

  auto const & lastSubroutes = m_lastRoute->GetSubroutes();
  CHECK(!lastSubroutes.empty(), ());
  auto const & rebuiltSubroute = m_lastRoute->GetSubroute(checkpoints.GetPassedIdx());

  auto const & steps = m_lastRoute->GetSteps();
  CHECK(!steps.empty(), ());

  FakeEnding dummy{};
  auto const startEnding = MakeFakeEnding(startSegments, pointFrom, *graph);
  SetServiceEndings(startEnding, nullptr /* finish */, *graph);
  IndexGraphStarter starter(startEnding, dummy, m_lastFakeEdges->GetNumFakeEdges(), bestSegmentIsAlmostCodirectional,
                            *graph);

  starter.Append(*m_lastFakeEdges);

  // The wave looks for a way to the previous route near the new start, and its edges have the transition
  // penalties. So the previous route edges get them too, but only in the mwm of the start: the wave doesn't
  // go far, and the edges of the other mwms would load their graphs.
  NumMwmId const startMwmId = startSegments.front().GetMwmId();
  std::vector<SegmentEdge> prevEdges;
  CHECK_LESS_OR_EQUAL(rebuiltSubroute.GetEndSegmentIdx(), steps.size(), ());
  for (size_t i = rebuiltSubroute.GetBeginSegmentIdx(); i < rebuiltSubroute.GetEndSegmentIdx(); ++i)
  {
    auto const & segment = steps[i].GetSegment();
    bool const withPenalties = i > rebuiltSubroute.GetBeginSegmentIdx() && segment.GetMwmId() == startMwmId;
    prevEdges.emplace_back(segment, withPenalties ? starter.CalcRouteEdgeWeight(steps[i - 1].GetSegment(), segment)
                                                  : starter.CalcSegmentWeight(segment, EdgeEstimator::Purpose::Weight));
  }

  using Visitor = JunctionVisitor<IndexGraphStarter>;
  Visitor visitor(starter, delegate, kVisitPeriod);

  using Vertex = IndexGraphStarter::Vertex;
  using Edge = IndexGraphStarter::Edge;
  using Weight = IndexGraphStarter::Weight;

  AStarAlgorithm<Vertex, Edge, Weight> algorithm;
  AStarAlgorithm<Vertex, Edge, Weight>::Params<Visitor, AdjustLengthChecker> params(
      starter, starter.GetStartSegment(), {} /* finalVertex */, delegate.GetCancellable(), std::move(visitor),
      AdjustLengthChecker(starter));

  RoutingResult<Segment, RouteWeight> result;
  auto const resultCode = ConvertResult<Vertex, Edge, Weight>(algorithm.AdjustRoute(params, prevEdges, result));
  if (resultCode != RouterResultCode::NoError)
    return resultCode;

  CHECK_GREATER_OR_EQUAL(result.m_path.size(), 2, ());
  CHECK(IndexGraphStarter::IsFakeSegment(result.m_path.front()), ());
  CHECK(IndexGraphStarter::IsFakeSegment(result.m_path.back()), ());

  std::vector<Route::SubrouteAttrs> subroutes;
  PushPassedSubroutes(checkpoints, subroutes);

  size_t subrouteOffset = result.m_path.size();
  // Append() above copied starter's finish ending from m_lastFakeEdges: it is the whole route's final
  // destination, which differs from this leg's finish while an intermediate checkpoint is pending.
  auto const & startProjection = starter.GetJunction(result.m_path[1], true /* front */);
  subroutes.emplace_back(WithProjectionAltitude(starter.GetStartJunction(), startProjection),
                         rebuiltSubroute.GetFinish(), 0 /* beginSegmentIdx */, subrouteOffset);

  for (size_t i = checkpoints.GetPassedIdx() + 1; i < lastSubroutes.size(); ++i)
  {
    auto const & subroute = lastSubroutes[i];

    for (size_t j = subroute.GetBeginSegmentIdx(); j < subroute.GetEndSegmentIdx(); ++j)
      result.m_path.push_back(steps[j].GetSegment());

    subroutes.emplace_back(subroute, subrouteOffset);
    subrouteOffset = subroutes.back().GetEndSegmentIdx();
  }

  CHECK_EQUAL(result.m_path.size(), subrouteOffset, ());

  route.SetSubroutes(std::move(subroutes), checkpoints.GetPassedIdx());
  m_lastRoute->RestoreVoltFacts(route);

  auto const redressResult = RedressRoute(result.m_path, delegate.GetCancellable(), starter, route);
  if (redressResult != RouterResultCode::NoError)
    return redressResult;

  LOG(LINFO, ("Adjust route, elapsed:", timer.ElapsedSeconds(), ", prev start:", checkpoints,
              ", prev route:", steps.size(), ", new route:", result.m_path.size()));

  return RouterResultCode::NoError;
}

std::unique_ptr<WorldGraph> IndexRouter::MakeWorldGraph()
{
  auto graphAvoids =
      m_requestRoutingOptions ? *m_requestRoutingOptions : RoutingOptions::LoadFromSettings(m_vehicleType);
  /// @DebugNote
  // graphAvoids.Add(RoutingOptions::Motorway);

  // The walking setting covers both grades, which stay distinct on road segments for warnings.
  if (graphAvoids.Has(RoutingOptions::DifficultTrail))
    graphAvoids.Add(RoutingOptions::ExpertTrail);
  LOG(LINFO, ("Avoid next roads:", graphAvoids));

  auto crossMwmGraph = std::make_unique<CrossMwmGraph>(
      m_numMwmIds, m_numMwmTree, m_vehicleType == VehicleType::Transit ? VehicleType::Pedestrian : m_vehicleType,
      m_countryRectFn, m_dataSource);

  auto indexGraphLoader = IndexGraphLoader::Create(
      m_vehicleType == VehicleType::Transit ? VehicleType::Pedestrian : m_vehicleType, m_loadAltitudes,
      m_vehicleModelFactory, m_estimator, m_dataSource, graphAvoids, m_currentTimeGetter);

  if (m_vehicleType != VehicleType::Transit)
  {
    auto graph =
        std::make_unique<SingleVehicleWorldGraph>(std::move(crossMwmGraph), std::move(indexGraphLoader), m_estimator,
                                                  MwmHierarchyHandler(m_numMwmIds, m_countryParentNameGetterFn));
    graph->SetRoutingOptions(graphAvoids);
    return graph;
  }

  auto transitGraphLoader = TransitGraphLoader::Create(m_dataSource, m_estimator);
  return std::make_unique<TransitWorldGraph>(std::move(crossMwmGraph), std::move(indexGraphLoader),
                                             std::move(transitGraphLoader), m_estimator);
}

int IndexRouter::PointsOnEdgesSnapping::Snap(m2::PointD const & start, m2::PointD const & finish,
                                             m2::PointD const & direction, FakeEnding & startEnding,
                                             FakeEnding & finishEnding, bool & startIsCodirectional)
{
  if (m_startSegments.empty())  // A first call for the first starting point
  {
    FillDeadEndsCache(finish);

    if (!FindBestSegments(start, direction, true /* isOutgoing */, m_startSegments, startIsCodirectional))
      return 1;
  }

  // One of startEnding or finishEnding will be empty here.
  if (startEnding.m_projections.empty())
    startEnding = MakeFakeEnding(m_startSegments, start, m_graph);

  // VoltNav: a finish given by the caller (guides, a charging-station access leg pinned on the route) is not
  // searched again: off main roads, that search widens to 2 km around a motorway point for nothing.
  if (!finishEnding.m_projections.empty())
    return 0;

  // Re-fill the dead-ends cache for the finish neighbourhood: FindBestSegments(start) above leaves
  // m_deadEnds describing the *start* surroundings, but the finish snapping must vouch its own
  // dead-end candidates. Otherwise the finish snapping silently depends on where the start is
  // and may drop the closest segment.
  /// @see France_RueDeLaTreille_FinishSnap test
  FillDeadEndsCache(finish);
  m_finishClosedNow = false;

  std::vector<Segment> finishSegments;
  bool dummy;
  if (!FindBestSegments(finish, {} /* direction */, false /* isOutgoing */, finishSegments, dummy))
    return 2;

  finishEnding = MakeFakeEnding(finishSegments, finish, m_graph);
  return 0;
}

void IndexRouter::PointsOnEdgesSnapping::FillDeadEndsCache(m2::PointD const & point)
{
  auto const rect = mercator::RectByCenterXYAndSizeInMeters(point, kFirstSearchDistanceM);
  auto closestRoads = m_router.m_roadGraph.FindRoads(rect, [this](FeatureID const & fid)
  {
    auto const & info = fid.m_mwmId.GetInfo();
    return m_router.m_numMwmIds->ContainsFile(info->GetLocalFile().GetCountryFile());
  });

  m_deadEnds[0].clear();
  EraseIfDeadEnd(point, closestRoads, m_deadEnds[0]);

  std::vector<EdgeProjectionT> candidates;
  m_deadEnds[1].clear();
  RoadsToNearestEdges(point, closestRoads, [this](EdgeProjectionT const & proj)
  {
    auto const segment = GetSegmentByEdge(proj.first);
    return !IsDeadEndCached(segment, true /* isOutgoing */, true /* useRoutingOptions */, m_graph, m_deadEnds[1]);
  }, candidates);
}

void IndexRouter::PointsOnEdgesSnapping::EraseIfDeadEnd(m2::PointD const & checkpoint, std::vector<RoadInfoT> & roads,
                                                        std::set<Segment> & deadEnds) const
{
  // |deadEnds| cache is necessary to minimize number of calls a time consumption IsDeadEnd() method.
  base::EraseIf(roads, [&](RoadInfoT const & fullRoadInfo)
  {
    auto const & junctions = fullRoadInfo.m_roadInfo.m_junctions;
    CHECK_GREATER_OR_EQUAL(junctions.size(), 2, ());
    auto const squaredDistAndIndex = m2::CalcMinSquaredDistance(junctions.begin(), junctions.end(), checkpoint);

    // Note. Checking if an edge goes to a dead end is a time consumption process.
    // So the number of checked edges should be minimized as possible.
    // Below a heuristic is used. If the closest to |checkpoint| segment of a feature
    // in forward direction is a dead end all segments of the feature is considered as dead ends.
    auto const segment = GetSegmentByEdge(Edge::MakeReal(fullRoadInfo.m_featureId, true /* forward */,
                                                         squaredDistAndIndex.second, junctions[0], junctions[1]));
    return (IsDeadEndCached(segment, true /* isOutgoing */, false /* useRoutingOptions */, m_graph, deadEnds) &&
            m_deadEnds[0].count(segment) == 0);
  });
}

// static
bool IndexRouter::PointsOnEdgesSnapping::IsFencedOff(m2::PointD const & point, EdgeProjectionT const & edgeProjection,
                                                     std::vector<RoadInfoT> const & fences)
{
  auto const & edge = edgeProjection.first;
  auto const & projPoint = edgeProjection.second.GetPoint();

  for (auto const & fence : fences)
  {
    auto const & featureGeom = fence.m_roadInfo.m_junctions;
    for (size_t i = 1; i < featureGeom.size(); ++i)
    {
      auto const & fencePointFrom = featureGeom[i - 1];
      auto const & fencePointTo = featureGeom[i];
      if (IsTheSameSegments(fencePointFrom.GetPoint(), fencePointTo.GetPoint(), edge.GetStartPoint(),
                            edge.GetEndPoint()))
      {
        continue;
      }

      // If two segment are connected with its ends it's also considered as an
      // intersection according to m2::SegmentsIntersect(). On the other hand
      // it's possible that |projPoint| is an end point of |edge| and |edge|
      // is connected with other edges. To prevent fencing off such edges with their
      // neighboring edges the condition !m2::IsPointOnSegment() is added.
      if (m2::SegmentsIntersect(point, projPoint, fencePointFrom.GetPoint(), fencePointTo.GetPoint()) &&
          !m2::IsPointOnSegment(projPoint, fencePointFrom.GetPoint(), fencePointTo.GetPoint()))
      {
        return true;
      }
    }
  }
  return false;
}

// static
void IndexRouter::PointsOnEdgesSnapping::RoadsToNearestEdges(m2::PointD const & point,
                                                             std::vector<RoadInfoT> const & roads,
                                                             IsEdgeProjGood const & isGood,
                                                             std::vector<EdgeProjectionT> & edgeProj)
{
  NearestEdgeFinder finder(point, isGood);
  for (auto const & road : roads)
    finder.AddInformationSource(road);

  finder.MakeResult(edgeProj, kMaxRoadCandidates);
}

Segment IndexRouter::PointsOnEdgesSnapping::GetSegmentByEdge(Edge const & edge) const
{
  auto const & featureId = edge.GetFeatureId();
  auto const & info = featureId.m_mwmId.GetInfo();
  CHECK(info, ());
  auto const numMwmId = m_router.m_numMwmIds->GetId(info->GetLocalFile().GetCountryFile());
  return Segment(numMwmId, edge.GetFeatureId().m_index, edge.GetSegId(), edge.IsForward());
}

// static
bool IndexRouter::PointsOnEdgesSnapping::FindClosestCodirectionalEdge(m2::PointD const & point,
                                                                      m2::PointD const & direction,
                                                                      std::vector<EdgeProjectionT> const & candidates,
                                                                      Edge & closestCodirectionalEdge)
{
  double constexpr kInvalidDist = std::numeric_limits<double>::max();
  double squareDistToClosestCodirectionalEdgeM = kInvalidDist;

  IndexRouter::BestEdgeComparator bestEdgeComparator(point, direction);
  if (!bestEdgeComparator.IsDirectionValid())
    return false;

  for (auto const & c : candidates)
  {
    auto const & edge = c.first;
    if (!bestEdgeComparator.IsAlmostCodirectional(edge))
      continue;

    double const distM = bestEdgeComparator.GetSquaredDist(edge);
    if (distM >= squareDistToClosestCodirectionalEdgeM)
      continue;

    closestCodirectionalEdge = edge;
    squareDistToClosestCodirectionalEdgeM = distM;
  }

  return squareDistToClosestCodirectionalEdgeM != kInvalidDist;
}

bool IndexRouter::PointsOnEdgesSnapping::FindBestSegments(m2::PointD const & checkpoint, m2::PointD const & direction,
                                                          bool isOutgoing, std::vector<Segment> & bestSegments,
                                                          bool & bestSegmentIsAlmostCodirectional)
{
  std::vector<Edge> bestEdges;

  // Snap to the closest segments first, but keep widening the search radius while we have too few
  // candidates, so A* can choose the best start/finish segment among several alternatives instead of
  // being locked onto the first (often not the best) nearby road. The intentional single codirectional
  // pick (a car starting in a known direction) short-circuits and is never widened.
  std::vector<Edge> mainRoadEdges;
  for (double const radiusM : {double(kFirstSearchDistanceM), 500.0, 2000.0})
  {
    if (!FindBestEdges(checkpoint, direction, isOutgoing, radiusM, bestEdges, bestSegmentIsAlmostCodirectional))
      continue;
    if (m_offMainRoads)
    {
      auto const isMainRoad = [this](Edge const & e)
      {
        auto const seg = GetSegmentByEdge(e);
        auto const type = m_graph.GetIndexGraph(seg.GetMwmId()).GetRoadGeometry(seg.GetFeatureId()).GetHighwayType();
        return type == HighwayType::HighwayMotorway || type == HighwayType::HighwayTrunk;
      };
      if (mainRoadEdges.empty())
        mainRoadEdges = bestEdges;
      base::EraseIf(bestEdges, isMainRoad);
      if (bestEdges.empty())
        continue;
    }
    if (bestSegmentIsAlmostCodirectional || bestEdges.size() >= kMinRoadCandidates)
      break;
  }

  if (bestEdges.empty())
    bestEdges = std::move(mainRoadEdges);  // VoltNav: only main roads around, keep them.
  if (bestEdges.empty())
    return false;

  bestSegments.clear();
  for (auto const & edge : bestEdges)
    bestSegments.emplace_back(GetSegmentByEdge(edge));

  return true;
}

bool IndexRouter::PointsOnEdgesSnapping::FindBestEdges(m2::PointD const & checkpoint, m2::PointD const & direction,
                                                       bool isOutgoing, double closestEdgesRadiusM,
                                                       std::vector<Edge> & bestEdges,
                                                       bool & bestSegmentIsAlmostCodirectional)
{
  auto const rect = mercator::RectByCenterXYAndSizeInMeters(checkpoint, closestEdgesRadiusM);
  auto closestRoads = m_router.m_roadGraph.FindRoads(rect, [this](FeatureID const & fid)
  {
    auto const & info = fid.m_mwmId.GetInfo();
    return m_router.m_numMwmIds->ContainsFile(info->GetLocalFile().GetCountryFile());
  });

  std::set<Segment> deadEnds[2];
  // Removing all dead ends from |closestRoads|. Then some candidates will be taken from |closestRoads|.
  // It's necessary to remove all dead ends for all |closestRoads| before IsFencedOff().
  // If to remove all fenced off by other features from |checkpoint| candidates at first,
  // only dead ends candidates may be left. And then the dead end candidates will be removed
  // as well as dead ends. It often happens near airports.
  EraseIfDeadEnd(checkpoint, closestRoads, deadEnds[0]);

  // Sorting from the closest features to the further ones. The idea is the closer
  // a feature to a |checkpoint| the more chances that it crosses the segment
  // |checkpoint|, projections of |checkpoint| on feature edges. It confirmed with benchmarks.
  std::sort(closestRoads.begin(), closestRoads.end(), [&checkpoint](RoadInfoT const & lhs, RoadInfoT const & rhs)
  {
    auto const & lj = lhs.m_roadInfo.m_junctions;
    auto const & rj = rhs.m_roadInfo.m_junctions;
    ASSERT(!lj.empty() && !rj.empty(), ());

    return checkpoint.SquaredLength(lj[0].GetPoint()) < checkpoint.SquaredLength(rj[0].GetPoint());
  });

  // Note about necessity of removing dead ends twice.
  // At first, only real dead ends and roads which are not correct according to |worldGraph|
  // are removed in EraseIfDeadEnd() function. It's necessary to prepare correct road network
  // (|closestRoads|) which will be used in IsFencedOff() method later and |closestRoads|
  // should contain all roads independently of routing options to prevent crossing roads
  // which are switched off in RoutingOptions.
  // Then in |IsDeadEndCached(..., true /* useRoutingOptions */, ...)| below we ignore
  // candidates that become dead ends with the routing options applied.
  auto const isGood = [&](EdgeProjectionT const & edgeProj)
  {
    auto const segment = GetSegmentByEdge(edgeProj.first);
    if (IsDeadEndCached(segment, isOutgoing, true /* useRoutingOptions */, m_graph, deadEnds[1]) &&
        m_deadEnds[1].count(segment) == 0)
    {
      return false;
    }
    // VoltNav: a destination on a street closed right now (market, school hours) cannot be reached and the
    // search ends with RouteNotFound: the route ends on the nearest open road instead.
    if (!isOutgoing && segment.IsRealSegment() &&
        m_graph.GetIndexGraph(segment.GetMwmId()).IsClosedNow(segment, isOutgoing))
    {
      m_finishClosedNow = true;
      return false;
    }

    // Removing all candidates which are fenced off by the road graph (|closestRoads|) from |checkpoint|.
    return !IsFencedOff(checkpoint, edgeProj, closestRoads);
  };

  // Getting closest edges from |closestRoads| if they are correct according to isGood() function.
  std::vector<EdgeProjectionT> candidates;
  RoadsToNearestEdges(checkpoint, closestRoads, isGood, candidates);

  if (candidates.empty())
    return false;

  m_deadEnds[0].swap(deadEnds[0]);
  m_deadEnds[1].swap(deadEnds[1]);

  // Looking for the closest codirectional edge. If it's not found add all good candidates.
  Edge closestCodirectionalEdge;
  bestSegmentIsAlmostCodirectional =
      FindClosestCodirectionalEdge(checkpoint, direction, candidates, closestCodirectionalEdge);

  if (bestSegmentIsAlmostCodirectional)
  {
    bestEdges = {closestCodirectionalEdge};
  }
  else
  {
    bestEdges.clear();
    for (auto const & c : candidates)
      bestEdges.emplace_back(c.first);
  }

  return true;
}

IndexRouter::RoutingResultT const * IndexRouter::RoutesCalculator::Calc(Segment const & beg, Segment const & end,
                                                                        ProgressPtrT const & progress,
                                                                        double progressCoef)
{
  auto itCache = m_cache.try_emplace(std::make_pair(beg, end));
  auto * res = &itCache.first->second;

  // Actually, we can (should?) append/push-drop progress even if the route is already in cache,
  // but I'd like to avoid this unnecessary actions here.
  if (itCache.second)
  {
    // Different leap candidates often use the same border crossings. Prefer any successful
    // route already found, then skip a repeated failure in this exact graph mode.
    auto const key = std::make_tuple(beg, end, m_starter.GetGraph().GetMode());
    if (m_noPath.contains(key))
    {
      m_cache.erase(itCache.first);
      return nullptr;
    }
    LOG(LDEBUG, ("Calculating sub-route:", beg, end));
    progress->AppendSubProgress({m_starter.GetPoint(beg, true), m_starter.GetPoint(end, true), progressCoef});

    using JointsStarter = IndexGraphStarterJoints<IndexGraphStarter>;
    JointsStarter jointStarter(m_starter);
    jointStarter.Init(beg, end);

    using Vertex = JointsStarter::Vertex;
    using Edge = JointsStarter::Edge;
    using Weight = JointsStarter::Weight;

    using Visitor = JunctionVisitor<JointsStarter>;
    AStarAlgorithm<Vertex, Edge, Weight>::Params<Visitor, AStarLengthChecker> params(
        jointStarter, jointStarter.GetStartJoint(), jointStarter.GetFinishJoint(), m_delegate.GetCancellable(),
        Visitor(jointStarter, m_delegate, kVisitPeriod, progress), AStarLengthChecker(m_starter));

    RoutingResult<JointSegment, RouteWeight> route;
    using AlgoT = AStarAlgorithm<Vertex, Edge, Weight>;

    auto const status = AlgoT().FindPathBidirectional(params, route);
    if (status == AlgoT::Result::OK)
    {
      LOG(LDEBUG, ("Sub-route weight:", route.m_distance));

      res->m_path = ProcessJoints(route.m_path, jointStarter);
      res->m_distance = route.m_distance;

      progress->PushAndDropLastSubProgress();
    }
    else
    {
      progress->DropLastSubProgress();

      if (status == AlgoT::Result::NoPath && !m_delegate.IsCancelled())
        m_noPath.insert(key);
      m_cache.erase(itCache.first);
      return nullptr;
    }
  }

  CHECK(!res->Empty(), ());
  return res;
}

IndexRouter::RoutingResultT const * IndexRouter::RoutesCalculator::Calc2Times(Segment const & beg, Segment const & end,
                                                                              ProgressPtrT const & progress,
                                                                              double progressCoef)
{
  /// @see RussiaMoscow_ItalySienaCenter_SplittedMotorway
  /// Enter Tuscany motorway (43.5016115, 11.1872607) is splitted by MWM boundaries many times.

  m_starter.GetGraph().SetMode(WorldGraphMode::JointSingleMwm);
  auto const * r = Calc(beg, end, progress, progressCoef);
  if (r == nullptr)
  {
    m_starter.GetGraph().SetMode(WorldGraphMode::Joints);
    r = Calc(beg, end, progress, progressCoef);
  }
  return r;
}

RouterResultCode IndexRouter::ProcessLeapsJoints(std::vector<Segment> const & input, IndexGraphStarter & starter,
                                                 std::shared_ptr<AStarProgress> const & progress,
                                                 RoutesCalculator & calculator, RoutingResultT & result)
{
  LOG(LDEBUG, ("Process input:", input));

  // { fake, mwmId1, mwmId2, mwmId2, mwmId3, .. pairs of ids .. , fake }.
  ASSERT_GREATER_OR_EQUAL(input.size(), 4, ());
  ASSERT(input.size() % 2 == 0, ());

  WorldGraph & worldGraph = starter.GetGraph();

  // For all leaps except the first leap which connects start to mwm exit in LeapsOnly mode we need
  // to drop first segment of the leap because we already have its twin from the previous mwm.
  bool dropFirstSegment = false;

  // While route building in LeapOnly mode we estimate start to mwm exit distance. This estimation may
  // be incorrect and it causes appearance of unneeded loops: route goes from start to wrongly selected mwm exit,
  // then we have small unneeded leap in other mwm which returns us to start mwm, then we have leap in start mwm
  // to the correct start mwm exit and then we have normal route.
  // |input| mwm ids for such case look like
  // { fake, startId, otherId, otherId, startId, startId, .. pairs of ids for other leaps .. , finishId, fake }.

  // Stable solution here is to calculate all routes with and without loops, and choose the best one.
  // https://github.com/organicmaps/organicmaps/issues/821
  // https://github.com/organicmaps/organicmaps/issues/2085
  // https://github.com/organicmaps/organicmaps/issues/5069

  buffer_vector<size_t, 4> arrBeg, arrEnd;
  size_t const begIdx = 1;
  size_t const endIdx = input.size() - 2;

  auto const firstMwmId = input[begIdx].GetMwmId();
  for (size_t i = begIdx; i < endIdx; ++i)
    if (input[i].GetMwmId() == firstMwmId && (i % 2 == 1))
      arrBeg.push_back(i);

  auto const lastMwmId = input[endIdx].GetMwmId();
  for (size_t i = endIdx; i > begIdx; --i)
    if (input[i].GetMwmId() == lastMwmId && (i % 2 == 0))
      arrEnd.push_back(i);

  size_t const variantsCount = arrBeg.size() * arrEnd.size();
  ASSERT(variantsCount > 0, ());

  for (size_t startLeapEnd : arrBeg)
    for (size_t finishLeapStart : arrEnd)
    {
      size_t maxStart = 0;

      auto const runAStarAlgorithm = [&](size_t start, size_t end, WorldGraphMode mode)
      {
        ASSERT_LESS(start, input.size(), ());
        ASSERT_LESS(end, input.size(), ());

        maxStart = std::max(maxStart, start);
        auto const contribCoef = static_cast<double>(end - maxStart + 1) / input.size() / variantsCount;

        // VNG: I don't like this strategy with clearing previous caches, taking into account
        // that all MWMs were quite likely already loaded before in calculating Leaps path.
        // Clear previous loaded graphs to not spend too much memory at one time.
        // worldGraph.ClearCachedGraphs();
        worldGraph.SetMode(mode);

        return calculator.Calc(input[start], input[end], progress, contribCoef);
      };

      std::vector<std::vector<Segment>> paths;
      size_t prevStart = std::numeric_limits<size_t>::max();
      auto const tryBuildRoute = [&](size_t start, size_t end, WorldGraphMode mode)
      {
        auto const * res = runAStarAlgorithm(start, end, mode);
        if (res)
        {
          auto const & subroute = res->m_path;
          CHECK(!subroute.empty(), ());

          /// @todo How it's possible when prevStart == start ?
          if (start == prevStart && !paths.empty())
            paths.pop_back();

          auto begIter = subroute.cbegin();
          if (dropFirstSegment)
            ++begIter;
          paths.emplace_back(begIter, subroute.cend());

          dropFirstSegment = true;
          prevStart = start;
        }
        else
        {
          // This may happen when "Avoid roads option" is enabled.
          // Cross-mwm LeapsGraph returns paths regardless of this option.
          LOG(LINFO, ("Can not find path from:", starter.GetPoint(input[start], input[start].IsForward()),
                      "to:", starter.GetPoint(input[end], input[end].IsForward())));
        }

        return res;
      };

      size_t lastPrev = 0;
      RouteWeight currentWeight = GetAStarWeightZero<RouteWeight>();
      RouteWeight lastWeight = currentWeight;

      for (size_t i = startLeapEnd; i <= finishLeapStart; ++i)
      {
        size_t prev, next;
        if (i == startLeapEnd)
        {
          prev = 0;
          next = i;
        }
        else if (i == finishLeapStart)
        {
          prev = i;
          next = input.size() - 1;
        }
        else
        {
          prev = i;
          next = i + 1;
        }

        RoutingResultT const * res = nullptr;
        if (res = tryBuildRoute(prev, next, WorldGraphMode::JointSingleMwm); !res)
        {
          // As written above, it may happen when "Avoid option" is enabled.
          // Possibile recover here is to shift |prev| and |next| to skip this "bad" MWM, and build a new
          // (mode = Joints) route (via several MWMs).
          // https://github.com/organicmaps/organicmaps/issues/5695

          /// @todo Anyway, this _recovering_ is a crutch. Should compare result.m_distance on caller side
          /// and call ProcessLeapsJoints for the next candidates (not for the "best" only).
          /// "Cross MWMs" together with "Avoid options" doesn't guarantee a best route, because
          /// cross-mwm graph keeps only _clean_ (no any avoids) weights.

          if (prev > 0)
          {
            prev = lastPrev;
            currentWeight = lastWeight;
            if (prev == 0)
              dropFirstSegment = false;
          }

          if (next + 2 > finishLeapStart)
            next = input.size() - 1;
          else
            next += 2;

          if (res = tryBuildRoute(prev, next, WorldGraphMode::Joints); !res)
            return RouterResultCode::RouteNotFound;
        }

        lastPrev = prev;
        lastWeight = currentWeight;
        i = next;

        currentWeight += res->m_distance;
      }

      // Update final result if new route is better.
      LOG(LDEBUG, ("Got a route:", startLeapEnd, finishLeapStart, currentWeight));
      if (result.Empty() || currentWeight < result.m_distance)
      {
        if (!result.Empty())
        {
          LOG(LDEBUG, ("Found better route, old weight =", result.m_distance, "new weight =", currentWeight));
          result.Clear();
        }

        for (auto const & e : paths)
          result.m_path.insert(result.m_path.end(), e.begin(), e.end());

        result.m_distance = currentWeight;
      }
    }

  return RouterResultCode::NoError;
}

RouterResultCode IndexRouter::RedressRoute(std::vector<Segment> const & segments, base::Cancellable const & cancellable,
                                           IndexGraphStarter & starter, Route & route)
{
  CHECK(!segments.empty(), ());
  IndexGraphStarter::CheckValidRoute(segments);

  size_t const segsCount = segments.size();
  RouteJunctions junctions;
  junctions.reserve(segsCount + 1);
  geometry::Altitudes routeAltitudes;
  routeAltitudes.reserve(segsCount + 1);

  for (size_t i = 0; i <= segsCount; ++i)
  {
    auto const & junction = starter.GetRouteJunction(segments, i);
    junctions.push_back(junction.ToPointWithAltitude());
    routeAltitudes.push_back(junction.GetRouteAltitude());
  }

  // The graph's endpoint altitudes average its snap candidates. Only the selected projection
  // supplies the height of an endpoint in the finished route, including its duplicated junctions.
  for (auto const & subroute : route.GetSubroutes())
  {
    if (subroute.GetSize() == 0)
      continue;
    auto const begin = subroute.GetBeginSegmentIdx();
    auto const end = subroute.GetEndSegmentIdx();
    ASSERT_GREATER_OR_EQUAL(subroute.GetSize(), 2, (begin, end));
    ASSERT_LESS_OR_EQUAL(end, segsCount, (begin, end));
    routeAltitudes[begin] = routeAltitudes[begin + 1] = subroute.GetStart().GetAltitude();
    routeAltitudes[end - 1] = subroute.GetFinish().GetAltitude();
  }
  routeAltitudes.back() = route.GetSubroutes().back().GetFinish().GetAltitude();

  IndexRoadGraph roadGraph(starter, segments, junctions, m_dataSource);
  starter.GetGraph().SetMode(WorldGraphMode::NoLeaps);

  std::vector<double> times;
  times.reserve(segments.size());

  // Time at first route point - weight of first segment.
  double time = starter.CalculateETAWithoutPenalty(segments.front());
  times.emplace_back(time);

  for (size_t i = 1; i < segments.size(); ++i)
  {
    time += starter.CalculateETA(segments[i - 1], segments[i], static_cast<time_t>(time));
    times.emplace_back(time);
  }

  m_directionsEngine->SetVehicleType(m_vehicleType);
  ReconstructRoute(*m_directionsEngine, roadGraph, cancellable, junctions, routeAltitudes, times, route);

  if (cancellable.IsCancelled())
    return RouterResultCode::Cancelled;

  if (!route.IsValid())
  {
    LOG(LERROR, ("RedressRoute failed, segmenst count =", segments.size()));
    return RouterResultCode::RouteNotFoundRedressRouteError;
  }

  auto & worldGraph = starter.GetGraph();

  /// @todo I suspect that we can avoid calculating segments inside ReconstructRoute
  /// and use original |segments| (IndexRoadGraph::GetRouteSegments).
#ifdef DEBUG
  if (!m_guides.IsActive())
  {
    auto const & rSegments = route.GetRouteSegments();
    ASSERT_EQUAL(segsCount, rSegments.size(), ());
    for (size_t i = 0; i < segsCount; ++i)
      if (segments[i].IsRealSegment())
        ASSERT_EQUAL(segments[i], rSegments[i].GetSegment(), ());
  }
#endif

  for (auto & routeSegment : route.GetRouteSegments())
  {
    auto & segment = routeSegment.GetSegment();
    routeSegment.SetTransitInfo(worldGraph.GetTransitInfo(segment));

    if (!m_guides.IsActive())
      routeSegment.SetRoadTypes(starter.GetRoutingOptions(segment));

    if (m_vehicleType == VehicleType::Car)
    {
      if (segment.IsRealSegment())
      {
        if (!AreSpeedCamerasProhibited(segment.GetMwmId()))
          routeSegment.SetSpeedCameraInfo(worldGraph.GetSpeedCamInfo(segment));

        if (m_trafficStash)
          routeSegment.SetTraffic(m_trafficStash->GetSpeedGroup(segment));

        routeSegment.SetSpeedLimit(worldGraph.GetSpeedLimit(segment));
      }
    }

    /// @todo By VNG: I suspect that we should convert the |segment| to a real one first, and fetch
    /// MaxSpeed, SpeedCamera, SpeedGroup, RoadTypes then, but current speed camera tests fail:
    /// speed_camera_notifications_tests.cpp
    if (!segment.IsRealSegment())
      starter.ConvertToReal(segment);
  }

  // VoltNav: motorway ETA at the measured speeds (volt_eta.hpp); the route was chosen on unchanged weights.
  if (m_vehicleType == VehicleType::Car)
    volt::ApplyMeasuredMotorwaySpeeds(route.GetRouteSegments(), std::time(nullptr));

  std::vector<platform::CountryFile> speedCamProhibited;
  FillSpeedCamProhibitedMwms(segments, speedCamProhibited);
  route.SetMwmsPartlyProhibitedForSpeedCams(std::move(speedCamProhibited));

  route.SetWarnings(CollectRouteWarnings(segments, junctions, m_dataSource));
  if (m_vehicleType != VehicleType::Transit)
  {
    ASSERT(m_requestRoutingOptions, ());
    route.SetRoadRoutingPreferences({m_vehicleType, *m_requestRoutingOptions, m_estimator->GetStrategy()});
  }

  return RouterResultCode::NoError;
}

bool IndexRouter::AreSpeedCamerasProhibited(NumMwmId mwmID) const
{
  if (routing::AreSpeedCamerasProhibited(m_numMwmIds->GetFile(mwmID)))
  {
    // Not a big overhead here, but can cache flag in IndexRouter and reset it via
    // Framework -> RoutingSession -> IndexRouter.
    bool enabled = false;
    settings::TryGet(kDebugSpeedCamSetting, enabled);
    return !enabled;
  }
  return false;
}

std::unordered_set<uint64_t> IndexRouter::GetVoltSegmentKeys(Route const & route)
{
  std::unordered_set<uint64_t> keys;
  for (auto const & rs : route.GetRouteSegments())
  {
    auto const & seg = rs.GetSegment();
    if (seg.IsRealSegment())
      keys.insert(EdgeEstimator::VoltSegmentKey(seg.GetMwmId(), seg.GetFeatureId(), seg.GetSegmentIdx()));
  }
  return keys;
}

volt::RouteCandidate IndexRouter::MakeTollFreeCandidate(Route const & route)
{
  volt::RouteCandidate candidate;
  candidate.m_etaS = route.GetTotalTimeSec();
  candidate.m_distanceM = route.GetTotalDistanceMeters();
  candidate.m_pieces.reserve(route.GetRouteSegments().size());
  double prevDistM = 0.0;
  for (auto const & rs : route.GetRouteSegments())
  {
    double const lengthM = rs.GetDistFromBeginningMeters() - prevDistM;
    prevDistM = rs.GetDistFromBeginningMeters();
    if (rs.GetRoadTypes().Has(RoutingOptions::Road::Toll))
      candidate.m_tollM += lengthM;
    auto const & seg = rs.GetSegment();
    if (seg.IsRealSegment())
      candidate.m_pieces.push_back({volt::EdgeKey{seg.GetMwmId(), seg.GetFeatureId(), seg.GetSegmentIdx()}, lengthM});
  }
  return candidate;
}

volt::DetourSummary IndexRouter::SummarizeRoute(Route const & route)
{
  volt::DetourSummary summary;
  summary.m_distanceM = route.GetTotalDistanceMeters();
  summary.m_etaS = route.GetTotalTimeSec();
  std::map<std::pair<NumMwmId, uint32_t>, bool> minorRoads;
  double prevDistM = 0.0;
  double prevTimeS = 0.0;
  // Reversals, as measured on the benches (route_quality.py): two stretches of at least 5 m, less than 30 m
  // apart, heading more than 160 degrees apart. Catches a turn back through a 3 m link as well.
  double constexpr kMinStretchM = 5.0;
  double constexpr kMaxGapM = 30.0;
  double const kCosReversal = std::cos(math::DegToRad(160.0));
  m2::PointD prevPoint = route.GetPoly().Front();
  m2::PointD prevDirection = m2::PointD::Zero();
  double prevStretchEndM = 0.0;
  for (auto const & rs : route.GetRouteSegments())
  {
    auto const point = rs.GetJunction().GetPoint();
    double const stretchM = rs.GetDistFromBeginningMeters() - prevDistM;
    if (stretchM >= kMinStretchM && !(point - prevPoint).IsAlmostZero())
    {
      auto const direction = (point - prevPoint).Normalize();
      if (!prevDirection.IsAlmostZero() && prevDistM - prevStretchEndM < kMaxGapM &&
          m2::DotProduct(prevDirection, direction) < kCosReversal)
      {
        ++summary.m_reversals;
      }
      prevDirection = direction;
      prevStretchEndM = rs.GetDistFromBeginningMeters();
    }
    prevPoint = point;

    double const distM = rs.GetDistFromBeginningMeters() - prevDistM;
    double const timeS = rs.GetTimeFromBeginningSec() - prevTimeS;
    prevDistM = rs.GetDistFromBeginningMeters();
    prevTimeS = rs.GetTimeFromBeginningSec();
    if (timeS > 0.0)
      summary.m_energyKwh += volt::GenericCarWhPerKm(distM / timeS * 3.6) * distM / 1e6;
    if (!rs.GetTurn().IsTurnNone() && !rs.GetTurn().IsTurnReachedYourDestination())
      ++summary.m_turns;

    auto const & seg = rs.GetSegment();
    if (!seg.IsRealSegment())
      continue;
    auto const [it, inserted] = minorRoads.emplace(std::make_pair(seg.GetMwmId(), seg.GetFeatureId()), false);
    if (inserted)
    {
      auto const ft = m_dataSource.GetFeature({m_dataSource.GetMwmId(seg.GetMwmId()), seg.GetFeatureId()});
      if (ft)
      {
        auto const cls = ftypes::GetHighwayClass(feature::TypesHolder(*ft));
        it->second = cls == ftypes::HighwayClass::LivingStreet || cls == ftypes::HighwayClass::Service ||
                     cls == ftypes::HighwayClass::ServiceMinor;
      }
    }
    if (it->second)
      summary.m_minorRoadsM += distM;
  }
  return summary;
}

bool IndexRouter::AreMwmsNear(IndexGraphStarter const & starter) const
{
  auto const & startMwmIds = starter.GetStartMwms();
  auto const & finishMwmIds = starter.GetFinishMwms();
  for (auto const startMwmId : startMwmIds)
  {
    m2::RectD const & rect = m_countryRectFn(m_numMwmIds->GetFile(startMwmId).GetName());
    if (ForAnyNumMwmInRect(*m_numMwmTree, rect, [&finishMwmIds](NumMwmId id) { return finishMwmIds.contains(id); }))
      return true;
  }

  return ms::DistanceOnEarth(starter.GetStartJunction().GetLatLon(), starter.GetFinishJunction().GetLatLon()) <
         kCloseMwmPointsDistanceM;
}

bool IndexRouter::DoesTransitSectionExist(NumMwmId numMwmId)
{
  return m_dataSource.GetSectionStatus(numMwmId, TRANSIT_FILE_TAG) == MwmDataSource::SectionExists;
}

RouterResultCode IndexRouter::ConvertTransitResult(std::set<NumMwmId> const & mwmIds, RouterResultCode resultCode)
{
  if (m_vehicleType != VehicleType::Transit || resultCode != RouterResultCode::RouteNotFound)
    return resultCode;

  for (auto const mwmId : mwmIds)
  {
    CHECK_NOT_EQUAL(mwmId, kFakeNumMwmId, ());
    if (!DoesTransitSectionExist(mwmId))
      return RouterResultCode::TransitRouteNotFoundNoNetwork;
  }

  return RouterResultCode::TransitRouteNotFoundTooLongPedestrian;
}

void IndexRouter::FillSpeedCamProhibitedMwms(std::vector<Segment> const & segments,
                                             std::vector<platform::CountryFile> & speedCamProhibitedMwms) const
{
  CHECK(m_numMwmIds, ());

  std::set<NumMwmId> mwmIds;
  for (auto const & s : segments)
    mwmIds.emplace(s.GetMwmId());

  for (auto const id : mwmIds)
  {
    if (id == kFakeNumMwmId)
      continue;

    auto const & country = m_numMwmIds->GetFile(id);
    if (AreSpeedCamerasPartlyProhibited(country))
      speedCamProhibitedMwms.emplace_back(country);
  }
}

void IndexRouter::SetupAlgorithmMode(IndexGraphStarter & starter, bool guidesActive) const
{
  // We use NoLeaps for pedestrians and bicycles with route points near to the Guides tracks
  // because it is much easier to implement. Otherwise for pedestrians and bicycles we use Joints.
  if (guidesActive)
  {
    starter.GetGraph().SetMode(WorldGraphMode::NoLeaps);
    return;
  }

  // We use leaps for cars only. Other vehicle types do not have weights in their cross-mwm sections.
  switch (m_vehicleType)
  {
  case VehicleType::Pedestrian:
  case VehicleType::Bicycle: starter.GetGraph().SetMode(WorldGraphMode::Joints); break;
  case VehicleType::Transit: starter.GetGraph().SetMode(WorldGraphMode::NoLeaps); break;
  case VehicleType::Car:
    starter.GetGraph().SetMode(AreMwmsNear(starter) ? WorldGraphMode::Joints : WorldGraphMode::LeapsOnly);
    break;
  case VehicleType::Count: CHECK(false, ("Unknown vehicle type:", m_vehicleType)); break;
  }
}
}  // namespace routing
