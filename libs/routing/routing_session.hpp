#pragma once

#include "routing/async_router.hpp"
#include "routing/following_info.hpp"
#include "routing/position_accumulator.hpp"
#include "routing/route.hpp"
#include "routing/router.hpp"
#include "routing/routing_callbacks.hpp"
#include "routing/speed_camera_manager.hpp"
#include "routing/turns_notification_manager.hpp"
#include "routing/volt_arrival.hpp"
#include "routing/volt_car_park.hpp"
#include "routing/volt_departure.hpp"

#include "traffic/speed_groups.hpp"
#include "traffic/traffic_cache.hpp"
#include "traffic/traffic_info.hpp"

#include "platform/location.hpp"
#include "platform/measurement_utils.hpp"

#include "geometry/point2d.hpp"
#include "geometry/point_with_altitude.hpp"

#include "base/thread_checker.hpp"

#include <memory>
#include <optional>
#include <string>

namespace location
{
class RouteMatchingInfo;
}

namespace routing
{
/// Owns the active route and its following state.
/// All methods must be called from the GUI thread unless documented otherwise.
class RoutingSession
  : public traffic::TrafficObserver
  , public traffic::TrafficCache
{
  friend struct UnitClass_AsyncGuiThreadTestWithRoutingSession_TestFollowRoutePercentTest;

public:
  RoutingSession();

  void Init(PointCheckCallback const & pointCheckCallback);

  void SetRouter(std::unique_ptr<IRouter> && router, std::unique_ptr<AbsentRegionsFinder> && finder);

  // Capture for the entire preview, including planning attempts that fail before enqueuing.
  void SetRoutePlanningOptions(RoutingOptions options) { m_routePlanningOptions = options; }
  std::optional<RoutingOptions> GetRoutePlanningOptions() const { return m_routePlanningOptions; }

  /// @param[in] checkpoints in mercator
  /// @param[in] timeoutSec timeout in seconds, if zero then there is no timeout
  void BuildRoute(Checkpoints const & checkpoints, uint32_t timeoutSec);
  void RebuildRoute(m2::PointD const & startPoint, ReadyCallback const & readyCallback,
                    NeedMoreMapsCallback const & needMoreMapsCallback, RemoveRouteCallback const & removeRouteCallback,
                    uint32_t timeoutSec, SessionState routeRebuildingState, bool adjustToPrevRoute);
  /// Volt (Alpha 6): replaces the points still to visit while following. Guidance goes on along the present route
  /// until the new one is ready, and simply continues when it cannot be built or a point was passed meanwhile
  /// (|readyCallback| then gets an error code). Not called when a later rebuild supersedes this one.
  void RebuildThrough(Checkpoints const & checkpoints, ReadyCallback const & readyCallback);
  /// VoltNav: the driver takes the |idx|-th variant of the trip while following, from |checkpoints|' start: a
  /// RebuildThrough() that follows this variant's kind of route. The former one is kept, and stays the picked one,
  /// when the new one cannot be built. False when there is nothing to change, |readyCallback| is then not called.
  bool FollowTripVariant(size_t idx, Checkpoints const & checkpoints, ReadyCallback const & readyCallback);

  m2::PointD GetEndPoint() const;

  bool IsActive() const;
  bool IsNavigable() const;
  bool IsBuilt() const;
  /// \returns true if a new route is in process of building rebuilding or
  /// if a route is being rebuilt in case the user left the route, and false otherwise.
  bool IsBuilding() const;
  bool IsBuildingOnly() const;
  bool IsRebuildingOnly() const;
  bool IsFinished() const;
  bool IsNoFollowing() const;
  bool IsOnRoute() const;
  bool IsFollowing() const;
  /// @param keepTrip VoltNav: another build follows, the variants of the trip stay known if it is for the same one.
  void Reset(bool keepTrip = false);
  /// Volt: a map is about to change under a followed route: the router forgets the maps, guidance goes on.
  /// \returns true when that cancelled the calculation of another route.
  bool ReleaseMaps();

  void SetState(SessionState state);

  bool IsRouteId(uint64_t routeId) const;
  bool IsRouteValid() const;

  Route const * GetRoute() const;

  /// \brief returns points of route junctions.
  /// \returns true if there is valid route information. If the route is not valid returns false.
  bool GetRouteJunctionPoints(RouteJunctions & routeJunctionPoints) const;

  SessionState OnLocationPositionChanged(location::GpsInfo const & info);
  /// @pre Function is called exactly while moving the route. Depends on current time, no pre-caching.
  void GetRouteFollowingInfo(FollowingInfo & info) const;

  bool MatchLocationToRoute(location::GpsInfo & location, location::RouteMatchingInfo & routeMatchingInfo);
  void MatchLocationToRoadGraph(location::GpsInfo & location);
  // Get traffic speed for the current route position.
  // Returns SpeedGroup::Unknown if any trouble happens: position doesn't match with route or something else.
  traffic::SpeedGroup MatchTraffic(location::RouteMatchingInfo const & routeMatchingInfo) const;

  void SetUserCurrentPosition(m2::PointD const & position);

  void PushPositionAccumulator(m2::PointD const & position);
  void ClearPositionAccumulator();

  void ActivateAdditionalFeatures() {}

  /// Disable following mode on GPS updates. Following mode is disabled only for the current route.
  /// If a route is rebuilt you must call DisableFollowMode again.
  /// Returns true if following was disabled, false if a route is not ready for the following yet.
  bool DisableFollowMode();

  /// Starts navigation and queues a track approach prompt when needed.
  /// Track previews start matching GPS positions only after the user presses Start.
  /// Returns true when following is active.
  bool EnableFollowMode();
  bool HasReachedFollowedTrack() const { return m_reachedFollowedTrack; }
  /// VoltNav (FB-029): stopped at (or parked near) the destination, but not confirmed: guidance goes on and the
  /// app may offer to end it.
  bool IsVoltArrivalProbable() const;
  /// VoltNav: the car looks for its way in a car park, away from its route, which is kept: no instruction until it is
  /// back on the route or on a street.
  bool IsVoltInCarPark() const;

  /// Volt: the next stop is reached although the car stands short of its point (a charger across a car park).
  /// Without it, the first rebuild after the stop leads back to it. Never the destination.
  /// \returns false when there is no stop ahead on a followed route.
  bool PassVoltStop();

  void SetRoutingSettings(RoutingSettings const & routingSettings);
  void SetRoutingCallbacks(ReadyCallback const & buildReadyCallback, ReadyCallback const & rebuildReadyCallback,
                           NeedMoreMapsCallback const & needMoreMapsCallback,
                           RemoveRouteCallback const & removeRouteCallback);
  void SetProgressCallback(ProgressCallback const & progressCallback);
  void SetCheckpointCallback(CheckpointCallback const & checkpointCallback);
  /// VoltNav: once the variants of the car trip (start, destination) are computed, after the ready callback of its
  /// direct route or of a route through stops the app added: the trip's variants, its direct route first, indices
  /// stable for the trip. |shown|: they were also appended to the direct route on screen (same indices). Never
  /// during guidance.
  using AlternativesReadyCallback = std::function<void(RoutesResult const & tripVariants, bool shown)>;
  void SetAlternativesReadyCallback(AlternativesReadyCallback callback)
  {
    m_alternativesCallback = std::move(callback);
  }
  /// The last trip variants (m_activeIdx = the picked one), null before any.
  std::shared_ptr<RoutesResult const> GetTripVariants() const { return m_tripVariants; }
  /// Picks a trip variant for the next builds (stops added or not), without building. On the direct route drawn
  /// with its variants, the same as SwapActiveAlternative.
  bool SelectTripVariant(size_t idx);
  /// \brief Sets a callback which is called every time when RoutingSession::m_state is changed.
  void SetChangeSessionStateCallback(ChangeSessionStateCallback const & changeSessionStateCallback);
  void SetOnNewTurnCallback(OnNewTurn const & onNewTurn);

  void SetSpeedCamShowCallback(SpeedCameraShowCallback && callback);
  void SetSpeedCamClearCallback(SpeedCameraClearCallback && callback);

  /// Consume only the queued initial approach, without advancing maneuver or departure notifications.
  std::string GenerateTrackApproachNotification();

  // Sound notifications for turn instructions.
  void GenerateNotifications(std::vector<std::string> & notifications, bool announceStreets);
  void EnableTurnNotifications(bool enable);
  void SetTurnNotificationsUnits(measurement_utils::Units const units);
  void SetTurnNotificationsLocale(std::string const & locale);
  bool AreTurnNotificationsEnabled() const;
  std::string GetTurnNotificationsLocale() const;
  void SetLocaleWithJsonForTesting(std::string const & json, std::string const & locale);

  void EmitCloseRoutingEvent() const;

  void RouteCall(RouteCallback const & callback) const;

  // RoutingObserver overrides:
  void OnTrafficInfoClear() override;
  /// \note. This method may be called from any thread because it touches class data on gui thread.
  void OnTrafficInfoAdded(traffic::TrafficInfo && info) override;
  /// \note. This method may be called from any thread because it touches class data on gui thread.
  void OnTrafficInfoRemoved(MwmSet::MwmId const & mwmId) override;

  // TrafficCache overrides:
  /// \note. This method may be called from any thread because it touches only data
  /// protected by mutex in TrafficCache class.
  void CopyTraffic(traffic::AllMwmTrafficInfo & trafficColoring) const override;

  void AssignRouteForTesting(Route && route, RouterResultCode e);

  /// \brief Swap the currently active route to alternative |idx| inside m_lastResult.
  /// Used when the user taps an alternative ETA balloon. Returns false if the index is out of range,
  /// already active, or the router refuses the swap (it is calculating, or the result is stale).
  /// The follow state (m_route) is rebuilt from the newly-promoted RouteBase.
  bool SwapActiveAlternative(size_t idx);

  /// Volt: the latest result with its alternatives (route comparison in the planning panel), null without one.
  std::shared_ptr<RoutesResult const> GetLastResult() const { return m_lastResult; }

  bool IsSpeedCamLimitExceeded() const { return m_speedCameraManager.IsSpeedLimitExceeded(); }
  SpeedCameraManager & GetSpeedCamManager() { return m_speedCameraManager; }
  SpeedCameraManager const & GetSpeedCamManager() const { return m_speedCameraManager; }

  void SetGuidesForTests(GuidesTracks guides) { m_router->SetGuidesTracks(std::move(guides)); }

  double GetCompletionPercent() const;

private:
  void AssignRoute(std::shared_ptr<RoutesResult> const & result, RouterResultCode e);
  void OnAlternatives(std::shared_ptr<RoutesResult> const & alternatives);
  /// Removes route geometry and resets position metrics (m_lastDistance, m_moveAwayCounter).
  /// Retains track reach observations and pending speech across rebuilds.
  void RemoveRoute();
  void RebuildRouteOnTrafficUpdate();
  bool IsTrackRoute() const;
  bool IsOffTrack() const;
  void ResetTrackGuidance();

  void PassCheckpoints();
  void PassCheckpoint();
  bool IsVoltArrival(location::GpsInfo const & info, bool matched);
  void UpdateVoltCarPark(location::GpsInfo const & info, bool matched);
  /// VoltNav: the car follows another road, although close to the route.
  bool HasVoltLeftRoute(location::GpsInfo const & info);
  /// VoltNav: without a position (tunnel, covered car park) the car went by a stop: found further on along the route,
  /// it is guided on instead of back to the stop. |goesOn|: |info| goes on along the present leg. \returns true when
  /// |info| is on a later leg, the stops before it passed.
  bool PassVoltStopsGoneByUnseen(location::GpsInfo const & info, bool goesOn);

private:
  std::unique_ptr<AsyncRouter> m_router;
  std::shared_ptr<Route> m_route;
  // Latest delivered RoutesResult. Kept alongside m_route so callbacks can pass the whole
  // result (including alternative routes) to higher layers.
  std::shared_ptr<RoutesResult> m_lastResult;
  SessionState m_state;
  bool m_isFollowing;
  Checkpoints m_checkpoints;
  std::optional<RoutingOptions> m_routePlanningOptions;

  EdgeProj m_proj;
  bool m_projectedToRoadGraph = false;

  /// Current position metrics to check for RouteNeedRebuild state.
  double m_lastDistance = 0.0;
  int m_moveAwayCounter = 0;
  /// VoltNav (FB-029): arrival near the final destination, kept across rebuilds to the same destination.
  volt::ArrivalDetector m_voltArrival;
  bool m_voltArrivalProbable = false;
  volt::DepartureDetector m_voltDeparture;
  volt::CarParkDetector m_voltCarPark;
  bool m_voltAwayInCarPark = false;    // Too far from the route for its instructions.
  bool m_voltBesideInCarPark = false;  // Too far from the route to be drawn on it.
  // The last precise fix, 0 for none, and what followed a long time without any.
  struct VoltUnseen
  {
    double m_sec = 0.0;
    double m_fromBeginM = 0.0;
    int m_fixesFurtherOn = 0;
  };
  double m_voltLastFixSec = 0.0;
  std::optional<VoltUnseen> m_voltUnseen;
  m2::PointD m_lastGoodPosition;

  m2::PointD m_userCurrentPosition;
  bool m_userCurrentPositionValid = false;

  // Sound turn notification parameters.
  turns::sound::NotificationManager m_turnNotificationsMgr;

  // Confirmed by GPS or Start within the entry corridor; cleared on departure.
  // Rebuilds retain this observation rather than infer a reach from their approach geometry.
  bool m_reachedFollowedTrack = false;
  enum class TrackNotification
  {
    None,
    Approach,
    Departure
  };
  // One-shot track speech; muting and reaching the track discard it.
  TrackNotification m_pendingTrackNotification = TrackNotification::None;

  SpeedCameraManager m_speedCameraManager;
  RoutingSettings m_routingSettings;

  PositionAccumulator m_positionAccumulator;

  ReadyCallback m_buildReadyCallback;
  ReadyCallback m_rebuildReadyCallback;
  AlternativesReadyCallback m_alternativesCallback;
  std::shared_ptr<RoutesResult> m_tripVariants;
  bool m_tripVariantsRedrawn = false;
  NeedMoreMapsCallback m_needMoreMapsCallback;
  RemoveRouteCallback m_removeRouteCallback;
  ProgressCallback m_progressCallback;
  CheckpointCallback m_checkpointCallback;
  ChangeSessionStateCallback m_changeSessionStateCallback;
  OnNewTurn m_onNewTurn;

  // Statistics parameters
  // Passed distance on route including reroutes
  double m_passedDistanceOnRouteMeters = 0.0;
  // Rerouting count
  int m_routingRebuildCount = -1;         // -1 for the first rebuild called in BuildRoute().
  int m_routingRebuildAnnounceCount = 0;  // track TTS announcement state (ignore the first build)
  mutable double m_lastCompletionPercent = 0.0;

  DECLARE_THREAD_CHECKER(m_threadChecker);
};

void FormatDistance(double dist, std::string & value, std::string & suffix);

std::string DebugPrint(SessionState state);
}  // namespace routing
