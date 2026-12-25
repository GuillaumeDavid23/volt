#pragma once

#include "routing/routing_options.hpp"
#include "routing/segment.hpp"
#include "routing/vehicle_mask.hpp"
#include "routing/volt_avoid.hpp"
#include "routing/volt_closures.hpp"
#include "routing/volt_weighting.hpp"

#include "routing_common/num_mwm_id.hpp"
#include "routing_common/vehicle_model.hpp"

#include "geometry/latlon.hpp"
#include "geometry/point_with_altitude.hpp"

#include <algorithm>
#include <memory>
#include <optional>
#include <unordered_set>
#include <utility>

class DataSource;

namespace routing
{
class RoadGeometry;
class TrafficStash;

class EdgeEstimator
{
public:
  enum class Purpose
  {
    Weight,
    ETA
  };

  EdgeEstimator(double maxWeightSpeedKMpH, double distanceBiasCapSpeedKMpH, SpeedKMpH const & offroadSpeedKMpH,
                DataSource * dataSourcePtr = nullptr, std::shared_ptr<NumMwmIds> numMwmIds = nullptr);
  virtual ~EdgeEstimator() = default;

  /// |tightHeuristicAllowed| == false keeps CalcHeuristic() on the loose max-speed bound even under
  /// DistanceBiased. Needed when guides are attached: guides edges are priced at max speed
  /// (see GuidesGraph::CalcSegmentWeight), i.e. cheaper per meter than the cap.
  void SetStrategy(RoadRoutingStrategy strategy, bool tightHeuristicAllowed = true)
  {
    m_strategy = strategy;
    m_tightHeuristicAllowed = tightHeuristicAllowed;
  }
  RoadRoutingStrategy GetStrategy() const { return m_strategy; }

  /// The endings of the current search that are on service roads, see GetTurnPenaltyFactor().
  struct ServiceEndings
  {
    std::optional<ms::LatLon> m_start;
    std::optional<ms::LatLon> m_finish;
  };
  void SetServiceEndings(ServiceEndings const & endings) { m_serviceEndings = endings; }

  /// A route has to leave the service road of its start and to enter the one of its finish, so these turns
  /// are free. To keep the price of a passage through a service road, after such a start the turns onto
  /// service roads pay for both turns of a passage and the turns off them are free. It is the opposite
  /// before such a finish. If both endings are on service roads, a turn follows the rule of its nearest one.
  /// @return The GetTurnPenalty() factor for a turn at |junction| onto a road of |to| type.
  double GetTurnPenaltyFactor(std::optional<HighwayType> to, ms::LatLon const & junction) const;

  /// \brief Transit alternative route bias, applied to the routing weight only (Purpose::Weight,
  /// ETA stays the real time): scales walking legs and adds a fixed penalty per boarding, to favour
  /// an alternative with less walking and fewer transfers (e.g. a direct bus over subway + walk).
  /// Defaults to no bias (factor 1.0, penalty 0).
  void SetTransitAltFactors(double walkWeightFactor, double boardingPenaltyS)
  {
    m_transitWalkWeightFactor = walkWeightFactor;
    m_transitAltBoardingPenaltyS = boardingPenaltyS;
  }
  double GetTransitWalkWeightFactor() const { return m_transitWalkWeightFactor; }
  double GetTransitAltBoardingPenaltyS() const { return m_transitAltBoardingPenaltyS; }

  /// VoltNav: car weight preferences (Purpose::Weight only, see volt_weighting.hpp). Fast = upstream.
  void SetNavigationProfile(volt::NavigationProfile profile, bool avoidMinorRoads = false)
  {
    m_navigationProfile = profile;
    m_voltWeights = &volt::GetCarWeightProfile(profile, avoidMinorRoads);
  }
  volt::NavigationProfile GetNavigationProfile() const { return m_navigationProfile; }
  volt::CarWeightProfile const & GetVoltWeights() const { return *m_voltWeights; }
  /// VoltNav: weight added to a turn of 30 degrees or more between two roads, see IndexGraph::GetPenalties().
  double GetVoltTurnCost(Purpose purpose) const
  {
    return purpose == Purpose::Weight ? m_voltWeights->m_turnCostS : 0.0;
  }
  /// VoltNav: areas to avoid, applied by the car estimator to Purpose::Weight only (see volt_avoid.hpp).
  void SetVoltAvoidAreas(volt::AvoidAreas areas) { m_voltAvoidAreas = std::move(areas); }
  volt::AvoidAreas const & GetVoltAvoidAreas() const { return m_voltAvoidAreas; }
  /// VoltNav: weight factor (>= 1, Purpose::Weight only, car) of the road pieces of an already found route, so the
  /// next search finds a really different one (penalty method). Empty = none.
  void SetVoltPenalizedSegments(std::unordered_set<uint64_t> segments, double factor)
  {
    ASSERT_GREATER_OR_EQUAL(factor, 1.0, ());
    m_voltPenalizedSegments = std::move(segments);
    m_voltPenaltyFactor = factor;
  }
  static uint64_t VoltSegmentKey(NumMwmId mwmId, uint32_t featureId, uint32_t segmentIdx)
  {
    return (static_cast<uint64_t>(mwmId) << 48) ^ (static_cast<uint64_t>(featureId) << 16) ^ segmentIdx;
  }
  /// VoltNav: closed road pieces to avoid (see volt_closures.hpp), null = none. Owned by the caller.
  void SetVoltClosures(volt::Closures const * closures) { m_voltClosures = closures; }
  double GetVoltPenaltyFactor(Segment const & segment) const
  {
    double factor = 1.0;
    if (m_voltClosures && m_voltClosures->IsClosed(segment))
      factor = volt::kClosureFactor;
    if (m_voltPenalizedSegments.empty())
      return factor;
    return m_voltPenalizedSegments.contains(
               VoltSegmentKey(segment.GetMwmId(), segment.GetFeatureId(), segment.GetSegmentIdx()))
             ? factor * m_voltPenaltyFactor
             : factor;
  }

