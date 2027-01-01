#pragma once

#include "geometry/point2d.hpp"

#include <cstdint>
#include <optional>
#include <string>
#include <vector>

// VoltNav route choice: which computed routes are worth showing, and when a new route is worth a
// switch during navigation. Pure functions on route summaries, see docs/volt/ROUTING_ENGINE_REVIEW.md.
namespace routing::volt
{
/// Identity of a road piece, independent of the travel direction.
struct EdgeKey
{
  uint32_t m_mwmId = 0;
  uint32_t m_featureId = 0;
  uint32_t m_segmentIdx = 0;

  friend bool operator<(EdgeKey const & a, EdgeKey const & b)
  {
    if (a.m_mwmId != b.m_mwmId)
      return a.m_mwmId < b.m_mwmId;
    if (a.m_featureId != b.m_featureId)
      return a.m_featureId < b.m_featureId;
    return a.m_segmentIdx < b.m_segmentIdx;
  }
  friend bool operator==(EdgeKey const & a, EdgeKey const & b) = default;
};

struct RoutePiece
{
  EdgeKey m_key;
  double m_lengthM = 0.0;
};

/// What the choice needs to know about a computed route. Real values only: ETA and distance from the
/// router, toll length from the map tags.
struct RouteCandidate
{
  double m_etaS = 0.0;
  double m_distanceM = 0.0;
  double m_tollM = 0.0;
  // Length on residential, living street, service, unclassified, track and unpaved roads.
  double m_minorRoadsM = 0.0;
  std::vector<RoutePiece> m_pieces;
};

/// Share of the shorter route's length that the other route also uses, in [0, 1].
/// 1 = one route contains the other; 0 = no common road.
double CalcOverlap(RouteCandidate const & a, RouteCandidate const & b);

enum class ChoiceReason : uint8_t
{
  BestWithoutToll,
  DifferentWithoutToll,
  TollFaster,
  TollMoreComfortable,
  // The user allows tolls and the best route has some: shown as the best route.
  BestWithToll,
};
std::string DebugPrint(ChoiceReason reason);

struct ChoiceParams
{
  // An alternative sharing more than this with an already chosen route is not shown.
  double m_maxOverlap = 0.75;
  // A toll-free alternative slower than this ratio of the best toll-free route is not shown.
  double m_maxAltEtaRatio = 1.25;
  // ...or more than this extra time: a second proposal must stay worth reading (a few minutes for other roads).
  double m_maxAltExtraS = 15 * 60;
  // A toll route is shown when it saves at least this time...
  double m_minTollGainS = 5 * 60;
  // ...and this share of the toll-free time.
  double m_minTollGainRatio = 0.05;
  // Or, at a comparable time (not slower than this ratio), when it has at least this much less of
  // minor roads (and that difference is at least this share of the toll-free route).
  double m_comfortMaxEtaRatio = 1.05;
  double m_comfortMinMinorRoadsGainM = 5000;
  double m_comfortMinMinorRoadsGainRatio = 0.15;
};

struct ChosenRoute
{
  // Index in the toll-free (false) or toll-allowed (true) candidates.
  bool m_fromTollAllowed = false;
  size_t m_idx = 0;
  ChoiceReason m_reason = ChoiceReason::BestWithoutToll;
};

/// Up to three routes: the best toll-free one, a really different toll-free one, and a toll one when it
/// is faster or clearly more comfortable at a comparable time.
/// |tollFree|: routes computed with tolls avoided, best first (may be empty when no toll-free route
/// exists). |tollAllowed|: routes computed without that avoidance, best first; empty when the user
/// strictly excludes tolls, in which case no toll route is ever chosen.
std::vector<ChosenRoute> ChooseRoutes(std::vector<RouteCandidate> const & tollFree,
                                      std::vector<RouteCandidate> const & tollAllowed,
                                      ChoiceParams const & params = {});

/// How many routes are looked for beside the active one of a car. Each search costs as much as the active route.
enum class AlternativesBudget : uint8_t
{
  None,
  /// The first toll-free route only: on a long trip it is the one that changes the price.
  TollFreeOnly,
  All,
};
std::string DebugPrint(AlternativesBudget budget);

/// |crowM|: distance from start to finish as the crow flies. |tollsLeftToCompare|: the active route has tolls the
/// driver did not exclude.
AlternativesBudget GetAlternativesBudget(double crowM, bool tollsLeftToCompare);

/// Off by default: a long trip gets one route, as in Organic Maps. Set by the smart planner. Any thread.
void SetLongTripAlternatives(bool enabled);
bool AreLongTripAlternativesEnabled();

/// Reroute hysteresis: during navigation a new route replaces the followed one only for a real gain.
struct SwitchParams
{
  // Minimal time saved, absolute and relative to the remaining time.
  double m_minGainS = 3 * 60;
  double m_minGainRatio = 0.08;
  // A new route that costs this much more energy (ratio) needs twice the gain.
  double m_energyPenaltyRatio = 1.05;
  // Minimal interval between two proposals.
  double m_minIntervalS = 5 * 60;
};

enum class SwitchDecision : uint8_t
{
  Keep,
  // Better route, not urgent: propose, the driver confirms.
  Propose,
  // The followed route crosses a confirmed closure: switch now.
  SwitchNow,
};
std::string DebugPrint(SwitchDecision decision);

struct SwitchInput
{
  double m_currentRemainingS = 0.0;
  double m_candidateRemainingS = 0.0;
  // Unknown energies (nullopt) disable the energy rule; they are never guessed.
  std::optional<double> m_currentRemainingKwh;
  std::optional<double> m_candidateRemainingKwh;
  // A closure on the followed route, from a source the app trusts (not only "reported").
  bool m_confirmedClosureOnCurrent = false;
  double m_sinceLastProposalS = 1e9;
};

SwitchDecision DecideSwitch(SwitchInput const & in, SwitchParams const & params = {});

/// Which of the routes proposed a route is, apart from its geometry: enough to find it again from further on.
struct RoutePick
{
  /// Toll-free though the driver did not exclude tolls.
  bool m_avoidTolls = false;
  /// The shorter roads (RoadRoutingStrategy::DistanceBiased).
  bool m_shorter = false;
  /// The second toll-free route: where the trip started, its roads are the ones left by the first one from there.
  std::optional<m2::PointD> m_secondFrom;
  /// A place only that second route goes by: tells it when no road is left where the trip started.
  std::optional<m2::PointD> m_secondBy;

  friend bool operator==(RoutePick const & a, RoutePick const & b) = default;
};

/// The route a trip to |finish| was on before it was interrupted (app closed, maps replaced), nullopt to forget it. Any
/// thread.
void SetResumedRoutePick(m2::PointD const & finish, std::optional<RoutePick> const & pick);
/// The same for the next car route, once: nullopt for another destination.
std::optional<RoutePick> TakeResumedRoutePick(m2::PointD const & finish);

/// The driver picked a toll-free variant: its routes are built with tolls avoided. When that finds no route (a stop
/// on a toll motorway, the car already on one), build it again with tolls: the pick is a preference, unlike tolls
/// avoided in the driver's settings.
bool RetryPickedVariantWithTolls(bool routeNotFound, bool variantAvoidsTolls, bool userAvoidsTolls);
}  // namespace routing::volt
