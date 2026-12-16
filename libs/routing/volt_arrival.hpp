#pragma once

#include "geometry/point2d.hpp"

#include <string>

namespace routing
{
namespace volt
{
// VoltNav (FB-029): arrival at the final destination when the router's own end-of-route matching never fires
// (stopped just before the destination, parked in a nearby street, destination passed off the route).
// A straight-line distance alone is not enough: a motorway, a parallel road, a bridge or a tunnel can pass close
// to the destination long before the route reaches it, and a red light or a jam can stop the car nearby. So a fix
// only counts when the route itself is almost over, the GPS is precise, the car has really driven, and either it
// has stayed still long enough or it has clearly passed the destination.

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

/// Stopped right at the destination (e.g. 50 m before it, on the route).
double constexpr kArrivalStopRadiusM = 60.0;
double constexpr kArrivalStopDwellSec = 30.0;
/// Parked in a nearby street, off the route.
double constexpr kArrivalParkedRadiusM = 150.0;
double constexpr kArrivalParkedDwellSec = 60.0;
/// Same, but still matched on the route: longer, so a jam or a red light close to the end does not finish the trip.
double constexpr kArrivalParkedOnRouteDwellSec = 120.0;
/// Destination passed off the route (to look for a parking space): it was approached this close...
double constexpr kArrivalPassedClosestM = 50.0;
/// ...and the car then got this much further away from it...
double constexpr kArrivalPassedMarginM = 40.0;
/// ...without driving faster than this (about 50 km/h), which rules out a through road.
double constexpr kArrivalPassedMaxSpeedMpS = 14.0;

enum class ArrivalReason
{
  None,
  StoppedAtDestination,
  ParkedNearby,
  PassedDestination,
};

std::string DebugPrint(ArrivalReason reason);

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
  /// True when this fix was matched on the route.
  bool m_onRoute = false;
};

/// Fed with every fix of the final leg of a followed route. Intermediate stops (including charging stops) keep the
/// router's own checkpoint passing: the caller never feeds them here.
class ArrivalDetector
{
public:
  ArrivalReason OnFix(ArrivalFix const & fix, m2::PointD const & destination);
  void Reset();

private:
  void ResetApproach();

  bool m_hasDestination = false;
  m2::PointD m_destination;
  bool m_seenMoving = false;

  bool m_still = false;
  m2::PointD m_stillAnchor;
  double m_stillSinceSec = 0.0;

  bool m_hasClosest = false;
  double m_closestM = 0.0;
};
}  // namespace volt
}  // namespace routing
