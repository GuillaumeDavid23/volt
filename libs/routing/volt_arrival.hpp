#pragma once

#include "geometry/point2d.hpp"

#include <string>

namespace routing
{
namespace volt
{
// VoltNav (FB-029): arrival at the final destination when the router's own end-of-route matching never fires.
// Three outcomes are kept apart:
// - Confirmed: the trajectory shows the destination was reached and passed (looking for a parking space off the
//   route), or the car is parked at it: stopped beside its road, or longer than any red light. Or it is parked nearby
//   and has not moved for minutes. Guidance ends.
// - Probable: the car is stopped near the end of the route, or parked near it off the route. Guidance goes on; the
//   app only offers, discreetly, to end it.
// - Nothing: any other stop (red light, jam), even close to the destination.
// A straight-line distance alone never ends guidance: a motorway, a parallel road, a bridge or a tunnel can pass close
// to the destination long before the route reaches it. Nor does a short stop on the road: a red light can be nearby.

/// The route left to drive (from the last position matched on it) must be at most this long.
double constexpr kArrivalApproachRouteM = 300.0;
/// Fixes less precise than this are ignored (they neither count nor break a stop).
double constexpr kArrivalMaxAccuracyM = 30.0;
/// The car must have been seen driving at least this fast since the destination was set.
double constexpr kArrivalMovingSpeedMpS = 3.0;
/// Under this speed (about 7 km/h) the car may be stopped.
double constexpr kArrivalStillSpeedMpS = 2.0;
/// A stop ends when the position moves further than this (or than the fix accuracy) from where it began.
double constexpr kArrivalStillRadiusM = 15.0;

/// Probable: stopped this long, this close to the destination, and either off the route or with at most this
/// much route left. Only an offer to end guidance is shown, so a red light there costs nothing.
double constexpr kArrivalProbableDwellSec = 20.0;
double constexpr kArrivalProbableRadiusM = 150.0;
double constexpr kArrivalProbableRouteLeftM = 150.0;

/// Confirmed (destination passed off the route): it was approached this close...
double constexpr kArrivalPassedClosestM = 35.0;
/// ...and the car then got this much further away from it...
double constexpr kArrivalPassedMarginM = 40.0;
/// ...without driving faster than this (about 50 km/h), which rules out a through road.
double constexpr kArrivalPassedMaxSpeedMpS = 14.0;

/// Confirmed (parked at the destination): stopped this close to it, with at most this much route left...
double constexpr kArrivalParkedRadiusM = 30.0;
double constexpr kArrivalParkedRouteLeftM = 50.0;
/// ...either this far from the road (more than its lanes and the GPS error of the fix)...
double constexpr kArrivalBesideRoadM = 12.0;
double constexpr kArrivalParkedBesideDwellSec = 20.0;
/// ...or on it for longer than a red light lasts (their full cycle is at most 120 s in France).
double constexpr kArrivalParkedOnRoadDwellSec = 130.0;

/// Confirmed (parked nearby): in a car park or the next street, within kArrivalProbableRadiusM. Beside the road for
/// longer than a red light, or on it for longer than a car waits there in a jam without moving.
double constexpr kArrivalNearbyBesideDwellSec = 130.0;
double constexpr kArrivalNearbyOnRoadDwellSec = 300.0;

enum class ArrivalStatus
{
  None,
  Probable,
  Confirmed,
};

std::string DebugPrint(ArrivalStatus status);

struct ArrivalFix
{
  m2::PointD m_position;
  /// Horizontal accuracy in metres, 0 or less when unknown.
  double m_accuracyM = 0.0;
  /// Negative when unknown.
  double m_speedMpS = -1.0;
  double m_timestampSec = 0.0;
  /// Route distance left from the last position matched on the route to its end.
  double m_remainingRouteM = 0.0;
  /// Distance from the fix to the last position matched on the route.
  double m_fromRouteM = 0.0;
  /// True when this fix was matched on the route.
  bool m_onRoute = false;
};

/// Fed with every fix of the final leg of a followed route. Intermediate stops (including charging stops) keep the
/// router's own checkpoint passing: the caller never feeds them here.
class ArrivalDetector
{
public:
  ArrivalStatus OnFix(ArrivalFix const & fix, m2::PointD const & destination);
  void Reset();

private:
  ArrivalStatus Evaluate(ArrivalFix const & fix, m2::PointD const & destination);
  void ResetApproach();

  bool m_hasDestination = false;
  m2::PointD m_destination;
  bool m_seenMoving = false;

  bool m_still = false;
  m2::PointD m_stillAnchor;
  double m_stillSinceSec = 0.0;

  bool m_hasClosest = false;
  double m_closestM = 0.0;

  bool m_probable = false;
};
}  // namespace volt
}  // namespace routing
