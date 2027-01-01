#include "routing/routing_session.hpp"

#include "routing/volt_arrival.hpp"

#include "platform/distance.hpp"
#include "platform/location.hpp"
#include "platform/measurement_utils.hpp"
#include "platform/platform.hpp"

#include "geometry/angles.hpp"
#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"

#include "base/checked_cast.hpp"

#include <algorithm>
#include <cmath>
#include <utility>

namespace
{
int constexpr kOnRouteMissedCount = 10;

double constexpr kShowLanesMinDistInMeters = 500.0;
// VoltNav: 360 m at 130 km/h. The lanes of the view are the ones of the fork: farther, they may not exist yet.
double constexpr kShowJunctionViewMinDistInMeters = 300.0;
double constexpr kShowJunctionViewSec = 10.0;

// @TODO The distance may depend on the current speed.
double constexpr kShowPedestrianTurnInMeters = 20.0;

double constexpr kRunawayDistanceSensitivityMeters = 0.01;

double constexpr kCompletionPercentAccuracy = 5;
}  // namespace

namespace routing
{
using namespace location;
using namespace traffic;

void FormatDistance(double dist, std::string & value, std::string & suffix)
{
  platform::Distance d = platform::Distance::CreateFormatted(dist);
  value = d.GetDistanceString();
  suffix = d.GetUnitsString();
}

RoutingSession::RoutingSession()
  : m_router(nullptr)
  , m_route(nullptr)
  , m_lastResult(nullptr)
  , m_state(SessionState::NoValidRoute)
  , m_isFollowing(false)
  , m_speedCameraManager(m_turnNotificationsMgr)
  , m_routingSettings(GetRoutingSettings(VehicleType::Car))
  , m_passedDistanceOnRouteMeters(0.0)
  , m_lastCompletionPercent(0.0)
{
  // To call |m_changeSessionStateCallback| on |m_state| initialization.
  SetState(SessionState::NoValidRoute);
  m_speedCameraManager.SetRoute(m_route);
}

void RoutingSession::Init(PointCheckCallback const & pointCheckCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  CHECK(!m_router, ());
  m_router = std::make_unique<AsyncRouter>(pointCheckCallback);
  m_router->SetAlternativesCallback([this](std::shared_ptr<RoutesResult> const & alternatives)
  { OnAlternatives(alternatives); });
}

void RoutingSession::OnAlternatives(std::shared_ptr<RoutesResult> const & alternatives)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  // Only for the trip of the route on screen, and never once the driver started it.
  if (m_isFollowing || alternatives->m_routes.empty() || !m_lastResult ||
      m_lastResult->m_voltTripId != alternatives->m_routesId)
    return;
  m_tripVariants = alternatives;
  m_tripVariants->m_activeIdx = 0;
  // The trip's direct route still on screen without its variants: draw them with it, same indices. A position matched
  // on the route during the preview leaves RouteNotStarted, and is no reason to drop them.
  bool shown = false;
  if (m_checkpoints.GetPoints().size() == 2 && IsBuilt() && m_lastResult->m_routes.size() == 1)
  {
    if (alternatives->m_voltActiveDiffMidpoint && alternatives->m_routes.size() > 1)
      m_lastResult->m_routes.front().SetDiffMidpoint(*alternatives->m_voltActiveDiffMidpoint);
    for (size_t i = 1; i < alternatives->m_routes.size(); ++i)
      m_lastResult->m_routes.push_back(alternatives->m_routes[i]);
    shown = alternatives->m_routes.size() > 1;
  }
  if (m_alternativesCallback)
    m_alternativesCallback(*m_tripVariants, shown);
}

bool RoutingSession::SelectTripVariant(size_t idx)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!m_tripVariants || !m_lastResult || idx >= m_tripVariants->m_routes.size())
    return false;
  if (idx == m_tripVariants->m_activeIdx)
    return true;
  // The direct route drawn with its variants: the usual swap, which tells the router too.
  if (m_lastResult->m_voltTripId == m_tripVariants->m_routesId &&
      m_lastResult->m_routes.size() == m_tripVariants->m_routes.size())
    return SwapActiveAlternative(idx);
  if (!m_router->SelectTripVariant(m_tripVariants->m_routesId, idx))
    return false;
  m_tripVariants->m_activeIdx = idx;
  return true;
}

void RoutingSession::BuildRoute(Checkpoints const & checkpoints, uint32_t timeoutSec)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  CHECK(m_router, ());
  m_checkpoints = checkpoints;
  m_router->RetireRoute(m_isFollowing);

  m_isFollowing = false;
  m_routingRebuildCount = -1;  // -1 for the first rebuild.
  m_routingRebuildAnnounceCount = 0;
  ResetTrackGuidance();

  RebuildRoute(checkpoints.GetStart(), m_buildReadyCallback, m_needMoreMapsCallback, m_removeRouteCallback, timeoutSec,
               SessionState::RouteBuilding, false /* adjust */);
}

void RoutingSession::RebuildRoute(m2::PointD const & startPoint, ReadyCallback const & readyCallback,
                                  NeedMoreMapsCallback const & needMoreMapsCallback,
                                  RemoveRouteCallback const & removeRouteCallback, uint32_t timeoutSec,
                                  SessionState routeRebuildingState, bool adjustToPrevRoute)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  CHECK(m_router, ());
  // Rebuilds replace adjustment caches, so the retained result must expose only the followed
  // variant until a new result supplies usable alternatives.
  if (m_lastResult && m_lastResult->m_routes.size() > 1)
  {
    if (m_lastResult->m_activeIdx != 0)
      m_lastResult->m_routes.front() = std::move(m_lastResult->GetActive());
    m_lastResult->m_routes.resize(1);
    m_lastResult->m_activeIdx = 0;
  }
  SetState(routeRebuildingState);

  ++m_routingRebuildCount;
  // VoltNav: the way out of a car park changes without a word, the driver did nothing wrong.
  if (m_isFollowing && m_voltCarPark.IsInside())
    m_routingRebuildAnnounceCount = m_routingRebuildCount;
  auto const & direction =
      m_routingSettings.m_useDirectionForRouteBuilding ? m_positionAccumulator.GetDirection() : m2::PointD::Zero();

  Checkpoints checkpoints(m_checkpoints);
  checkpoints.SetPointFrom(startPoint);
  // Traffic updates reuse the preview options. Rerouting during navigation uses current settings.
  auto const options = m_isFollowing ? std::nullopt : m_routePlanningOptions;
  // Volt: the router reports failures apart from |readyCallback|. Left in RouteRebuilding, the session would never ask
  // for another route: it goes on along the present one, and asks again further on. A first route that failed is no
  // longer being built.
  auto const onFailed = [this]
  {
    if (m_state == SessionState::RouteBuilding)
    {
      SetState(SessionState::NoValidRoute);
      return;
    }
    if (m_state != SessionState::RouteRebuilding || !IsRouteValid())
      return;
    m_moveAwayCounter = 0;
    m_voltDeparture.Reset();
    SetState(SessionState::OnRoute);
  };
  auto const onNeedMoreMaps = [onFailed, needMoreMapsCallback](uint64_t routeId, auto const & absentCountries)
  {
    onFailed();
    if (needMoreMapsCallback)
      needMoreMapsCallback(routeId, absentCountries);
  };
  auto const onRemoveRoute = [onFailed, removeRouteCallback](RouterResultCode code)
  {
    onFailed();
    if (removeRouteCallback)
      removeRouteCallback(code);
  };
  // RoutingManager::InsertRoute draws alternatives only outside navigation, don't pay for them.
  m_router->CalculateRoute(checkpoints, direction, adjustToPrevRoute, !m_isFollowing /* needAlternatives */,
                           [this, readyCallback](std::shared_ptr<RoutesResult> const & result, RouterResultCode code)
  {
    AssignRoute(result, code);
    // VoltNav: the direct route of the same trip comes with the trip's variants (see AssignRoute).
    bool const withTripVariants = std::exchange(m_tripVariantsRedrawn, false);
    readyCallback(withTripVariants ? *m_lastResult : (result ? *result : RoutesResult{}), code);
    // Known from an earlier build of this trip, said again even when the direct route is the only one.
    if (m_alternativesCallback && m_tripVariants && m_lastResult && !m_isFollowing &&
        code == RouterResultCode::NoError && m_checkpoints.GetPoints().size() == 2)
      m_alternativesCallback(*m_tripVariants, withTripVariants /* shown */);
  }, onNeedMoreMaps, onRemoveRoute, m_progressCallback, timeoutSec, options);
}

