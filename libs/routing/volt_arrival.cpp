#include "routing/volt_arrival.hpp"

#include "geometry/mercator.hpp"

#include "base/assert.hpp"

#include <algorithm>

namespace routing
{
namespace volt
{
std::string DebugPrint(ArrivalStatus status)
{
  switch (status)
  {
  case ArrivalStatus::None: return "None";
  case ArrivalStatus::Probable: return "Probable";
  case ArrivalStatus::Confirmed: return "Confirmed";
  }
  UNREACHABLE();
}

void ArrivalDetector::Reset()
{
  m_hasDestination = false;
  m_seenMoving = false;
  ResetApproach();
}

void ArrivalDetector::ResetApproach()
{
  m_still = false;
  m_hasClosest = false;
  m_probable = false;
}

ArrivalStatus ArrivalDetector::OnFix(ArrivalFix const & fix, m2::PointD const & destination)
{
  if (!m_hasDestination || !m_destination.EqualDxDy(destination, mercator::kPointEqualityEps))
  {
    Reset();
    m_hasDestination = true;
    m_destination = destination;
  }

  // An imprecise fix proves nothing, and must not break a stop either (GPS jumps while parked).
  if (fix.m_accuracyM <= 0.0 || fix.m_accuracyM > kArrivalMaxAccuracyM)
    return m_probable ? ArrivalStatus::Probable : ArrivalStatus::None;

  auto const status = Evaluate(fix, destination);
  m_probable = status == ArrivalStatus::Probable;
  return status;
}

ArrivalStatus ArrivalDetector::Evaluate(ArrivalFix const & fix, m2::PointD const & destination)
{
  bool const speedKnown = fix.m_speedMpS >= 0.0;
  if (speedKnown && fix.m_speedMpS >= kArrivalMovingSpeedMpS)
    m_seenMoving = true;

  // Far from the end of the route: motorway, parallel road, bridge or tunnel passing near the destination.
  if (fix.m_remainingRouteM > kArrivalApproachRouteM)
  {
    ResetApproach();
    return ArrivalStatus::None;
  }

  // Not yet driven: the trip has just been started near the destination.
  if (!m_seenMoving)
    return ArrivalStatus::None;

  double const distM = mercator::DistanceOnEarth(fix.m_position, destination);

  bool const maybeStill = !speedKnown || fix.m_speedMpS < kArrivalStillSpeedMpS;
  double const stillRadiusM = std::max(kArrivalStillRadiusM, fix.m_accuracyM);
  if (!maybeStill)
  {
    m_still = false;
  }
  else if (!m_still || mercator::DistanceOnEarth(fix.m_position, m_stillAnchor) > stillRadiusM)
  {
    m_still = true;
    m_stillAnchor = fix.m_position;
    m_stillSinceSec = fix.m_timestampSec;
  }
  double const stillSec = m_still ? fix.m_timestampSec - m_stillSinceSec : 0.0;

  // Passed on the route itself, the router finishes the trip. Off the route, the closest approach is tracked.
  if (!fix.m_onRoute)
  {
    // Driving on (a known speed, so GPS noise around a parked car cannot fake it), but not on a through road.
    bool const drivingSlowly =
        speedKnown && fix.m_speedMpS >= kArrivalStillSpeedMpS && fix.m_speedMpS <= kArrivalPassedMaxSpeedMpS;
    if (drivingSlowly && m_hasClosest && m_closestM <= kArrivalPassedClosestM &&
        distM >= m_closestM + kArrivalPassedMarginM)
      return ArrivalStatus::Confirmed;
    if (!m_hasClosest || distM < m_closestM)
    {
      m_hasClosest = true;
      m_closestM = distM;
    }
  }

  bool const beside = fix.m_fromRouteM > std::max(kArrivalBesideRoadM, fix.m_accuracyM);
  if (m_still && distM <= kArrivalParkedRadiusM && fix.m_remainingRouteM <= kArrivalParkedRouteLeftM)
  {
    if (stillSec >= (beside ? kArrivalParkedBesideDwellSec : kArrivalParkedOnRoadDwellSec))
      return ArrivalStatus::Confirmed;
  }

  if (m_still && stillSec >= kArrivalProbableDwellSec && distM <= kArrivalProbableRadiusM &&
      (!fix.m_onRoute || fix.m_remainingRouteM <= kArrivalProbableRouteLeftM))
  {
    return stillSec >= (beside ? kArrivalNearbyBesideDwellSec : kArrivalNearbyOnRoadDwellSec) ? ArrivalStatus::Confirmed
                                                                                              : ArrivalStatus::Probable;
  }

  return ArrivalStatus::None;
}
}  // namespace volt
}  // namespace routing