  /// A* heuristic: straight-line time at the maximum possible speed. Under RoadRoutingStrategy::DistanceBiased
  /// every estimator weight is >= distance / cap, so when the caller guarantees the search sees no
  /// edges priced by other models (leap edges and precomputed cross-mwm weights in
  /// WorldGraphMode::LeapsOnly, guides edges — see SetStrategy), |tightAllowed| == true divides by
  /// the cap instead, keeping the heuristic admissible while much tighter.
  double CalcHeuristic(ms::LatLon const & from, ms::LatLon const & to, bool tightAllowed = false) const;
  // Estimates time in seconds it takes to go from point |from| to point |to| along a leap (fake)
  // edge |from|-|to| using real features.
  // Note 1. The result of the method should be used if it's necessary to add a leap (fake) edge
  // (|from|, |to|) in road graph.
  // Note 2. In WorldGraphMode::LeapsOnly, CalcHeuristic(|from|, |to|) must be less than or equal to
  // this result. The loose max-speed heuristic used in that mode provides this bound.
  // Note 3. It's assumed here that CalcLeapWeight(p1, p2) == CalcLeapWeight(p2, p1).
  double CalcLeapWeight(ms::LatLon const & from, ms::LatLon const & to, NumMwmId mwmId = kFakeNumMwmId);

  double GetMaxWeightSpeedMpS() const;

  // Estimates time in seconds it takes to go from point |from| to point |to| along direct fake edge.
  double CalcOffroad(ms::LatLon const & from, ms::LatLon const & to, Purpose purpose) const;

  virtual double CalcSegmentWeight(Segment const & segment, RoadGeometry const & road, Purpose purpose,
                                   time_t arrivalTime = 0) const = 0;
  virtual double GetUTurnPenalty(Purpose purpose) const = 0;
  virtual double GetFerryLandingPenalty(Purpose purpose) const = 0;
  /// @return Penalty in seconds for a turn from a road of |from| type onto a road of |to| type.
  /// Only the car routing penalizes such turns now.
  virtual double GetTurnPenalty(Purpose, std::optional<HighwayType>, std::optional<HighwayType>) const { return 0.0; }

  static std::shared_ptr<EdgeEstimator> Create(VehicleType vehicleType, double maxWeighSpeedKMpH,
                                               SpeedKMpH const & offroadSpeedKMpH,
                                               std::shared_ptr<TrafficStash> trafficStash, DataSource * dataSourcePtr,
                                               std::shared_ptr<NumMwmIds> numMwmIds);

  static std::shared_ptr<EdgeEstimator> Create(VehicleType vehicleType, VehicleModelInterface const & vehicleModel,
                                               std::shared_ptr<TrafficStash> trafficStash, DataSource * dataSourcePtr,
                                               std::shared_ptr<NumMwmIds> numMwmIds);

protected:
  /// Applies RoadRoutingStrategy::DistanceBiased to a Normal |weight|: roads not slower than the cap tie by
  /// pure distance, slower ones keep their full cost. No-op for Purpose::ETA and RoadRoutingStrategy::Normal.
  double ApplyStrategy(Purpose purpose, double weight, double distanceM) const
  {
    if (purpose == Purpose::Weight && m_strategy == RoadRoutingStrategy::DistanceBiased)
      return std::max(weight, distanceM * m_distanceBiasSecPerM);
    return weight;
  }

private:
  double const m_maxWeightSpeedMpS;
  double const m_distanceBiasSecPerM;
  SpeedKMpH const m_offroadSpeedKMpH;
  RoadRoutingStrategy m_strategy = RoadRoutingStrategy::Normal;
  bool m_tightHeuristicAllowed = true;
  double m_transitWalkWeightFactor = 1.0;
  double m_transitAltBoardingPenaltyS = 0.0;
  volt::NavigationProfile m_navigationProfile = volt::NavigationProfile::Fast;
  volt::CarWeightProfile const * m_voltWeights = &volt::GetCarWeightProfile(volt::NavigationProfile::Fast);
  volt::AvoidAreas m_voltAvoidAreas;
  std::unordered_set<uint64_t> m_voltPenalizedSegments;
  double m_voltPenaltyFactor = 1.0;
  volt::Closures const * m_voltClosures = nullptr;
  ServiceEndings m_serviceEndings;

  // DataSource * m_dataSourcePtr;
  // std::shared_ptr<NumMwmIds> m_numMwmIds;
  // std::unordered_map<NumMwmId, double> m_leapWeightSpeedMpS;

  double ComputeDefaultLeapWeightSpeed() const;
  double GetLeapWeightSpeed(NumMwmId mwmId);
  // double LoadLeapWeightSpeed(NumMwmId mwmId);
};

/// The car routing penalizes the turns onto and off these roads, see EdgeEstimator::GetTurnPenalty().
bool IsServiceOrLivingStreet(HighwayType type);

double GetPedestrianClimbPenalty(EdgeEstimator::Purpose purpose, double tangent, geometry::Altitude altitudeM);
double GetBicycleClimbPenalty(EdgeEstimator::Purpose purpose, double tangent, geometry::Altitude altitudeM);
double GetCarClimbPenalty(EdgeEstimator::Purpose purpose, double tangent, geometry::Altitude altitudeM);

}  // namespace routing