void RoutingSession::RebuildThrough(Checkpoints const & checkpoints, ReadyCallback const & readyCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  CHECK(m_router, ());
  CHECK(m_isFollowing && !IsTrackRoute(), ());
  SetState(SessionState::RouteRebuilding);

  auto const & direction =
      m_routingSettings.m_useDirectionForRouteBuilding ? m_positionAccumulator.GetDirection() : m2::PointD::Zero();
  auto const onReady = [this, checkpoints, passedIdx = m_checkpoints.GetPassedIdx(), readyCallback](
                           std::shared_ptr<RoutesResult> const & result, RouterResultCode code)
  {
    // A stop passed during the calculation is still among the new points: the driver would be sent back to it.
    if (code == RouterResultCode::NoError && m_checkpoints.GetPassedIdx() != passedIdx)
      code = RouterResultCode::Cancelled;
    if (code == RouterResultCode::NoError && result && result->IsValid())
      m_checkpoints = checkpoints;
    AssignRoute(result, code);
    readyCallback(result ? *result : RoutesResult{}, code);
  };
  // The router reports failures apart, and missing maps also after a route it did find.
  auto const answered = std::make_shared<bool>(false);
  m_router->CalculateRoute(checkpoints, direction, false /* adjustToPrevRoute */, false /* needAlternatives */,
                           [onReady, answered](std::shared_ptr<RoutesResult> const & result, RouterResultCode code)
  {
    *answered = true;
    onReady(result, code);
  }, [onReady, answered](uint64_t, auto const &)
  {
    if (!*answered)
      onReady(nullptr, RouterResultCode::NeedMoreMaps);
  }, [onReady](RouterResultCode code) { onReady(nullptr, code); }, m_progressCallback, RouterDelegate::kNoTimeout);
}

bool RoutingSession::FollowTripVariant(size_t idx, Checkpoints const & checkpoints, ReadyCallback const & readyCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!m_isFollowing || IsTrackRoute() || !m_tripVariants || idx >= m_tripVariants->m_routes.size())
    return false;
  auto const tripId = m_tripVariants->m_routesId;
  auto const former = m_tripVariants->m_activeIdx;
  if (idx == former || !m_router->SelectTripVariant(tripId, idx))
    return false;
  m_tripVariants->m_activeIdx = idx;
  RebuildThrough(checkpoints, [this, tripId, former, readyCallback](RoutesResult const & result, RouterResultCode code)
  {
    if (code != RouterResultCode::NoError && m_tripVariants && m_tripVariants->m_routesId == tripId &&
        m_router->SelectTripVariant(tripId, former))
    {
      m_tripVariants->m_activeIdx = former;
    }
    readyCallback(result, code);
  });
  return true;
}

m2::PointD RoutingSession::GetEndPoint() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_checkpoints.GetFinish();
}

void RoutingSession::RemoveRoute()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());

  m_lastDistance = 0.0;
  m_moveAwayCounter = 0;
  m_voltDeparture.Reset();
  m_voltUnseen.reset();
  m_voltCarPark.OnNewRoute();
  m_voltAwayInCarPark = false;
  m_voltBesideInCarPark = false;
  m_turnNotificationsMgr.Reset();

  m_route.reset();
  m_lastResult.reset();
  m_speedCameraManager.Reset();
  m_speedCameraManager.SetRoute(m_route);
}

void RoutingSession::RebuildRouteOnTrafficUpdate()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!m_router->IsTrafficSensitive())
    return;

  m2::PointD startPoint;

  {
    startPoint = m_lastGoodPosition;

    switch (m_state)
    {
    case SessionState::NoValidRoute:
    case SessionState::RouteFinished: return;

    case SessionState::RouteBuilding:
    case SessionState::RouteNotStarted:
    case SessionState::RouteNoFollowing:
    case SessionState::RouteRebuilding: startPoint = m_checkpoints.GetPointFrom(); break;

    case SessionState::OnRoute:
    case SessionState::RouteNeedRebuild: break;
    }

    // Cancel current route building.
    m_router->ClearState();
  }

  RebuildRoute(startPoint, m_rebuildReadyCallback, nullptr /* needMoreMapsCallback */,
               nullptr /* removeRouteCallback */, RouterDelegate::kNoTimeout, SessionState::RouteRebuilding,
               false /* adjustToPrevRoute */);
}

bool RoutingSession::IsActive() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return (m_state != SessionState::NoValidRoute);
}

bool RoutingSession::IsNavigable() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return (m_state == SessionState::RouteNotStarted || m_state == SessionState::OnRoute ||
          m_state == SessionState::RouteFinished || IsOffTrack());
}

bool RoutingSession::IsBuilt() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return (IsNavigable() || m_state == SessionState::RouteNeedRebuild);
}

bool RoutingSession::IsBuilding() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return (m_state == SessionState::RouteBuilding || m_state == SessionState::RouteRebuilding);
}

bool RoutingSession::IsBuildingOnly() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_state == SessionState::RouteBuilding;
}

bool RoutingSession::IsRebuildingOnly() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_state == SessionState::RouteRebuilding;
}

bool RoutingSession::IsFinished() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_state == SessionState::RouteFinished;
}

bool RoutingSession::IsNoFollowing() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_state == SessionState::RouteNoFollowing;
}

bool RoutingSession::IsOnRoute() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return (m_state == SessionState::OnRoute);
}

bool RoutingSession::IsFollowing() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_isFollowing;
}

void RoutingSession::Reset(bool keepTrip)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  ASSERT(m_router != nullptr, ());

  RemoveRoute();
  if (!keepTrip)
    m_tripVariants.reset();
  m_voltArrival.Reset();
  m_voltArrivalProbable = false;
  m_voltCarPark.Reset();
  SetState(SessionState::NoValidRoute);
  if (keepTrip)
    m_router->RetireRoute(m_isFollowing);
  else
    m_router->ClearState();
  m_routePlanningOptions.reset();

  m_passedDistanceOnRouteMeters = 0.0;
  m_isFollowing = false;
  m_lastCompletionPercent = 0;

  // reset announcement counters
  m_routingRebuildCount = -1;
  m_routingRebuildAnnounceCount = 0;
  ResetTrackGuidance();
}

bool RoutingSession::ReleaseMaps()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_router->ClearState();
  if (m_state != SessionState::RouteRebuilding)
    return false;
  // The cancelled calculation will not answer: left in RouteRebuilding, the session would never ask again.
  if (IsRouteValid())
  {
    m_moveAwayCounter = 0;
    m_voltDeparture.Reset();
    SetState(SessionState::OnRoute);
  }
  return true;
}

bool RoutingSession::IsTrackRoute() const
{
  return m_route && m_route->IsTrack();
}

bool RoutingSession::IsOffTrack() const
{
  return m_state == SessionState::RouteNeedRebuild && IsTrackRoute();
}

void RoutingSession::ResetTrackGuidance()
{
  m_reachedFollowedTrack = false;
  m_pendingTrackNotification = TrackNotification::None;
}

void RoutingSession::SetState(SessionState state)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (m_changeSessionStateCallback && m_state != state)
    m_changeSessionStateCallback(m_state, state);

  m_state = state;
}

SessionState RoutingSession::OnLocationPositionChanged(GpsInfo const & info)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  ASSERT_NOT_EQUAL(m_state, SessionState::NoValidRoute, ());

  if (m_state == SessionState::RouteFinished || m_state == SessionState::RouteBuilding ||
      m_state == SessionState::RouteNoFollowing || m_state == SessionState::NoValidRoute)
  {
    return m_state;
  }

  // Note. The route may not be valid here. It happens in case when while the first route
  // build is cancelled because of traffic jam were downloaded. After that route rebuilding
  // happens. While the rebuilding may be called OnLocationPositionChanged(...)
  if (!IsRouteValid())
    return m_state;

  // Preview and uncertain fixes must not establish source progress, visits or arrivals.
  if (IsTrackRoute() && (!m_isFollowing || info.m_horizontalAccuracy > m_routingSettings.m_matchingThresholdM))
    return m_state;

  m_turnNotificationsMgr.SetSpeedMetersPerSecond(info.m_speed);

  auto const formerIter = m_route->GetCurrentIteratorTurn();
  double const formerDistanceM = m_route->GetCurrentDistanceFromBeginMeters();
  bool matched = m_route->MoveIterator(info);
  if (PassVoltStopsGoneByUnseen(info, matched && m_route->GetCurrentDistanceFromBeginMeters() > formerDistanceM + 1.0))
    matched = m_route->MoveIterator(info);

  // VoltNav (FB-029): arrival the router's own end-of-route matching misses (parked at the destination,
  // or destination passed off the route), instead of leaving guidance open or rebuilding a route to it.
  if (IsVoltArrival(info, matched))
  {
    m_passedDistanceOnRouteMeters += m_route->GetCurrentDistanceFromBeginMeters();
    SetState(SessionState::RouteFinished);
    return m_state;
  }

  UpdateVoltCarPark(info, matched);
  if (HasVoltLeftRoute(info))
  {
    // Asked once: a calculation under way will bring the new route.
    if (m_state != SessionState::RouteRebuilding)
      SetState(SessionState::RouteNeedRebuild);
    return m_state;
  }

  if (matched)
  {
    m_moveAwayCounter = 0;
    m_lastDistance = 0.0;

    if (IsTrackRoute() && m_route->GetCurrentDistanceFromBeginMeters() >= *m_route->GetTrackStartDistanceMeters())
    {
      m_reachedFollowedTrack = true;
      m_pendingTrackNotification = TrackNotification::None;
    }

    // VoltNav: a stop or the destination passed during the preview is still ahead when guidance starts.
    if (m_isFollowing)
      PassCheckpoints();

    if (m_checkpoints.IsFinished())
    {
      m_passedDistanceOnRouteMeters += m_route->GetTotalDistanceMeters();
      SetState(SessionState::RouteFinished);
    }
    else
    {
      SetState(SessionState::OnRoute);
      m_speedCameraManager.OnLocationPositionChanged(info);
    }

    if (m_userCurrentPositionValid)
      m_lastGoodPosition = m_userCurrentPosition;

    auto const curIter = m_route->GetCurrentIteratorTurn();
    // If we are moving to the next segment after passing the turn
    // it means the turn is changed. So the |m_onNewTurn| should be called.
    if (IsNormalTurn(formerIter) && formerIter.m_index < curIter.m_index && m_onNewTurn)
      m_onNewTurn();

    return m_state;
  }

  if (m_state != SessionState::RouteNeedRebuild && m_state != SessionState::RouteRebuilding)
  {
    // Distance from the last known projection on route
    // (check if we are moving far from the last known projection).
    auto const & lastGoodPoint = m_route->GetCurrentIter().m_pt;
    double const dist =
        mercator::DistanceOnEarth(lastGoodPoint, mercator::FromLatLon(info.m_latitude, info.m_longitude));
    if (AlmostEqualAbs(dist, m_lastDistance, kRunawayDistanceSensitivityMeters))
      return m_state;

    if (!info.HasSpeed() || info.m_speed < m_routingSettings.m_minSpeedForRouteRebuildMpS)
      m_moveAwayCounter += 1;
    else
      m_moveAwayCounter += 2;

    m_lastDistance = dist;

    if (m_moveAwayCounter > kOnRouteMissedCount && m_voltCarPark.MayRebuild(info.m_timestamp, dist))
    {
      if (m_reachedFollowedTrack)
      {
        if (m_isFollowing && m_turnNotificationsMgr.IsEnabled())
          m_pendingTrackNotification = TrackNotification::Departure;
        m_reachedFollowedTrack = false;
      }
      SetState(SessionState::RouteNeedRebuild);
    }
  }

  return m_state;
}

void GetRoadShieldsInfo(RouteSegment::RoadNameInfo const & road, FollowingInfo::RoadShieldInfo & info)
{
  std::string const & mwmName = road.m_mwmId.GetMwmName();
  info.m_targetRoadShields = ftypes::GetRoadShields(mwmName, road.HasExitInfo() ? road.m_destination_ref : road.m_ref);
  info.m_targetRoadShieldsPosition = {0, 0};
  info.m_junctionInfo = ftypes::GetRoadShields(mwmName, road.m_junction_ref);
  info.m_junctionInfoPosition = {0, 0};
}

std::string GetRoadShieldsText(ftypes::RoadShieldsSetT const & roadShields, bool const withBraces = true)
{
  std::string text;
  for (size_t i = 0; i < roadShields.size(); ++i)
  {
    text += (withBraces ? "[" : "") + roadShields[i].m_name + (withBraces ? "]" : "");
    if (i < roadShields.size() - 1)
      text += " ";
  }
  return text;
}

// For next street returns "[ref] name" .
// For highway exits (or main roads with exit info) returns "[junction:ref]: [target:ref] > target".
// If no |target| - it will be replaced by |name| of next street.
// If no |target:ref| - it will be replaced by |ref| of next road.
// So if link has no info at all, "[ref] name" of next will be returned (as for next street).
void GetFullRoadName(RouteSegment::RoadNameInfo const & road, FollowingInfo::RoadShieldInfo & roadShields,
                     std::string & name)
{
  GetRoadShieldsInfo(road, roadShields);

  name.clear();
  if (road.HasExitInfo())
  {
    if (!roadShields.m_junctionInfo.empty())
    {
      name += GetRoadShieldsText(roadShields.m_junctionInfo, /* withBraces */ false);
      roadShields.m_junctionInfoPosition = {0, base::asserted_cast<uint16_t>(strings::Utf8Length(name))};
    }

    if (!roadShields.m_targetRoadShields.empty())
    {
      std::string const & shieldsText = GetRoadShieldsText(roadShields.m_targetRoadShields);
      if (!name.empty())
        name += " : ";
      roadShields.m_targetRoadShieldsPosition.first = base::asserted_cast<uint16_t>(strings::Utf8Length(name));
      name += shieldsText;
      roadShields.m_targetRoadShieldsPosition.second = base::asserted_cast<uint16_t>(strings::Utf8Length(name));
    }

    if (!road.m_destination.empty())
      name += std::string(name.empty() ? "" : " ") + "> " + road.m_destination;
    else if (!road.m_name.empty())
      name += (roadShields.m_targetRoadShields.empty() ? std::string(name.empty() ? "" : " ") : " : ") + road.m_name;
  }
  else
  {
    if (!roadShields.m_targetRoadShields.empty())
    {
      name = GetRoadShieldsText(roadShields.m_targetRoadShields);
      roadShields.m_targetRoadShieldsPosition = {0, base::asserted_cast<uint16_t>(strings::Utf8Length(name))};
    }
    if (!road.m_name.empty())
      name += (name.empty() ? "" : " ") + road.m_name;
  }
}

void RoutingSession::GetRouteFollowingInfo(FollowingInfo & info) const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());

  if (!IsRouteValid())
  {
    // nothing should be displayed on the screen about turns if these lines are executed
    info = FollowingInfo();
    return;
  }

  if (!IsNavigable())
  {
    info = FollowingInfo();
    // Volt: what is left from the last point on the route while another one is built, not the whole trip.
    info.m_distToTarget = platform::Distance::CreateFormatted(m_route->GetCurrentDistanceToEndMeters());
    info.m_time = static_cast<int>(m_route->GetCurrentTimeToEndSec());
    info.m_completionPercent = GetCompletionPercent();
    return;
  }

  // VoltNav: as off a track, the next turn means nothing from the far side of a car park.
  bool const offTrack = IsOffTrack() || IsVoltInCarPark();
  // Clear guidance from the frozen iterator while retaining off-track metrics.
  if (offTrack)
    info = FollowingInfo();

  info.m_distToTarget = platform::Distance::CreateFormatted(m_route->GetCurrentDistanceToEndMeters());
  info.m_time = static_cast<int>(m_route->GetCurrentTimeToEndSec());
  info.m_completionPercent = GetCompletionPercent();
  if (offTrack)
    return;

  double distanceToTurnMeters = 0.;
  turns::TurnItem turn;
  m_route->GetNearestTurn(distanceToTurnMeters, turn);
  info.m_distToTurn = platform::Distance::CreateFormatted(distanceToTurnMeters);
  info.m_turn = turn.m_turn;

  SpeedInUnits const speedLimit = m_route->GetCurrentSpeedLimit();
  if (speedLimit.IsNumeric())
    info.m_speedLimitMps = measurement_utils::KmphToMps(speedLimit.GetSpeedKmPH());
  else if (speedLimit.GetSpeed() == kNoneMaxSpeed)
    info.m_speedLimitMps = 0;
  else
    info.m_speedLimitMps = -1.0;

  // The turn after the next one.
  if (m_routingSettings.m_showTurnAfterNext)
    info.m_nextTurn = m_turnNotificationsMgr.GetSecondTurnNotification();
  else
    info.m_nextTurn = routing::turns::CarDirection::None;

  info.m_exitNum = turn.m_exitNum;

  RouteSegment::RoadNameInfo currentRoadNameInfo;
  m_route->GetCurrentStreetName(currentRoadNameInfo);
  GetFullRoadName(currentRoadNameInfo, info.m_currentStreetShields, info.m_currentStreetName);

  RouteSegment::RoadNameInfo nextRoadNameInfo;
  m_route->GetNextTurnStreetName(nextRoadNameInfo);
  GetFullRoadName(nextRoadNameInfo, info.m_nextStreetShields, info.m_nextStreetName);

  RouteSegment::RoadNameInfo nextNextRoadNameInfo;
  m_route->GetNextNextTurnStreetName(nextNextRoadNameInfo);
  GetFullRoadName(nextNextRoadNameInfo, info.m_nextNextStreetShields, info.m_nextNextStreetName);

  // Lane information
  info.m_lanes.clear();
  if (distanceToTurnMeters < kShowLanesMinDistInMeters || m_route->GetCurrentTimeToNearestTurnSec() < 60.0)
    info.m_lanes = turn.m_lanes;

  // VoltNav: junction view of the next fork.
  info.m_junctionView.reset();
  if (distanceToTurnMeters < kShowJunctionViewMinDistInMeters ||
      m_route->GetCurrentTimeToNearestTurnSec() < kShowJunctionViewSec)
    info.m_junctionView = turn.m_junctionView;
  info.m_distToForkMeters = distanceToTurnMeters;

  // Pedestrian info.
  info.m_pedestrianTurn =
      (distanceToTurnMeters < kShowPedestrianTurnInMeters) ? turn.m_pedestrianTurn : turns::PedestrianDirection::None;
}

double RoutingSession::GetCompletionPercent() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!IsRouteValid())
    return 0;

  double const denominator = m_passedDistanceOnRouteMeters + m_route->GetTotalDistanceMeters();
  if (denominator == 0.0)
    return 0;

  double const percent =
      100.0 * (m_passedDistanceOnRouteMeters + m_route->GetCurrentDistanceFromBeginMeters()) / denominator;
  if (percent - m_lastCompletionPercent > kCompletionPercentAccuracy)
    m_lastCompletionPercent = percent;
  return percent;
}

bool RoutingSession::IsVoltArrival(location::GpsInfo const & info, bool matched)
{
  m_voltArrivalProbable = false;
  // Final leg of a followed route only: intermediate and charging stops keep the router's checkpoint passing.
  if (IsTrackRoute() || !m_isFollowing || m_checkpoints.GetPassedIdx() + 1 < m_checkpoints.GetNumSubroutes())
    return false;

  volt::ArrivalFix fix;
  fix.m_position = mercator::FromLatLon(info.m_latitude, info.m_longitude);
  fix.m_accuracyM = info.m_horizontalAccuracy;
  fix.m_speedMpS = info.HasSpeed() ? info.m_speed : -1.0;
  fix.m_timestampSec = info.m_timestamp;
  fix.m_remainingRouteM = m_route->GetCurrentDistanceToEndMeters();
  fix.m_fromRouteM = mercator::DistanceOnEarth(m_route->GetCurrentIter().m_pt, fix.m_position);
  fix.m_onRoute = matched;
  auto const status = m_voltArrival.OnFix(fix, m_checkpoints.GetFinish());
  // Only a confirmed arrival ends guidance; a probable one is offered to the user (IsVoltArrivalProbable).
  m_voltArrivalProbable = status == volt::ArrivalStatus::Probable;
  if (status != volt::ArrivalStatus::Confirmed)
    return false;
  LOG(LINFO, ("VoltNav arrival confirmed"));
  return true;
}

bool RoutingSession::PassVoltStopsGoneByUnseen(location::GpsInfo const & info, bool goesOn)
{
  double constexpr kMaxAccuracyM = 50.0;
  double constexpr kUnseenSec = 10.0;
  double constexpr kMaxSpeedMpS = 60.0;
  double constexpr kMinSpeedMpS = 3.0;
  double constexpr kMinCosine = 0.7;
  int constexpr kFixes = 2;

  size_t const passedIdx = m_checkpoints.GetPassedIdx();
  if (IsTrackRoute() || !m_isFollowing || passedIdx + 1 >= m_checkpoints.GetNumSubroutes())
  {
    m_voltUnseen.reset();
    m_voltLastFixSec = info.m_timestamp;
    return false;
  }
  if (info.m_horizontalAccuracy > kMaxAccuracyM)
    return false;

  double const lastSec = std::exchange(m_voltLastFixSec, info.m_timestamp);
  if (goesOn)
  {
    m_voltUnseen.reset();
    return false;
  }
  if (!m_voltUnseen && lastSec > 0.0 && info.m_timestamp - lastSec >= kUnseenSec)
    m_voltUnseen = {lastSec, m_route->GetCurrentDistanceFromBeginMeters()};
  if (!m_voltUnseen || !info.HasBearing() || info.m_speed < kMinSpeedMpS)
    return false;

  // The closest leg further on that goes the way the car does.
  auto const position = mercator::FromLatLon(info.m_latitude, info.m_longitude);
  double const bearing = math::DegToRad(info.m_bearing);
  m2::PointD const heading(std::sin(bearing), std::cos(bearing));
  double nearestM = std::max(m_routingSettings.m_matchingThresholdM, info.m_horizontalAccuracy);
  double const reachM = m_voltUnseen->m_fromBeginM + (info.m_timestamp - m_voltUnseen->m_sec) * kMaxSpeedMpS;
  auto const & poly = m_route->GetPoly();
  auto const & subroutes = m_route->GetSubroutes();
  std::optional<size_t> foundIdx;
  for (size_t leg = passedIdx + 1; leg < subroutes.size(); ++leg)
  {
    for (size_t i = subroutes[leg].GetBeginSegmentIdx(); i < subroutes[leg].GetEndSegmentIdx(); ++i)
    {
      auto const direction = poly.GetPoint(i + 1) - poly.GetPoint(i);
      if (direction.IsAlmostZero() || m2::DotProduct(direction.Normalize(), heading) < kMinCosine)
        continue;
      auto const closest =
          m2::ParametrizedSegment<m2::PointD>(poly.GetPoint(i), poly.GetPoint(i + 1)).ClosestPointTo(position);
      double const beginM = i == 0 ? 0.0 : m_route->GetRouteSegments()[i - 1].GetDistFromBeginningMeters();
      if (beginM + mercator::DistanceOnEarth(poly.GetPoint(i), closest) > reachM)
        break;
      double const fromLegM = mercator::DistanceOnEarth(closest, position);
      if (fromLegM < nearestM)
      {
        nearestM = fromLegM;
        foundIdx = leg;
      }
    }
  }
  if (!foundIdx)
  {
    m_voltUnseen->m_fixesFurtherOn = 0;
    return false;
  }
  if (++m_voltUnseen->m_fixesFurtherOn < kFixes)
    return false;

  LOG(LINFO, ("VoltNav: stops gone by without a position:", *foundIdx - passedIdx));
  m_voltUnseen.reset();
  for (size_t leg = passedIdx; leg < *foundIdx; ++leg)
    PassCheckpoint();
  return true;
}

bool RoutingSession::HasVoltLeftRoute(location::GpsInfo const & info)
{
  if (IsTrackRoute() || !m_isFollowing)
    return false;
  // At the destination the car looks for its place, which is what IsVoltArrival is for.
  if (m_checkpoints.GetPassedIdx() + 1 >= m_checkpoints.GetNumSubroutes() &&
      m_route->GetCurrentDistanceToEndMeters() < volt::kArrivalApproachRouteM)
  {
    m_voltDeparture.Reset();
    return false;
  }

  // Aisles run side by side.
  if (m_voltCarPark.IsInside())
  {
    m_voltDeparture.Reset();
    return false;
  }

  auto const position = mercator::FromLatLon(info.m_latitude, info.m_longitude);
  volt::DepartureFix fix;
  fix.m_accuracyM = info.m_horizontalAccuracy;
  fix.m_speedMpS = info.HasSpeed() ? info.m_speed : -1.0;
  fix.m_timestampSec = info.m_timestamp;
  fix.m_fromRouteM = mercator::DistanceOnEarth(m_route->GetCurrentIter().m_pt, position);

  // The matching looks for a near position and can lag behind in a loop or a hairpin: the route ahead counts too.
  if (fix.m_fromRouteM >= volt::kDepartureBackM)
  {
    double constexpr kAheadM = 1000.0;
    auto const & poly = m_route->GetPoly();
    double aheadM = 0.0;
    for (size_t i = m_route->GetCurrentIter().m_ind; i + 1 < poly.GetSize() && aheadM < kAheadM; ++i)
    {
      m2::ParametrizedSegment<m2::PointD> const segment(poly.GetPoint(i), poly.GetPoint(i + 1));
      fix.m_fromRouteM =
          std::min(fix.m_fromRouteM, mercator::DistanceOnEarth(segment.ClosestPointTo(position), position));
      aheadM += mercator::DistanceOnEarth(poly.GetPoint(i), poly.GetPoint(i + 1));
    }
  }

  double otherRoadM = -1.0;
  if (!m_voltDeparture.HasLeft() && info.HasBearing() && volt::DepartureDetector::IsWorthChecking(fix))
  {
    double const bearing = math::DegToRad(info.m_bearing);
    EdgeProj proj;
    if (m_router->FindClosestProjectionToRoad(position, {std::sin(bearing), std::cos(bearing)},
                                              m_routingSettings.m_matchingThresholdM, proj))
    {
      otherRoadM = mercator::DistanceOnEarth(proj.m_point, position);
    }
  }
  bool const hadLeft = m_voltDeparture.HasLeft();
  bool const left = m_voltDeparture.OnFix(fix, otherRoadM);
  if (left && !hadLeft)
    LOG(LINFO, ("VoltNav: on another road,", fix.m_fromRouteM, "m from the route"));
  return left;
}

void RoutingSession::UpdateVoltCarPark(location::GpsInfo const & info, bool matched)
{
  m_voltAwayInCarPark = false;
  m_voltBesideInCarPark = false;
  if (IsTrackRoute() || !m_isFollowing)
    return;

  volt::CarParkFix fix;
  fix.m_accuracyM = info.m_horizontalAccuracy;
  fix.m_speedMpS = info.HasSpeed() ? info.m_speed : -1.0;
  fix.m_timestampSec = info.m_timestamp;
  auto const position = mercator::FromLatLon(info.m_latitude, info.m_longitude);
  bool const besideRoute =
      !matched || mercator::DistanceOnEarth(m_route->GetCurrentIter().m_pt, position) > volt::kCarParkBesideRouteM;

  // On its route, the car needs no other one: nothing to read.
  volt::RoadsAround roads;
  bool read = false;
  if ((besideRoute || m_voltCarPark.IsInside()) && volt::CarParkDetector::IsWorthChecking(fix))
  {
    double const bearing = math::DegToRad(info.m_bearing);
    auto const direction = info.HasBearing() ? m2::PointD(std::sin(bearing), std::cos(bearing)) : m2::PointD::Zero();
    read = m_router->FindVoltRoadsAround(position, direction, m_routingSettings.m_matchingThresholdM, roads);
  }
  m_voltCarPark.OnFix(fix, read ? &roads : nullptr);
  m_voltAwayInCarPark = !matched && m_voltCarPark.IsInside();
  m_voltBesideInCarPark = besideRoute && m_voltCarPark.IsInside();
}

bool RoutingSession::IsVoltInCarPark() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_isFollowing && m_voltAwayInCarPark && m_state != SessionState::RouteFinished;
}

bool RoutingSession::IsVoltArrivalProbable() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_voltArrivalProbable && m_state != SessionState::RouteFinished;
}

void RoutingSession::PassCheckpoints()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  while (!m_checkpoints.IsFinished() && m_route->IsSubroutePassed(m_checkpoints.GetPassedIdx()))
    PassCheckpoint();
}

void RoutingSession::PassCheckpoint()
{
  m_route->PassNextSubroute();
  // Keep the active RouteBase in m_lastResult in sync so a later RouteCall (e.g. drape engine
  // reinit) doesn't re-render already-passed subroutes via InsertSingleRoute's
  // route.GetCurrentSubrouteIdx() loop start.
  if (m_lastResult)
  {
    CHECK(m_lastResult->IsValid(), ());
    m_lastResult->GetActive().SetCurrentSubrouteIdx(m_route->GetCurrentSubrouteIdx());
  }

  m_checkpoints.PassNextPoint();
  LOG(LINFO, ("Pass checkpoint, ", m_checkpoints));
  if (m_checkpointCallback)
    m_checkpointCallback(m_checkpoints.GetPassedIdx());
}

bool RoutingSession::PassVoltStop()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!m_isFollowing || IsTrackRoute() || !IsRouteValid())
    return false;
  if (m_checkpoints.GetPassedIdx() + 1 >= m_checkpoints.GetNumSubroutes())
    return false;
  PassCheckpoint();
  return true;
}

std::string RoutingSession::GenerateTrackApproachNotification()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (m_pendingTrackNotification != TrackNotification::Approach)
    return {};
  m_pendingTrackNotification = TrackNotification::None;
  ASSERT(m_isFollowing && IsTrackRoute() && m_turnNotificationsMgr.IsEnabled(), ());
  auto text = m_turnNotificationsMgr.GenerateTrackApproachText();
  ASSERT(!text.empty(), ());
  return text;
}

namespace
{
/// VoltNav: what the road sign of the next turn says (number of the exit, road, first two towns), empty when the map
/// has no sign there. Unlike the names of the streets, it is announced by default: it is what the driver looks for.
RouteSegment::RoadNameInfo GetVoltSign(RouteSegment::RoadNameInfo sign)
{
  if (!sign.HasExitTextInfo())
    return {};

  sign.m_name.clear();
  sign.m_ref.clear();
  auto end = sign.m_destination.find_first_of(",;");
  if (end != std::string::npos)
    end = sign.m_destination.find_first_of(",;", end + 1);
  if (end != std::string::npos)
    sign.m_destination.erase(end);
  return sign;
}
}  // namespace

void RoutingSession::GenerateNotifications(std::vector<std::string> & notifications, bool announceStreets)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  notifications.clear();

  auto const trackNotification = std::exchange(m_pendingTrackNotification, TrackNotification::None);
  if (trackNotification != TrackNotification::None)
  {
    ASSERT(m_isFollowing && IsTrackRoute() && m_turnNotificationsMgr.IsEnabled(), ());
    auto text = trackNotification == TrackNotification::Approach ? m_turnNotificationsMgr.GenerateTrackApproachText()
                                                                 : m_turnNotificationsMgr.GenerateOffTrackText();
    ASSERT(!text.empty(), ());
    notifications.emplace_back(std::move(text));
    return;
  }
  // Geometric rebuilds keep following the track rather than calculating a new road route.
  if (!IsTrackRoute() && m_routingRebuildCount > m_routingRebuildAnnounceCount)
  {
    m_routingRebuildAnnounceCount = m_routingRebuildCount;
    notifications.emplace_back(m_turnNotificationsMgr.GenerateRecalculatingText());
    return;
  }

  // Off-track metrics remain available, but turn guidance waits for a rejoin.
  if (!m_routingSettings.m_soundDirection || !IsRouteValid() || !IsNavigable() || IsOffTrack() || IsVoltInCarPark())
    return;

  // Generate turns notifications.
  std::vector<turns::TurnItemDist> turns;
  if (m_route->GetNextTurns(turns))
  {
    RouteSegment::RoadNameInfo nextStreetInfo;

    // VoltNav: a roundabout leads to the road after its exit, not to its ring.
    if (turns.size() > 1 && turns[0].m_turnItem.m_turn == turns::CarDirection::EnterRoundAbout &&
        turns[1].m_turnItem.m_turn == turns::CarDirection::LeaveRoundAbout)
      m_route->GetNextNextTurnStreetName(nextStreetInfo);
    else
      m_route->GetNextTurnStreetName(nextStreetInfo);

    // Names of the streets only if TtsStreetNames is enabled.
    if (!announceStreets)
      nextStreetInfo = m_turnNotificationsMgr.AreSignsAnnounced() ? GetVoltSign(std::move(nextStreetInfo))
                                                                  : RouteSegment::RoadNameInfo{};

    m_turnNotificationsMgr.GenerateTurnNotifications(turns, notifications, nextStreetInfo);
  }

  m_speedCameraManager.GenerateNotifications(notifications);

  // Log turn notifications TTS
  for (auto const & n : notifications)
    LOG(LDEBUG, ("TTS:", n));
}

void RoutingSession::AssignRoute(std::shared_ptr<RoutesResult> const & result, RouterResultCode e)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());

  if (e != RouterResultCode::NoError || !result || !result->IsValid())
  {
    // Route building was not success. If the former route is valid let's continue moving along it.
    // If not, let's set corresponding state.
    if (IsRouteValid())
      SetState(SessionState::OnRoute);
    else
      SetState(SessionState::NoValidRoute);
    return;
  }

  // Promote the active alternative (RouteBase) to a followed Route.
  auto route = std::make_shared<Route>(result->GetActive());
  // A rebuild can finish after a rejoin; an off-track rebuild needs a fresh approach.
  if (m_isFollowing && m_reachedFollowedTrack && IsTrackRoute() && route->IsTrack())
    route->CopyTrackMatchingState(*m_route);

  // Volt: counted once, when the route is replaced: a rebuild that fails keeps the route and its own progress.
  // A frozen track retains its prefix; adding it here would count that distance twice.
  if (m_isFollowing && IsRouteValid() && !IsTrackRoute())
    m_passedDistanceOnRouteMeters += m_route->GetCurrentDistanceFromBeginMeters();

  RemoveRoute();
  SetState(SessionState::RouteNotStarted);
  m_lastCompletionPercent = 0;

  m_checkpoints.SetPointFrom(route->GetPoly().Front());
  route->SetRoutingSettings(m_routingSettings);
  m_route = route;
  // Navigation may have matched a rejoin on the retained route during calculation.
  m_reachedFollowedTrack = m_reachedFollowedTrack && IsTrackRoute();

  m_lastResult = result;

  // VoltNav: variants of another trip are not this route's. A direct route asked again for the same trip (stops
  // removed, battery changed) is the picked variant: shown with the others, same indices.
  if (m_tripVariants && result->m_voltTripId != m_tripVariants->m_routesId)
  {
    m_tripVariants.reset();
  }
  else if (m_tripVariants && !m_isFollowing && m_checkpoints.GetPoints().size() == 2 && result->m_routes.size() == 1 &&
           m_tripVariants->m_routes.size() > 1)
  {
    auto merged = std::make_shared<RoutesResult>(*m_tripVariants);
    merged->m_routesId = result->m_routesId;
    merged->m_voltTripId = result->m_voltTripId;
    merged->m_routes[merged->m_activeIdx] = result->m_routes.front();
    m_lastResult = std::move(merged);
    m_tripVariantsRedrawn = true;
  }

  m_speedCameraManager.Reset();
  m_speedCameraManager.SetRoute(m_route);
}

bool RoutingSession::SwapActiveAlternative(size_t idx)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!m_lastResult || idx >= m_lastResult->m_routes.size() || idx == m_lastResult->m_activeIdx)
    return false;

  // Validate the cache generation before changing the GUI-owned selection.
  if (!m_router || !m_router->SwapAltRouteToActive(m_lastResult->m_routesId, idx))
    return false;

  m_lastResult->m_activeIdx = idx;
  if (m_tripVariants && m_tripVariants->m_routesId == m_lastResult->m_voltTripId)
    m_tripVariants->m_activeIdx = idx;
  // Promote the newly-active RouteBase to a followed Route, preserving the session's routing settings.
  auto route = std::make_shared<Route>(m_lastResult->GetActive());
  route->SetRoutingSettings(m_routingSettings);
  m_route = route;

  // Reset all per-route state tied to the previous active's geometry so the new alternative
  // starts with a clean follow/match/notify pipeline. Mirrors RemoveRoute() + AssignRoute()
  // for the bits that matter when m_lastResult itself is reused.
  m_lastDistance = 0.0;
  m_moveAwayCounter = 0;
  m_voltDeparture.Reset();
  m_voltUnseen.reset();
  m_lastCompletionPercent = 0;
  m_passedDistanceOnRouteMeters = 0.0;
  m_turnNotificationsMgr.Reset();
  ResetTrackGuidance();
  m_checkpoints.SetPointFrom(m_route->GetPoly().Front());

  m_speedCameraManager.Reset();
  m_speedCameraManager.SetRoute(m_route);
  return true;
}

void RoutingSession::AssignRouteForTesting(Route && route, RouterResultCode e)
{
  auto result = std::make_shared<RoutesResult>();
  if (route.IsValid())
    result->m_routes.emplace_back(std::move(static_cast<RouteBase &>(route)));
  AssignRoute(result, e);
}

void RoutingSession::SetRouter(std::unique_ptr<IRouter> && router, std::unique_ptr<AbsentRegionsFinder> && finder)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  ASSERT(m_router != nullptr, ());
  Reset();
  m_router->SetRouter(std::move(router), std::move(finder));
}

void RoutingSession::MatchLocationToRoadGraph(location::GpsInfo & location)
{
  auto const locationMerc = mercator::FromLatLon(location.m_latitude, location.m_longitude);
  double const radius = m_routingSettings.m_matchingThresholdM;

  m2::PointD const direction = m_positionAccumulator.GetDirection();

  static auto constexpr kEps = 1e-5;
  if (AlmostEqualAbs(direction, m2::PointD::Zero(), kEps))
    return;

  EdgeProj proj;
  if (!m_router->FindClosestProjectionToRoad(locationMerc, direction, radius, proj))
  {
    m_projectedToRoadGraph = false;
    return;
  }

  // First matching to the same road. We pull coordinates and angle on the following matchings.
  if (!m_projectedToRoadGraph)
  {
    m_projectedToRoadGraph = true;
    m_proj = proj;
    return;
  }

  if (m_proj.m_edge.GetFeatureId() == proj.m_edge.GetFeatureId())
  {
    if (m_routingSettings.m_matchRoute)
    {
      if (!AlmostEqualAbs(m_proj.m_point, proj.m_point, kEps))
        location.m_bearing = location::AngleToBearing(math::RadToDeg(ang::AngleTo(m_proj.m_point, proj.m_point)));
    }

    location.m_latitude = mercator::YToLat(proj.m_point.y);
    location.m_longitude = mercator::XToLon(proj.m_point.x);
  }
  else
  {
    m_projectedToRoadGraph = false;
  }

  m_proj = proj;
}

bool RoutingSession::MatchLocationToRoute(location::GpsInfo & location, location::RouteMatchingInfo & routeMatchingInfo)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!IsOnRoute())
    return true;

  ASSERT(m_route, ());
  // VoltNav: drawn where it is, not on the street beside the car park.
  if (m_voltBesideInCarPark)
    return false;

  bool const matchedToRoute = m_route->MatchLocationToRoute(location, routeMatchingInfo);
  if (matchedToRoute)
    m_projectedToRoadGraph = false;

  return matchedToRoute;
}

traffic::SpeedGroup RoutingSession::MatchTraffic(location::RouteMatchingInfo const & routeMatchingInfo) const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!routeMatchingInfo.IsMatched() || !m_route)
    return SpeedGroup::Unknown;

  size_t const index = routeMatchingInfo.GetIndexInRoute();

  return m_route->GetTraffic(index);
}

bool RoutingSession::DisableFollowMode()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  LOG(LINFO, ("Routing disables a following mode. SessionState: ", m_state));
  if (m_state == SessionState::RouteNotStarted || m_state == SessionState::OnRoute)
  {
    SetState(SessionState::RouteNoFollowing);
    m_isFollowing = false;
    ResetTrackGuidance();
    return true;
  }
  return false;
}

bool RoutingSession::EnableFollowMode()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  // VoltNav: no variant arrives during guidance.
  if (m_router)
    m_router->CancelAlternatives();
  LOG(LINFO, ("Routing enables a following mode. SessionState: ", m_state));
  if (m_state == SessionState::RouteNotStarted || m_state == SessionState::OnRoute)
  {
    if (!m_isFollowing && IsTrackRoute() && !m_reachedFollowedTrack)
    {
      // Starting within the entry corridor confirms reach without waiting for another GPS fix.
      double const distanceToTrack =
          *m_route->GetTrackStartDistanceMeters() - m_route->GetCurrentDistanceFromBeginMeters();
      if (distanceToTrack <= m_routingSettings.m_matchingThresholdM)
        m_reachedFollowedTrack = true;
      else if (m_turnNotificationsMgr.IsEnabled())
        m_pendingTrackNotification = TrackNotification::Approach;
    }
    // VoltNav: positions are matched during the preview too, and matching never goes back. One met near the
    // destination would make guidance start there; the next position finds the real progress again.
    if (!m_isFollowing && !IsTrackRoute() && IsRouteValid())
      m_route->ResetIterator();
    SetState(SessionState::OnRoute);
    m_isFollowing = true;
  }
  else if ((m_state == SessionState::RouteNeedRebuild || m_state == SessionState::RouteRebuilding) && IsRouteValid() &&
           !IsTrackRoute() && !m_isFollowing)
  {
    // VoltNav: the car left the previewed route; guidance starts and goes on with the route being rebuilt.
    m_route->ResetIterator();
    m_isFollowing = true;
  }
  return m_isFollowing;
}

void RoutingSession::SetRoutingSettings(RoutingSettings const & routingSettings)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_routingSettings = routingSettings;
}

void RoutingSession::SetRoutingCallbacks(ReadyCallback const & buildReadyCallback,
                                         ReadyCallback const & rebuildReadyCallback,
                                         NeedMoreMapsCallback const & needMoreMapsCallback,
                                         RemoveRouteCallback const & removeRouteCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_buildReadyCallback = buildReadyCallback;
  m_rebuildReadyCallback = rebuildReadyCallback;
  m_needMoreMapsCallback = needMoreMapsCallback;
  m_removeRouteCallback = removeRouteCallback;
}

void RoutingSession::SetSpeedCamShowCallback(SpeedCameraShowCallback && callback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_speedCameraManager.SetSpeedCamShowCallback(std::move(callback));
}

void RoutingSession::SetSpeedCamClearCallback(SpeedCameraClearCallback && callback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_speedCameraManager.SetSpeedCamClearCallback(std::move(callback));
}

void RoutingSession::SetProgressCallback(ProgressCallback const & progressCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_progressCallback = progressCallback;
}

void RoutingSession::SetCheckpointCallback(CheckpointCallback const & checkpointCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_checkpointCallback = checkpointCallback;
}

void RoutingSession::SetChangeSessionStateCallback(ChangeSessionStateCallback const & changeSessionStateCallback)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_changeSessionStateCallback = changeSessionStateCallback;
}

void RoutingSession::SetOnNewTurnCallback(OnNewTurn const & onNewTurn)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_onNewTurn = onNewTurn;
}

void RoutingSession::SetUserCurrentPosition(m2::PointD const & position)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());

  m_userCurrentPosition = position;
  m_userCurrentPositionValid = true;
}

void RoutingSession::PushPositionAccumulator(m2::PointD const & position)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());

  m_positionAccumulator.PushNextPoint(position);
}
void RoutingSession::ClearPositionAccumulator()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());

  m_positionAccumulator.Clear();
}

void RoutingSession::EnableTurnNotifications(bool enable)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_turnNotificationsMgr.Enable(enable);
  if (!enable)
    m_pendingTrackNotification = TrackNotification::None;
}

bool RoutingSession::AreTurnNotificationsEnabled() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_turnNotificationsMgr.IsEnabled();
}

void RoutingSession::SetTurnNotificationsUnits(measurement_utils::Units const units)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_turnNotificationsMgr.SetLengthUnits(units);
}

void RoutingSession::SetTurnNotificationsLocale(std::string const & locale)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  LOG(LINFO, ("The language for turn notifications is", locale));
  m_turnNotificationsMgr.SetLocale(locale);
}

std::string RoutingSession::GetTurnNotificationsLocale() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_turnNotificationsMgr.GetLocale();
}

void RoutingSession::RouteCall(RouteCallback const & callback) const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  // May be nullptr after RoutingManager::SetDrapeEngine (restoring OGL context?).
  if (m_lastResult)
    callback(*m_lastResult);
}

void RoutingSession::EmitCloseRoutingEvent() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  ASSERT(m_route && m_route->IsValid(), ());
}

Route const * RoutingSession::GetRoute() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_route.get();
}

bool RoutingSession::IsRouteId(uint64_t routeId) const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_lastResult && m_lastResult->m_routesId == routeId;
}

bool RoutingSession::IsRouteValid() const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  return m_route && m_route->IsValid();
}

bool RoutingSession::GetRouteJunctionPoints(RouteJunctions & routeJunctionPoints) const
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  if (!IsRouteValid())
    return false;

  routeJunctionPoints.reserve(m_route->GetRouteSegments().size() + 1);
  m_route->ForEachPoint([&](geometry::PointWithAltitude const & point) { routeJunctionPoints.push_back(point); });

  return true;
}

void RoutingSession::OnTrafficInfoClear()
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  Clear();
  RebuildRouteOnTrafficUpdate();
}

void RoutingSession::OnTrafficInfoAdded(TrafficInfo && info)
{
  TrafficInfo::Coloring const & fullColoring = info.GetColoring();
  auto coloring = std::make_shared<TrafficInfo::Coloring>();
  for (auto const & kv : fullColoring)
  {
    ASSERT_NOT_EQUAL(kv.second, SpeedGroup::Unknown, ());
    coloring->insert(kv);
  }

  // Note. |coloring| should not be used after this call on gui thread.
  auto const mwmId = info.GetMwmId();
  GetPlatform().RunTask(Platform::Thread::Gui, [this, mwmId, coloring]()
  {
    Set(mwmId, coloring);
    RebuildRouteOnTrafficUpdate();
  });
}

void RoutingSession::OnTrafficInfoRemoved(MwmSet::MwmId const & mwmId)
{
  GetPlatform().RunTask(Platform::Thread::Gui, [this, mwmId]()
  {
    CHECK_THREAD_CHECKER(m_threadChecker, ());
    Remove(mwmId);
    RebuildRouteOnTrafficUpdate();
  });
}

void RoutingSession::CopyTraffic(traffic::AllMwmTrafficInfo & trafficColoring) const
{
  TrafficCache::CopyTraffic(trafficColoring);
}

void RoutingSession::SetLocaleWithJsonForTesting(std::string const & json, std::string const & locale)
{
  CHECK_THREAD_CHECKER(m_threadChecker, ());
  m_turnNotificationsMgr.SetLocaleWithJsonForTesting(json, locale);
}

std::string DebugPrint(SessionState state)
{
  switch (state)
  {
  case SessionState::NoValidRoute: return "NoValidRoute";
  case SessionState::RouteBuilding: return "RouteBuilding";
  case SessionState::RouteNotStarted: return "RouteNotStarted";
  case SessionState::OnRoute: return "OnRoute";
  case SessionState::RouteNeedRebuild: return "RouteNeedRebuild";
  case SessionState::RouteFinished: return "RouteFinished";
  case SessionState::RouteNoFollowing: return "RouteNoFollowing";
  case SessionState::RouteRebuilding: return "RouteRebuilding";
  }
  UNREACHABLE();
}
}  // namespace routing
