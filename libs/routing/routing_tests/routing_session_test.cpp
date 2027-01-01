#include "testing/testing.hpp"

#include "routing/routing_tests/tools.hpp"

#include "routing/route.hpp"
#include "routing/router.hpp"
#include "routing/routing_callbacks.hpp"
#include "routing/routing_helpers.hpp"
#include "routing/routing_session.hpp"
#include "routing/ruler_router.hpp"
#include "routing/volt_arrival.hpp"

#include "platform/duration.hpp"

#include "geometry/point2d.hpp"
#include "geometry/point_with_altitude.hpp"

#include "base/logging.hpp"
#include "base/scope_guard.hpp"

#include <chrono>
#include <initializer_list>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace routing_session_test
{
using namespace routing;
using namespace std;

using chrono::seconds;
using chrono::steady_clock;

vector<m2::PointD> kTestRoute = {{0., 1.}, {0., 1.}, {0., 3.}, {0., 4.}};
vector<m2::PointD> const kTestAltRoute = {{0., 1.}, {0., 1.}, {1., 3.}, {0., 4.}};
vector<Segment> const kTestSegments = {{0, 0, 0, true}, {0, 0, 1, true}, {0, 0, 2, true}};
vector<turns::TurnItem> const kTestTurnsReachOnly = {turns::TurnItem(1, turns::CarDirection::None),
                                                     turns::TurnItem(2, turns::CarDirection::None),
                                                     turns::TurnItem(3, turns::CarDirection::ReachedYourDestination)};
vector<turns::TurnItem> const kTestTurns = {turns::TurnItem(1, turns::CarDirection::None),
                                            turns::TurnItem(2, turns::CarDirection::TurnLeft),
                                            turns::TurnItem(3, turns::CarDirection::ReachedYourDestination)};
vector<double> const kTestTimes = {5.0, 10.0, 15.0};
auto const kRouteBuildingMaxDuration = seconds(30);

void FillSubroutesInfo(Route & route, vector<turns::TurnItem> const & turns = kTestTurnsReachOnly,
                       vector<double> const & times = kTestTimes);

// Simple router. It returns route given to him on creation.
class DummyRouter : public IRouter
{
private:
  Route m_route;
  size_t & m_buildCount;

public:
  DummyRouter(size_t & buildCounter, vector<turns::TurnItem> const & turns = kTestTurnsReachOnly)
    : m_buildCount(buildCounter)
  {
    m_route.SetGeometry(kTestRoute.begin(), kTestRoute.end());
    if (!turns.empty())
      FillSubroutesInfo(m_route, turns);
  }

  string GetName() const override { return "dummy"; }
  void ClearState() override {}
  void SetGuides(GuidesTracks && /* guides */) override {}

  RouterResultCode CalculateRoute(Checkpoints const & /* checkpoints */, m2::PointD const & /* startDirection */,
                                  bool /* adjust */, bool /* needAlternatives */, RouterDelegate const & /* delegate */,
                                  RoutesResult & result) override
  {
    ++m_buildCount;
    result.MakeFrom(GetName(), Route(m_route));
    return RouterResultCode::NoError;
  }

  bool FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                   EdgeProj & proj) override
  {
    return false;
  }
};

// Router recording whether the session asked for alternative routes.
class AlternativesFlagRouter : public DummyRouter
{
public:
  AlternativesFlagRouter(size_t & buildCounter, vector<bool> & flags) : DummyRouter(buildCounter), m_flags(flags) {}

  RouterResultCode CalculateRoute(Checkpoints const & checkpoints, m2::PointD const & startDirection, bool adjust,
                                  bool needAlternatives, RouterDelegate const & delegate,
                                  RoutesResult & result) override
  {
    m_flags.push_back(needAlternatives);
    return DummyRouter::CalculateRoute(checkpoints, startDirection, adjust, needAlternatives, delegate, result);
  }

private:
  vector<bool> & m_flags;
};

// Router returning two route variants and counting the "user picked the other one" notifications.
class AltRoutesRouter : public IRouter
{
public:
  explicit AltRoutesRouter(size_t & swapCount, vector<double> const & times = kTestTimes,
                           vector<double> const & altTimes = kTestTimes)
    : m_swapCount(swapCount)
    , m_times(times)
    , m_altTimes(altTimes)
  {}

  string GetName() const override { return "alt routes"; }
  void ClearState() override {}
  void SetGuides(GuidesTracks && /* guides */) override {}
  void SwapAltRouteToActive(size_t) override { ++m_swapCount; }

  RouterResultCode CalculateRoute(Checkpoints const & /* checkpoints */, m2::PointD const & /* startDirection */,
                                  bool /* adjust */, bool /* needAlternatives */, RouterDelegate const & /* delegate */,
                                  RoutesResult & result) override
  {
    Route active;
    active.SetGeometry(kTestRoute.begin(), kTestRoute.end());
    FillSubroutesInfo(active, kTestTurnsReachOnly, m_times);
    result.MakeFrom(GetName(), std::move(active));

    Route alt;
    alt.SetGeometry(kTestAltRoute.begin(), kTestAltRoute.end());
    FillSubroutesInfo(alt, kTestTurnsReachOnly, m_altTimes);
    result.m_routes.emplace_back(std::move(static_cast<RouteBase &>(alt)));
    return RouterResultCode::NoError;
  }

  bool FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                   EdgeProj & proj) override
  {
    return false;
  }

private:
  size_t & m_swapCount;
  vector<double> m_times;
  vector<double> m_altTimes;
};

// VoltNav: router giving the active route first and the alternative from CalculateAlternatives().
class DeferredAltRouter : public IRouter
{
public:
  // |rebuildCode|: what a request without alternatives gives, a rebuild while driving.
  explicit DeferredAltRouter(RouterResultCode rebuildCode = RouterResultCode::NoError) : m_rebuildCode(rebuildCode) {}

  string GetName() const override { return "deferred alt"; }
  void ClearState() override {}
  void SetGuides(GuidesTracks && /* guides */) override {}
  void SetDeferAlternatives(bool defer) override { m_defer = defer; }
  bool HasDeferredAlternatives() const override { return m_pending; }
  bool SelectTripVariant(uint64_t, size_t) override { return true; }

  RouterResultCode CalculateRoute(Checkpoints const & /* checkpoints */, m2::PointD const & /* startDirection */,
                                  bool /* adjust */, bool needAlternatives, RouterDelegate const & /* delegate */,
                                  RoutesResult & result) override
  {
    Route active;
    active.SetGeometry(kTestRoute.begin(), kTestRoute.end());
    FillSubroutesInfo(active);
    if (!needAlternatives && m_rebuildCode != RouterResultCode::NoError)
      return m_rebuildCode;
    result.MakeFrom(GetName(), std::move(active));
    if (needAlternatives)
      m_tripId = result.m_routesId;
    result.m_voltTripId = m_tripId;
    m_pending = needAlternatives && m_defer;
    return RouterResultCode::NoError;
  }

  RouterResultCode CalculateAlternatives(RouterDelegate const & /* delegate */, RoutesResult & result) override
  {
    if (!std::exchange(m_pending, false))
      return RouterResultCode::NoError;
    Route active;
    active.SetGeometry(kTestRoute.begin(), kTestRoute.end());
    FillSubroutesInfo(active);
    result.m_routes.emplace_back(std::move(static_cast<RouteBase &>(active)));
    Route alt;
    alt.SetGeometry(kTestAltRoute.begin(), kTestAltRoute.end());
    FillSubroutesInfo(alt);
    result.m_routes.emplace_back(std::move(static_cast<RouteBase &>(alt)));
    return RouterResultCode::NoError;
  }

  bool FindClosestProjectionToRoad(m2::PointD const &, m2::PointD const &, double, EdgeProj &) override
  {
    return false;
  }

private:
  RouterResultCode const m_rebuildCode;
  uint64_t m_tripId = 0;
  bool m_defer = false;
  bool m_pending = false;
};

// Router which every next call of CalculateRoute() method return different return codes.
class ReturnCodesRouter : public IRouter
{
public:
  ReturnCodesRouter(initializer_list<RouterResultCode> const & returnCodes, vector<m2::PointD> const & route)
    : m_returnCodes(returnCodes)
    , m_route(route)
  {}

  // IRouter overrides:
  string GetName() const override { return "return codes router"; }
  void ClearState() override {}
  void SetGuides(GuidesTracks && /* guides */) override {}

  RouterResultCode CalculateRoute(Checkpoints const & /* checkpoints */, m2::PointD const & /* startDirection */,
                                  bool /* adjust */, bool /* needAlternatives */, RouterDelegate const & /* delegate */,
                                  RoutesResult & result) override
  {
    TEST_LESS(m_returnCodesIdx, m_returnCodes.size(), ());
    Route route;
    route.SetGeometry(m_route.begin(), m_route.end());
    FillSubroutesInfo(route);
    result.MakeFrom(GetName(), std::move(route));
    return m_returnCodes[m_returnCodesIdx++];
  }

  bool FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                   EdgeProj & proj) override
  {
    return false;
  }

private:
  vector<RouterResultCode> m_returnCodes;
  vector<m2::PointD> m_route;
  size_t m_returnCodesIdx = 0;
};

class TimedSignal
{
public:
  TimedSignal() : m_flag(false) {}
  void Signal()
  {
    lock_guard<mutex> guard(m_waitingMutex);
    m_flag = true;
    m_cv.notify_one();
  }

  bool WaitUntil(steady_clock::time_point const & time)
  {
    unique_lock<mutex> lock(m_waitingMutex);
    m_cv.wait_until(lock, time, [this, &time] { return m_flag || steady_clock::now() > time; });
    return m_flag;
  }

private:
  mutex m_waitingMutex;
  condition_variable m_cv;
  bool m_flag;
};

/// \brief This class is developed to test callback on RoutingSession::m_state changing.
/// An new instance of the class should be constructed for every new test.
class SessionStateTest
{
public:
  SessionStateTest(initializer_list<SessionState> expectedStates, RoutingSession & routingSession)
    : m_expectedStates(expectedStates)
    , m_session(routingSession)
  {
    for (size_t i = 1; i < expectedStates.size(); ++i)
    {
      // Note. Change session state callback is called only if the state is change.
      if (m_expectedStates[i - 1] != m_expectedStates[i])
        ++m_expectedNumberOfStateChanging;
    }

    TimedSignal timedSignal;
    GetPlatform().RunTask(Platform::Thread::Gui, [this, &timedSignal]()
    {
      m_session.SetChangeSessionStateCallback([this](SessionState previous, SessionState current)
      { TestChangeSessionStateCallbackCall(previous, current); });
      timedSignal.Signal();
    });
    TEST(timedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Callback is not set."));
  }

  ~SessionStateTest()
  {
    TEST_EQUAL(m_numberOfTestCalls, m_expectedNumberOfStateChanging,
               ("Wrong number of calls of SetState() callback.", m_expectedStates));
    TimedSignal timedSignal;
    GetPlatform().RunTask(Platform::Thread::Gui, [this, &timedSignal]()
    {
      m_session.SetChangeSessionStateCallback(nullptr);
      timedSignal.Signal();
    });
    TEST(timedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Callback is not set."));
  }

private:
  void TestChangeSessionStateCallbackCall(SessionState previous, SessionState current)
  {
    TEST_LESS(m_numberOfTestCalls + 1, m_expectedStates.size(),
              ("Too many calls of the method. previous:", previous, ", current:", current));
    TEST_EQUAL(previous, m_expectedStates[m_numberOfTestCalls], (previous, current));
    TEST_EQUAL(current, m_expectedStates[m_numberOfTestCalls + 1], (previous, current));

    ++m_numberOfTestCalls;
  }

  size_t m_numberOfTestCalls = 0;
  vector<SessionState> const m_expectedStates;
  size_t m_expectedNumberOfStateChanging = 0;
  RoutingSession & m_session;
};

void FillSubroutesInfo(Route & route, vector<turns::TurnItem> const & turns /* = kTestTurnsReachOnly */,
                       vector<double> const & times /* = kTestTimes */)
{
  // Promoting RouteBase to Route reconstructs the followed polyline from the subroute start and
  // segment junctions, so the segments must use this route's geometry.
  auto const & polyPts = route.GetPoly().GetPoints();

  vector<geometry::PointWithAltitude> junctions;
  for (auto const & point : polyPts)
    junctions.emplace_back(point, geometry::kDefaultAltitudeMeters);

  vector<RouteSegment> segmentInfo;
  RouteSegmentsFrom(kTestSegments, polyPts, turns, {}, segmentInfo);
  FillSegmentInfo(times, segmentInfo);
  route.SetRouteSegments(std::move(segmentInfo));
  route.SetSubroutes(vector<Route::SubrouteAttrs>(
      {Route::SubrouteAttrs(junctions.front(), junctions.back(), 0, kTestSegments.size())}));
}

void TestMovingByUpdatingLat(SessionStateTest const & sessionState, vector<double> const & lats,
                             location::GpsInfo const & info, RoutingSession & session)
{
  location::GpsInfo uptInfo(info);
  TimedSignal signal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&session, &signal, &lats, &uptInfo]()
  {
    for (auto const lat : lats)
    {
      uptInfo.m_latitude = lat;
      session.OnLocationPositionChanged(uptInfo);
    }

    signal.Signal();
  });
  TEST(signal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Along route moving timeout."));
}

void TestLeavingRoute(RoutingSession & session, location::GpsInfo const & info)
{
  vector<double> const latitudes = {0.0,    -0.001, -0.002, -0.003, -0.004, -0.005,
                                    -0.006, -0.007, -0.008, -0.009, -0.01,  -0.011};
  SessionStateTest sessionStateTest({SessionState::OnRoute, SessionState::RouteNeedRebuild}, session);
  TestMovingByUpdatingLat(sessionStateTest, latitudes, info, session);
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestRouteBuilding)
{
  // Multithreading synchronization note. |counter| and |session| are constructed on the main thread,
  // then used on gui thread and then if timeout in timedSignal.WaitUntil() is not reached,
  // |counter| is used again.
  TimedSignal timedSignal;
  size_t counter = 0;

  GetPlatform().RunTask(Platform::Thread::Gui, [&timedSignal, &counter, this]()
  {
    InitRoutingSession();

    m_session->SetRouter(unique_ptr<DummyRouter>(new DummyRouter(counter, {})), nullptr);
    m_session->SetRoutingCallbacks([&timedSignal](RoutesResult const &, RouterResultCode)
    {
      LOG(LINFO, ("Ready"));
      timedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });

  // Manual check of the routeBuilding mutex to avoid spurious results.
  TEST(timedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(counter, 1, ());
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestTrafficRebuildRespectsRouter)
{
  class TrafficInsensitiveRouter final : public DummyRouter
  {
  public:
    using DummyRouter::DummyRouter;
    bool IsTrafficSensitive() const override { return false; }
  };
  unique_ptr<IRouter> ruler = make_unique<RulerRouter>();
  TEST(!ruler->IsTrafficSensitive(), ());

  size_t counter = 0;
  TimedSignal built, rebuilt, switched, checked;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&](RoutesResult const &, RouterResultCode) { built.Signal(); },
                                   [&](RoutesResult const &, RouterResultCode) { rebuilt.Signal(); }, nullptr, nullptr);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(built.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(counter, 1, ());

  GetPlatform().RunTask(Platform::Thread::Gui, [this]()
  {
    m_session->OnTrafficInfoClear();
    TEST(m_session->IsRebuildingOnly(), ());
  });
  TEST(rebuilt.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Traffic did not rebuild the route."));
  TEST_EQUAL(counter, 2, ());

  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    m_session->SetRouter(make_unique<TrafficInsensitiveRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&](RoutesResult const &, RouterResultCode) { switched.Signal(); }, nullptr, nullptr,
                                   nullptr);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(switched.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Switched route was not built."));
  TEST_EQUAL(counter, 3, ());

  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    auto const * route = m_session->GetRoute();
    m_session->OnTrafficInfoClear();
    TEST(!m_session->IsBuilding(), ());
    TEST(m_session->GetRoute() == route, ());
    // Join the routing worker before checking the final build count.
    m_session.reset();
    checked.Signal();
  });
  TEST(checked.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Traffic check timed out."));
  TEST_EQUAL(counter, 3, ());
}

// Test on route rebuilding when current position moving from the route. Each next position
// is farther from the route then previous one.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestRouteRebuildingMovingAway)
{
  location::GpsInfo info;
  size_t counter = 0;

  TimedSignal alongTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, this, &counter]()
  {
    InitRoutingSession();

    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);

    // Go along the route.
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()),
                          RouterDelegate::RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(counter, 1, ());

  {
    SessionStateTest sessionStateTest({SessionState::RouteNotStarted, SessionState::OnRoute,
                                       SessionState::RouteBuilding, SessionState::RouteNotStarted},
                                      *m_session);
    TimedSignal oppositeTimedSignal;
    GetPlatform().RunTask(Platform::Thread::Gui, [&oppositeTimedSignal, &info, this]()
    {
      info.m_horizontalAccuracy = 0.01;
      info.m_verticalAccuracy = 0.01;
      info.m_longitude = 0.;
      info.m_latitude = 1.;
      SessionState code = SessionState::NoValidRoute;

      {
        while (info.m_latitude < kTestRoute.back().y)
        {
          code = m_session->OnLocationPositionChanged(info);
          TEST_EQUAL(code, SessionState::OnRoute, ());
          info.m_latitude += 0.01;
        }
      }

      // Rebuild route and go in opposite direction. So initiate a route rebuilding flag.
      m_session->SetRoutingCallbacks([&oppositeTimedSignal](RoutesResult const &, RouterResultCode) {
        oppositeTimedSignal.Signal();
      }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
      {
        m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
      }
    });
    TEST(oppositeTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  }

  // Going away from route to set rebuilding flag.
  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, &info, this]()
  {
    info.m_longitude = 0.;
    info.m_latitude = 1.;
    info.m_speed = measurement_utils::KmphToMps(60);
    SessionState code = SessionState::NoValidRoute;
    for (size_t i = 0; i < 10; ++i)
    {
      code = m_session->OnLocationPositionChanged(info);
      info.m_latitude -= 0.1;
    }
    TEST_EQUAL(code, SessionState::RouteNeedRebuild, ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not rebuilt."));
}

// Test on route rebuilding when current position moving to the route starting far from the route.
// Each next position is closer to the route then previous one but is not covered by route matching passage.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestRouteRebuildingMovingToRoute)
{
  location::GpsInfo info;
  size_t counter = 0;

  TimedSignal alongTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, this, &counter]()
  {
    InitRoutingSession();

    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);

    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(counter, 1, ());

  // Going starting far from the route and moving to the route but rebuild flag still is set.
  {
    SessionStateTest sessionStateTest({SessionState::RouteNotStarted, SessionState::RouteNeedRebuild}, *m_session);
    TimedSignal checkTimedSignalAway;
    GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignalAway, &info, this]()
    {
      info.m_longitude = 0.0;
      info.m_latitude = 0.0;
      info.m_speed = measurement_utils::KmphToMps(60);
      SessionState code = SessionState::NoValidRoute;
      {
        for (size_t i = 0; i < 8; ++i)
        {
          code = m_session->OnLocationPositionChanged(info);
          info.m_latitude += 0.1;
        }
      }
      TEST_EQUAL(code, SessionState::RouteNeedRebuild, ());
      checkTimedSignalAway.Signal();
    });
    TEST(checkTimedSignalAway.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not rebuilt."));
  }
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestFollowRouteFlagPersistence)
{
  location::GpsInfo info;
  size_t counter = 0;

  TimedSignal alongTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, this, &counter]()
  {
    InitRoutingSession();

    m_session->SetRouter(make_unique<DummyRouter>(counter, kTestTurns), nullptr);

    // Go along the route.
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(m_onNewTurnCallbackCounter, 0, ());

  TimedSignal oppositeTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&oppositeTimedSignal, &info, this, &counter]()
  {
    TEST(!m_session->IsFollowing(), ());
    m_session->EnableFollowMode();
    TEST(m_session->IsFollowing(), ());

    info.m_horizontalAccuracy = 0.01;
    info.m_verticalAccuracy = 0.01;
    info.m_longitude = 0.;
    info.m_latitude = 1.;
    while (info.m_latitude < kTestRoute.back().y)
    {
      m_session->OnLocationPositionChanged(info);
      TEST(m_session->IsOnRoute(), ());
      TEST(m_session->IsFollowing(), ());
      info.m_latitude += 0.01;
    }
    TEST_EQUAL(counter, 1, ());

    // Rebuild route and go in opposite direction. So initiate a route rebuilding flag.
    m_session->SetRoutingCallbacks([&oppositeTimedSignal](RoutesResult const &, RouterResultCode) {
      oppositeTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(oppositeTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(m_onNewTurnCallbackCounter, 1, ());

  TimedSignal rebuildTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&rebuildTimedSignal, &info, this]
  {
    // Manual route building resets the following flag.
    TEST(!m_session->IsFollowing(), ());
    m_session->EnableFollowMode();
    TEST(m_session->IsFollowing(), ());
    info.m_longitude = 0.;
    info.m_latitude = 1.;
    info.m_speed = measurement_utils::KmphToMps(60);
    SessionState code = SessionState::NoValidRoute;
    for (size_t i = 0; i < 10; ++i)
    {
      code = m_session->OnLocationPositionChanged(info);
      info.m_latitude -= 0.1;
    }
    TEST_EQUAL(code, SessionState::RouteNeedRebuild, ());
    TEST(m_session->IsFollowing(), ());

    m_session->RebuildRoute(kTestRoute.front(), [&rebuildTimedSignal](RoutesResult const &, RouterResultCode)
    { rebuildTimedSignal.Signal(); }, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */,
                            RouterDelegate::kNoTimeout, SessionState::RouteBuilding, false /* adjust */);
  });
  TEST(rebuildTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(m_onNewTurnCallbackCounter, 1, ());

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    TEST(m_session->IsFollowing(), ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
  TEST_EQUAL(m_onNewTurnCallbackCounter, 1, ());
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestFollowRoutePercentTest)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();

    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);

    // Get completion percent of unexisted route.
    TEST_EQUAL(m_session->GetCompletionPercent(), 0, (m_session->GetCompletionPercent()));
    // Go along the route.
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    // Get completion percent of unstarted route.
    TEST_EQUAL(m_session->GetCompletionPercent(), 0, (m_session->GetCompletionPercent()));

    location::GpsInfo info;
    info.m_horizontalAccuracy = 0.01;
    info.m_verticalAccuracy = 0.01;

    // Go through the route.
    info.m_longitude = 0.;
    info.m_latitude = 1.;
    m_session->OnLocationPositionChanged(info);
    TEST(AlmostEqualAbs(m_session->GetCompletionPercent(), 0., 0.5), (m_session->GetCompletionPercent()));

    info.m_longitude = 0.;
    info.m_latitude = 2.;
    m_session->OnLocationPositionChanged(info);
    TEST(AlmostEqualAbs(m_session->GetCompletionPercent(), 33.3, 0.5), (m_session->GetCompletionPercent()));

    info.m_longitude = 0.;
    info.m_latitude = 3.;
    m_session->OnLocationPositionChanged(info);
    TEST(AlmostEqualAbs(m_session->GetCompletionPercent(), 66.6, 0.5), (m_session->GetCompletionPercent()));

    info.m_longitude = 0.;
    info.m_latitude = 3.99;
    m_session->OnLocationPositionChanged(info);
    TEST(AlmostEqualAbs(m_session->GetCompletionPercent(), 100., 0.5), (m_session->GetCompletionPercent()));
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// VoltNav (FB-029): arrival near the final destination, see volt_arrival_tests.cpp for the detector itself.
namespace
{
location::GpsInfo VoltFix(m2::PointD const & point, double speedMpS, double timeSec)
{
  location::GpsInfo info;
  info.m_horizontalAccuracy = 5.0;
  info.m_verticalAccuracy = 5.0;
  auto const ll = mercator::ToLatLon(point);
  info.m_latitude = ll.m_lat;
  info.m_longitude = ll.m_lon;
  info.m_speed = speedMpS;
  info.m_timestamp = timeSec;
  return info;
}

// The route point `metersBefore` before the end of kTestRoute (its last segment goes north).
m2::PointD BeforeEnd(double metersBefore)
{
  return mercator::GetSmPoint(kTestRoute.back(), 0.0, -metersBefore);
}
}  // namespace

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltArrivalStopNearDestinationKeepsGuidance)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    TEST(m_session->EnableFollowMode(), ());
    double t = 1000.0;
    for (double d = 300.0; d > 51.0; d -= 10.0, t += 1.0)
      TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(d), 10.0, t)), SessionState::OnRoute, (d));
    TEST(!m_session->IsVoltArrivalProbable(), ());

    // A 90 s red light 51 m before the destination: guidance goes on; ending it is only offered.
    for (double const stop = t; t < stop + 90.0; t += 1.0)
      TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(51.0), 0.0, t)), SessionState::OnRoute, (t));
    TEST(m_session->IsVoltArrivalProbable(), ());

    // The light turns green: the offer goes away and the trip goes on.
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(45.0), 6.0, t)), SessionState::OnRoute, ());
    TEST(!m_session->IsVoltArrivalProbable(), ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltParkedBesideTheRoadEndsTheTrip)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    TEST(m_session->EnableFollowMode(), ());
    double t = 1000.0;
    for (double d = 300.0; d > 20.0; d -= 10.0, t += 1.0)
      TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(d), 10.0, t)), SessionState::OnRoute, (d));

    // In a yard 18 m beside the road, 22 m before its end: the router itself only finishes 20 m before.
    auto const yard = mercator::GetSmPoint(kTestRoute.back(), 18.0, -22.0);
    double const parked = t;
    while (m_session->OnLocationPositionChanged(VoltFix(yard, 0.0, t)) != SessionState::RouteFinished &&
           t < parked + 60)
      t += 1.0;
    TEST_EQUAL(t - parked, volt::kArrivalParkedBesideDwellSec, ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// Router knowing one road beside the route, 25 m to its east: a ramp along a motorway.
class RampRouter : public DummyRouter
{
public:
  using DummyRouter::DummyRouter;

  bool FindClosestProjectionToRoad(m2::PointD const & point, m2::PointD const & direction, double radius,
                                   EdgeProj & proj) override
  {
    TEST_GREATER(direction.y, 0.9, ("Direction of travel"));
    proj.m_point = {mercator::GetSmPoint(kTestRoute.front(), 25.0, 0.0).x, point.y};
    return mercator::DistanceOnEarth(proj.m_point, point) <= radius;
  }
};

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltMissedExitInsideTheRouteCorridor)
{
  TimedSignal builtSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<RampRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkSignal, this]
  {
    double t = 1000.0;
    double northM = 0.0;
    // One second at 72 km/h, |eastM| from the route.
    auto const drive = [&](double eastM, bool hasBearing = true)
    {
      auto info = VoltFix(mercator::GetSmPoint(kTestRoute.front(), eastM, northM += 20.0), 20.0, t += 1.0);
      if (hasBearing)
        info.m_bearing = 0.0;
      return m_session->OnLocationPositionChanged(info);
    };
    TEST(m_session->EnableFollowMode(), ());
    for (double const eastM : {0.0, 6.0, 11.0, 14.0})
      TEST_EQUAL(drive(eastM), SessionState::OnRoute, (eastM));
    // Without a direction, no road can be told from its opposite carriageway.
    for (int i = 0; i < 5; ++i)
      TEST_EQUAL(drive(24.0, false /* hasBearing */), SessionState::OnRoute, (i));

    TEST_EQUAL(drive(22.0), SessionState::OnRoute, ());
    TEST_EQUAL(drive(24.0), SessionState::OnRoute, ());
    TEST_EQUAL(drive(25.0), SessionState::RouteNeedRebuild, ("Half the 50 m that still count as on the route"));
    TEST_EQUAL(drive(25.0), SessionState::RouteNeedRebuild, ("Guidance does not come back on the old route"));
    TEST_EQUAL(drive(3.0), SessionState::OnRoute, ("The car does"));
    checkSignal.Signal();
  });
  TEST(checkSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// Router knowing the aisles of a car park, until the car is |m_onStreet|.
class CarParkRouter : public DummyRouter
{
public:
  CarParkRouter(size_t & buildCount, bool const & onStreet) : DummyRouter(buildCount), m_onStreet(onStreet) {}

  bool FindVoltRoadsAround(m2::PointD const &, m2::PointD const &, double, volt::RoadsAround & roads) override
  {
    roads = m_onStreet ? volt::RoadsAround{40.0, 2.0, 2.0} : volt::RoadsAround{2.0, 40.0, 40.0};
    return true;
  }

private:
  bool const & m_onStreet;
};

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltCarParkKeepsTheRoute)
{
  TimedSignal builtSignal;
  size_t counter = 0;
  bool onStreet = false;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<CarParkRouter>(counter, onStreet), nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]
  {
    double t = 1000.0;
    // One second at 15 km/h, |eastM| from the route.
    auto const drive = [&](double eastM, double northM)
    {
      auto info = VoltFix(mercator::GetSmPoint(kTestRoute.front(), eastM, northM), 4.2, t += 1.0);
      info.m_bearing = 0.0;
      return m_session->OnLocationPositionChanged(info);
    };
    auto const hasTurn = [this]
    {
      FollowingInfo info;
      m_session->GetRouteFollowingInfo(info);
      TEST(info.m_distToTarget.IsValid(), ("What is left stays known"));
      return info.m_distToTurn.IsValid();
    };

    TEST(m_session->EnableFollowMode(), ());
    TEST_EQUAL(drive(0.0, 0.0), SessionState::OnRoute, ());
    TEST(hasTurn(), ());
    TEST(!m_session->IsVoltInCarPark(), ());

    // Up and down the aisles, 80 m from the route.
    for (int i = 0; i < 40; ++i)
      TEST_EQUAL(drive(80.0, i % 20 * 4.0), SessionState::OnRoute, (i));
    TEST(m_session->IsVoltInCarPark(), ());
    TEST(!hasTurn(), ());
    location::GpsInfo drawn = VoltFix(mercator::GetSmPoint(kTestRoute.front(), 30.0, 0.0), 4.2, t);
    location::RouteMatchingInfo matching;

    // Within the 50 m that count as on the route, its next turn is told.
    TEST_EQUAL(drive(30.0, 0.0), SessionState::OnRoute, ());
    TEST(hasTurn(), ());
    TEST(!m_session->IsVoltInCarPark(), ());
    TEST(!m_session->MatchLocationToRoute(drawn, matching), ("Not drawn on the street beside"));
    TEST_EQUAL(drive(2.0, 0.0), SessionState::OnRoute, ());
    TEST(hasTurn(), ());
    TEST(m_session->MatchLocationToRoute(drawn, matching), ());

    // Out of the car park by another street: another route as soon as the car is known to be there.
    for (int i = 0; i < 6; ++i)
      TEST_EQUAL(drive(80.0, i % 20 * 4.0), SessionState::OnRoute, (i));
    onStreet = true;
    auto state = SessionState::OnRoute;
    int seconds = 0;
    for (; state == SessionState::OnRoute && seconds < 30; ++seconds)
      state = drive(80.0 + seconds * 4.0, 0.0);
    TEST_EQUAL(state, SessionState::RouteNeedRebuild, ());
    TEST_LESS_OR_EQUAL(seconds, 4, ());
    TEST(!m_session->IsVoltInCarPark(), ());
    checkSignal.Signal();
  });
  TEST(checkSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// A position met during the preview (near the destination, before the car is back at the start) must not make guidance
// start at the end of the route: progress never goes back, so only a rebuild would have ended it.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltPreviewPositionDoesNotStartGuidanceAtTheEnd)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(34.0), 0.0, 1000.0));
    TEST(m_session->EnableFollowMode(), ());

    double const total = m_session->GetRoute()->GetTotalDistanceMeters();
    TEST_ALMOST_EQUAL_ABS(m_session->GetRoute()->GetCurrentDistanceToEndMeters(), total, 1.0, ());
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(kTestRoute.front(), 10.0, 1001.0)), SessionState::OnRoute,
               ());
    TEST_ALMOST_EQUAL_ABS(m_session->GetRoute()->GetCurrentDistanceToEndMeters(), total, 1.0, ());

    // Once followed, enabling the mode again keeps the progress.
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(300.0), 10.0, 1002.0)), SessionState::OnRoute,
               ());
    TEST(m_session->EnableFollowMode(), ());
    TEST_ALMOST_EQUAL_ABS(m_session->GetRoute()->GetCurrentDistanceToEndMeters(), 300.0, 1.0, ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// Passing by the destination while the trip is only previewed must not finish it: "Start" would do nothing.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltPreviewDoesNotFinishTheRoute)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    size_t passed = 0;
    m_session->SetCheckpointCallback([&passed](size_t) { ++passed; });
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(9.0), 10.0, 1000.0)), SessionState::OnRoute, ());
    TEST_EQUAL(passed, 0, ());
    TEST(m_session->EnableFollowMode(), ());
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(kTestRoute.front(), 10.0, 1001.0)), SessionState::OnRoute,
               ());
    TEST_ALMOST_EQUAL_ABS(m_session->GetRoute()->GetCurrentDistanceToEndMeters(),
                          m_session->GetRoute()->GetTotalDistanceMeters(), 1.0, ());

    // Followed, the same position ends the trip.
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(9.0), 10.0, 1002.0)), SessionState::RouteFinished,
               ());
    TEST_EQUAL(passed, 1, ());
    m_session->SetCheckpointCallback(nullptr);
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// The car left the previewed route: "Start" pressed before the new route is ready still starts guidance.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltStartWhileThePreviewIsRebuilt)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    double t = 1000.0;
    m_session->OnLocationPositionChanged(VoltFix(kTestRoute.front(), 10.0, t));
    for (double d = 100.0; d < 400.0; d += 20.0)
      m_session->OnLocationPositionChanged(VoltFix(mercator::GetSmPoint(kTestRoute.front(), d, 0.0), 10.0, ++t));
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(kTestRoute.front() + m2::PointD(0.01, 0.0), 10.0, ++t)),
               SessionState::RouteNeedRebuild, ());
    TEST(m_session->EnableFollowMode(), ());
    TEST(m_session->IsFollowing(), ());

    m_session->RebuildRoute(kTestRoute.front(), [&checkTimedSignal, this](RoutesResult const &, RouterResultCode)
    {
      TEST(m_session->IsFollowing(), ());
      TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(kTestRoute.front(), 10.0, 2000.0)), SessionState::OnRoute,
                 ());
      checkTimedSignal.Signal();
    }, nullptr, nullptr, RouterDelegate::kNoTimeout, SessionState::RouteRebuilding, false /* adjustToPrevRoute */);
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltArrivalNeedsRouteProgress)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    TEST(m_session->EnableFollowMode(), ());
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(kTestRoute.front(), 10.0, 1000.0)), SessionState::OnRoute,
               ());
    // 60 m beside the destination while the matched position is still at the start of the route (a road passing
    // next to the destination): no arrival, however long the car stays there.
    auto const beside = mercator::GetSmPoint(kTestRoute.back(), 60.0, 0.0);
    for (double t = 1001.0; t < 1300.0; t += 1.0)
      TEST_NOT_EQUAL(m_session->OnLocationPositionChanged(VoltFix(beside, 0.0, t)), SessionState::RouteFinished, (t));
    TEST(!m_session->IsVoltArrivalProbable(), ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltArrivalIgnoresIntermediateStops)
{
  TimedSignal alongTimedSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&alongTimedSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&alongTimedSignal](RoutesResult const &, RouterResultCode) {
      alongTimedSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    // A charging stop (intermediate point) before the destination: the final leg is not reached yet.
    m_session->BuildRoute(Checkpoints({kTestRoute.front(), BeforeEnd(5000.0), kTestRoute.back()}),
                          RouterDelegate::kNoTimeout);
  });
  TEST(alongTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkTimedSignal, this]
  {
    TEST(m_session->EnableFollowMode(), ());
    double t = 1000.0;
    for (double d = 300.0; d > 51.0; d -= 10.0, t += 1.0)
      m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(d), 10.0, t));
    for (double const stop = t; t < stop + 300.0; t += 1.0)
      TEST_NOT_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(51.0), 0.0, t)),
                     SessionState::RouteFinished, (t));
    TEST(!m_session->IsVoltArrivalProbable(), ());
    checkTimedSignal.Signal();
  });
  TEST(checkTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// A route in two legs, or the last one only once the stop is passed.
class StopRouter final : public DummyRouter
{
public:
  StopRouter(size_t & count, size_t & passedIdx) : DummyRouter(count), m_passedIdx(passedIdx) {}

  RouterResultCode CalculateRoute(Checkpoints const & checkpoints, m2::PointD const & direction, bool adjust,
                                  bool needAlternatives, RouterDelegate const & delegate,
                                  RoutesResult & result) override
  {
    m_passedIdx = checkpoints.GetPassedIdx();
    Route route;
    route.SetGeometry(kTestRoute.begin(), kTestRoute.end());
    FillSubroutesInfo(route);
    auto const at = [](size_t i)
    { return geometry::PointWithAltitude(kTestRoute[i], geometry::kDefaultAltitudeMeters); };
    route.SetSubroutes(vector<Route::SubrouteAttrs>{Route::SubrouteAttrs(at(0), at(2), 0, 2),
                                                    Route::SubrouteAttrs(at(2), at(3), 2, 3)});
    route.SetCurrentSubrouteIdx(m_passedIdx);
    result.MakeFrom(GetName(), std::move(route));
    return RouterResultCode::NoError;
  }

private:
  size_t & m_passedIdx;
};

// A charger across a car park: the car never reaches the very point of the stop, which must not stay ahead.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltPassStopReachedFromACarPark)
{
  TimedSignal built;
  size_t counter = 0;
  size_t askedFromIdx = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<StopRouter>(counter, askedFromIdx), nullptr);
    m_session->SetRoutingCallbacks([&built](RoutesResult const &, RouterResultCode) {
      built.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints({kTestRoute[0], kTestRoute[2], kTestRoute[3]}), RouterDelegate::kNoTimeout);
  });
  TEST(built.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal rebuilt;
  size_t passed = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]
  {
    m_session->SetCheckpointCallback([&passed](size_t idx) { passed = idx; });
    TEST(!m_session->PassVoltStop(), ("Only previewed"));
    TEST(m_session->EnableFollowMode(), ());

    auto const parked = mercator::GetSmPoint(kTestRoute[2], 0.0, -40.0);
    double t = 1000.0;
    m_session->OnLocationPositionChanged(VoltFix(mercator::GetSmPoint(kTestRoute[2], 0.0, -300.0), 10.0, t));
    while (t < 1300.0)
      TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(parked, 0.0, ++t)), SessionState::OnRoute, ());
    TEST_EQUAL(passed, 0, ("The router alone still leads to the stop"));

    TEST(m_session->PassVoltStop(), ());
    TEST_EQUAL(passed, 1, ());
    TEST(!m_session->PassVoltStop(), ("Never the destination"));
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(parked, 0.0, ++t)), SessionState::OnRoute, ());

    m_session->RebuildRoute(parked, [&rebuilt](RoutesResult const &, RouterResultCode) {
      rebuilt.Signal();
    }, nullptr, nullptr, RouterDelegate::kNoTimeout, SessionState::RouteRebuilding, true /* adjustToPrevRoute */);
  });
  TEST(rebuilt.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not rebuilt."));
  TEST_EQUAL(askedFromIdx, 1, ("The new route starts at the car and leaves the stop out"));

  TimedSignal arrived;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]
  {
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(5.0), 10.0, 2000.0)), SessionState::RouteFinished,
               ());
    TEST_EQUAL(passed, 2, ());
    m_session->SetCheckpointCallback(nullptr);
    arrived.Signal();
  });
  TEST(arrived.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// A stop gone by in a tunnel: the car is found again on the next leg, and is not led back.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltStopGoneByWithoutAPosition)
{
  TimedSignal built;
  size_t counter = 0;
  size_t askedFromIdx = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<StopRouter>(counter, askedFromIdx), nullptr);
    m_session->SetRoutingCallbacks([&built](RoutesResult const &, RouterResultCode) {
      built.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints({kTestRoute[0], kTestRoute[2], kTestRoute[3]}), RouterDelegate::kNoTimeout);
  });
  TEST(built.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checked;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]
  {
    size_t passed = 0;
    m_session->SetCheckpointCallback([&passed](size_t idx) { passed = idx; });
    TEST(m_session->EnableFollowMode(), ());
    // |northM| from the stop, on the road or beside it.
    auto const fix = [this](double northM, double timeSec, double bearing = 0.0, double eastM = 0.0)
    {
      auto info = VoltFix(mercator::GetSmPoint(kTestRoute[2], eastM, northM), 25.0, timeSec);
      info.m_bearing = bearing;
      return m_session->OnLocationPositionChanged(info);
    };
    TEST_EQUAL(fix(-1000.0, 1000.0), SessionState::OnRoute, ());
    TEST_EQUAL(fix(-975.0, 1001.0), SessionState::OnRoute, ());
    // A position that only jumps tells nothing.
    fix(700.0, 1005.0);
    fix(725.0, 1006.0);
    TEST_EQUAL(passed, 0, ());
    fix(-950.0, 1012.0);

    // Out of the tunnel: too far for the time that went by, the other way, on another road.
    fix(9000.0, 1062.0);
    fix(9025.0, 1063.0);
    fix(700.0, 1064.0, 180.0);
    fix(675.0, 1065.0, 180.0);
    fix(700.0, 1066.0, 0.0, 300.0);
    fix(725.0, 1067.0, 0.0, 300.0);
    TEST_EQUAL(passed, 0, ());
    fix(750.0, 1068.0);
    TEST_EQUAL(passed, 0, ("One position is not enough"));
    TEST_EQUAL(fix(775.0, 1069.0), SessionState::OnRoute, ());
    TEST_EQUAL(passed, 1, ());
    TEST_EQUAL(fix(800.0, 1070.0), SessionState::OnRoute, ());
    m_session->SetCheckpointCallback(nullptr);
    checked.Signal();
  });
  TEST(checked.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

// The same where the next leg goes south-west: found with the heading of the car, not with that of a receiver that
// always says north.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltStopGoneByHeadingSouthWest)
{
  double constexpr kBearing = 211.0;
  m2::PointD const way(sin(math::DegToRad(kBearing)), cos(math::DegToRad(kBearing)));
  auto const route = kTestRoute;
  SCOPE_GUARD(restore, [&route] { kTestRoute = route; });
  kTestRoute[3] = kTestRoute[2] + way;

  TimedSignal built;
  size_t counter = 0;
  size_t askedFromIdx = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<StopRouter>(counter, askedFromIdx), nullptr);
    m_session->SetRoutingCallbacks([&built](RoutesResult const &, RouterResultCode) {
      built.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints({kTestRoute[0], kTestRoute[2], kTestRoute[3]}), RouterDelegate::kNoTimeout);
  });
  TEST(built.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checked;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]
  {
    size_t passed = 0;
    m_session->SetCheckpointCallback([&passed](size_t idx) { passed = idx; });
    TEST(m_session->EnableFollowMode(), ());
    // |alongM| from the stop on the next leg, before it on the present one when negative.
    auto const fix = [&, this](double alongM, double timeSec, double bearing)
    {
      auto const at = alongM < 0.0 ? mercator::GetSmPoint(kTestRoute[2], 0.0, alongM)
                                   : mercator::GetSmPoint(kTestRoute[2], way.x * alongM, way.y * alongM);
      auto info = VoltFix(at, 28.0, timeSec);
      info.m_bearing = bearing;
      return m_session->OnLocationPositionChanged(info);
    };
    TEST_EQUAL(fix(-1000.0, 1000.0, 0.0), SessionState::OnRoute, ());
    fix(1000.0, 1060.0, 0.0);
    fix(1028.0, 1061.0, 0.0);
    TEST_EQUAL(passed, 0, ("North is not the way of the route"));
    fix(1056.0, 1062.0, kBearing);
    TEST_EQUAL(passed, 0, ("One position is not enough"));
    TEST_EQUAL(fix(1084.0, 1063.0, kBearing), SessionState::OnRoute, ());
    TEST_EQUAL(passed, 1, ());
    m_session->SetCheckpointCallback(nullptr);
    checked.Signal();
  });
  TEST(checked.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestRouteRebuildingError)
{
  vector<m2::PointD> const kRoute = {{0.0, 0.001}, {0.0, 0.002}, {0.0, 0.003}, {0.0, 0.004}};
  // Creation RoutingSession.
  TimedSignal createTimedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [this, &kRoute, &createTimedSignal]()
  {
    InitRoutingSession();
    unique_ptr<ReturnCodesRouter> router = make_unique<ReturnCodesRouter>(
        initializer_list<RouterResultCode>{RouterResultCode::NoError, RouterResultCode::InternalError}, kRoute);
    m_session->SetRouter(std::move(router), nullptr);
    createTimedSignal.Signal();
  });
  TEST(createTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("RouteSession was not created."));

  // Building a route.
  {
    SessionStateTest sessionStateTest(
        {SessionState::NoValidRoute, SessionState::RouteBuilding, SessionState::RouteNotStarted}, *m_session);
    TimedSignal buildTimedSignal;
    GetPlatform().RunTask(Platform::Thread::Gui, [this, &kRoute, &buildTimedSignal]()
    {
      m_session->SetRoutingCallbacks([&buildTimedSignal](RoutesResult const &, RouterResultCode) {
        buildTimedSignal.Signal();
      }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);

      m_session->BuildRoute(Checkpoints(kRoute.front(), kRoute.back()), RouterDelegate::kNoTimeout);
    });
    TEST(buildTimedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  }

  location::GpsInfo info;
  info.m_horizontalAccuracy = 5.0;  // meters
  info.m_verticalAccuracy = 5.0;    // meters
  info.m_longitude = 0.0;

  // Moving along route.
  {
    SessionStateTest sessionStateTest({SessionState::RouteNotStarted, SessionState::OnRoute}, *m_session);
    // VoltNav: only a followed route can finish.
    GetPlatform().RunTask(Platform::Thread::Gui, [this]() { TEST(m_session->EnableFollowMode(), ()); });
    vector<double> const latitudes = {0.001, 0.0015, 0.002};
    TestMovingByUpdatingLat(sessionStateTest, latitudes, info, *m_session);
  }

  // Test 1. Leaving the route and returning to the route when state is |SessionState::RouteNeedRebuil|.
  TestLeavingRoute(*m_session, info);

  // Continue moving along the route. Stay short of lat=0.003 so the session stays in OnRoute —
  // reaching that point would trigger RouteFinished (segments[2] ends there for the 4-point kRoute)
  // and the subsequent TestLeavingRoute call would not transition out of RouteFinished.
  {
    SessionStateTest sessionStateTest({SessionState::RouteNeedRebuild, SessionState::OnRoute}, *m_session);
    vector<double> const latitudes = {0.002, 0.0025, 0.0028};
    TestMovingByUpdatingLat(sessionStateTest, latitudes, info, *m_session);
  }

  // Test 2. Leaving the route until, can not rebuilding it, and going along an old route.
  // It happens we the route is left and it's impossible to build a new route.
  // In this case the navigation is continued based on the former route.
  TestLeavingRoute(*m_session, info);
  {
    SessionStateTest sessionStateTest({SessionState::RouteNeedRebuild, SessionState::RouteRebuilding}, *m_session);
    TimedSignal signal;
    GetPlatform().RunTask(Platform::Thread::Gui, [this, &signal]()
    {
      m_session->SetState(SessionState::RouteRebuilding);
      signal.Signal();
    });
    TEST(signal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("State was not set."));
  }

  // Continue moving along the route until the destination is reached. The first GPS at lat=0.003
  // already triggers the route-finished check (segments[2] ends there for the 4-point kRoute), so
  // the state jumps directly RouteRebuilding -> RouteFinished without an intermediate OnRoute.
  {
    SessionStateTest sessionStateTest({SessionState::RouteRebuilding, SessionState::RouteFinished}, *m_session);
    vector<double> const latitudes = {0.003, 0.0035, 0.004};
    TestMovingByUpdatingLat(sessionStateTest, latitudes, info, *m_session);
  }
}

// Alternatives are drawn only outside navigation (RoutingManager::InsertRoute), so a rebuild in
// follow mode must not pay for computing them.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestAlternativesSkippedWhileFollowing)
{
  size_t counter = 0;
  vector<bool> flags;

  TimedSignal builtSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &counter, &flags, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<AlternativesFlagRouter>(counter, flags), nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
  TEST_EQUAL(flags, vector<bool>({true}), ("The initial build computes alternatives."));

  TimedSignal rebuiltSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&rebuiltSignal, this]()
  {
    TEST(m_session->EnableFollowMode(), ());
    m_session->RebuildRoute(kTestRoute.front(), [&rebuiltSignal](RoutesResult const &, RouterResultCode)
    { rebuiltSignal.Signal(); }, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */,
                            RouterDelegate::kNoTimeout, SessionState::RouteRebuilding, true /* adjustToPrevRoute */);
  });
  TEST(rebuiltSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not rebuilt."));
  TEST_EQUAL(flags, vector<bool>({true, false}), ("A rebuild while navigating skips alternatives."));
}

// Volt (Alpha 6): a stop added while driving.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltRebuildThroughKeepsGuidance)
{
  size_t counter = 0;
  TimedSignal builtSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal rebuiltSignal;
  RouterResultCode code = RouterResultCode::InternalError;
  GetPlatform().RunTask(Platform::Thread::Gui, [&rebuiltSignal, &code, this]()
  {
    TEST(m_session->EnableFollowMode(), ());
    m_session->RebuildThrough(Checkpoints({kTestRoute.front(), BeforeEnd(5000.0), kTestRoute.back()}),
                              [&rebuiltSignal, &code](RoutesResult const &, RouterResultCode c)
    {
      code = c;
      rebuiltSignal.Signal();
    });
    // The present route still guides while the new one is calculated.
    TEST(m_session->IsRouteValid(), ());
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(300.0), 10.0, 1000.0)), SessionState::OnRoute,
               ());
    TEST(m_session->IsNavigable(), ());
  });
  TEST(rebuiltSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not rebuilt."));

  TimedSignal checkSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkSignal, &code, this]()
  {
    TEST_EQUAL(code, RouterResultCode::NoError, ());
    TEST(m_session->IsFollowing(), ());
    // The new points are in force: near the destination, the added stop is still to be visited.
    for (double t = 1001.0; t < 1300.0; t += 1.0)
      TEST_NOT_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(51.0), 0.0, t)),
                     SessionState::RouteFinished, (t));
    checkSignal.Signal();
  });
  TEST(checkSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route checking timeout."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltRebuildThroughFailureKeepsRoute)
{
  vector<m2::PointD> const kRoute = {{0.0, 0.001}, {0.0, 0.002}, {0.0, 0.003}, {0.0, 0.004}};
  TimedSignal builtSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &kRoute, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(
        make_unique<ReturnCodesRouter>(
            initializer_list<RouterResultCode>{RouterResultCode::NoError, RouterResultCode::RouteNotFound}, kRoute),
        nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kRoute.front(), kRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal failedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&failedSignal, &kRoute, this]()
  {
    TEST(m_session->EnableFollowMode(), ());
    m_session->RebuildThrough(Checkpoints({kRoute.front(), {0.001, 0.002}, kRoute.back()}),
                              [&failedSignal, this](RoutesResult const &, RouterResultCode c)
    {
      TEST_EQUAL(c, RouterResultCode::RouteNotFound, ());
      TEST(m_session->IsOnRoute(), ());
      TEST(m_session->IsFollowing(), ());
      TEST(m_session->IsRouteValid(), ());
      failedSignal.Signal();
    });
  });
  TEST(failedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("No failure reported."));
}

// Far from the route, a rebuild may find no road (or need a missing map): guidance must ask again further on.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltFailedRebuildIsAskedAgain)
{
  vector<m2::PointD> const kRoute = {{0.0, 0.001}, {0.0, 0.002}, {0.0, 0.003}, {0.0, 0.004}};
  TimedSignal builtSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &kRoute, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(
        make_unique<ReturnCodesRouter>(
            initializer_list<RouterResultCode>{RouterResultCode::NoError, RouterResultCode::RouteNotFound}, kRoute),
        nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kRoute.front(), kRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  location::GpsInfo info;
  info.m_horizontalAccuracy = 5.0;
  info.m_verticalAccuracy = 5.0;
  info.m_longitude = 0.0;

  TimedSignal followSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&followSignal, this]()
  {
    TEST(m_session->EnableFollowMode(), ());
    followSignal.Signal();
  });
  TEST(followSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Not followed."));
  TestLeavingRoute(*m_session, info);

  TimedSignal rebuildSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&rebuildSignal, this]()
  {
    m_session->SetChangeSessionStateCallback([&rebuildSignal](SessionState, SessionState to)
    {
      if (to == SessionState::OnRoute)
        rebuildSignal.Signal();
    });
    // As RoutingManager::CheckLocationForRouting does.
    m_session->RebuildRoute({0.0, -0.011}, nullptr /* readyCallback */, nullptr /* needMoreMapsCallback */,
                            nullptr /* removeRouteCallback */, RouterDelegate::kNoTimeout,
                            SessionState::RouteRebuilding, true /* adjustToPrevRoute */);
  });
  TEST(rebuildSignal.WaitUntil(steady_clock::now() + seconds(5)), ("Stuck in the rebuild."));

  // Still away from the route: another rebuild is asked for.
  TestLeavingRoute(*m_session, info);
}

// Off the route, the distance shown is what is left, not the length of the whole trip.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltDistanceLeftOffRoute)
{
  TimedSignal builtSignal;
  size_t counter = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &counter, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DummyRouter>(counter), nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) { builtSignal.Signal(); },
                                   nullptr, nullptr, nullptr);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal checkedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&checkedSignal, this]()
  {
    TEST(m_session->EnableFollowMode(), ());
    TEST_EQUAL(m_session->OnLocationPositionChanged(VoltFix(BeforeEnd(300.0), 10.0, 1000.0)), SessionState::OnRoute,
               ());
    FollowingInfo onRoute;
    m_session->GetRouteFollowingInfo(onRoute);

    auto state = SessionState::OnRoute;
    for (int i = 1; i <= 20 && state != SessionState::RouteNeedRebuild; ++i)
    {
      auto const away = BeforeEnd(300.0) + m2::PointD(0.01 * i, 0.01 * i);
      state = m_session->OnLocationPositionChanged(VoltFix(away, 10.0, 1000.0 + i));
    }
    TEST_EQUAL(state, SessionState::RouteNeedRebuild, ());

    FollowingInfo offRoute;
    m_session->GetRouteFollowingInfo(offRoute);
    TEST_EQUAL(offRoute.m_distToTarget.ToString(), onRoute.m_distToTarget.ToString(), ());
    TEST_ALMOST_EQUAL_ABS(offRoute.m_completionPercent, onRoute.m_completionPercent, 0.01, ());
    TEST_GREATER(offRoute.m_completionPercent, 0.0, ());
    checkedSignal.Signal();
  });
  TEST(checkedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Off route timeout."));
}

// A first route that cannot be built leaves the session ready for another try, not « building » for ever.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltFailedBuildIsOver)
{
  vector<m2::PointD> const kRoute = {{0.0, 0.001}, {0.0, 0.002}, {0.0, 0.003}, {0.0, 0.004}};
  TimedSignal failedSignal;
  TimedSignal builtSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(
        make_unique<ReturnCodesRouter>(
            initializer_list<RouterResultCode>{RouterResultCode::InternalError, RouterResultCode::NoError}, kRoute),
        nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) { builtSignal.Signal(); },
                                   nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */,
                                   [&failedSignal, this](RouterResultCode c)
    {
      TEST_EQUAL(c, RouterResultCode::InternalError, ());
      TEST(!m_session->IsBuilding(), ());
      TEST(!m_session->IsRouteValid(), ());
      failedSignal.Signal();
    });
    m_session->BuildRoute(Checkpoints(kRoute.front(), kRoute.back()), RouterDelegate::kNoTimeout);
    TEST(m_session->IsBuilding(), ());
  });
  TEST(failedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("No failure reported."));

  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  { m_session->BuildRoute(Checkpoints(kRoute.front(), kRoute.back()), RouterDelegate::kNoTimeout); });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));
}

// The distance driven is counted once, however many rebuilds fail before one succeeds.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestVoltFailedRebuildsKeepTheProgress)
{
  vector<m2::PointD> const kRoute = {{0.0, 0.001}, {0.0, 0.002}, {0.0, 0.003}, {0.0, 0.004}};
  TimedSignal builtSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &kRoute, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(
        make_unique<ReturnCodesRouter>(
            initializer_list<RouterResultCode>{RouterResultCode::NoError, RouterResultCode::RouteNotFound,
                                               RouterResultCode::RouteNotFound, RouterResultCode::NoError},
            kRoute),
        nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kRoute.front(), kRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  location::GpsInfo info;
  info.m_horizontalAccuracy = 5.0;
  info.m_verticalAccuracy = 5.0;
  info.m_longitude = 0.0;

  double progress = 0.0;
  TimedSignal followSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    TEST(m_session->EnableFollowMode(), ());
    info.m_latitude = mercator::YToLat(0.002);
    m_session->OnLocationPositionChanged(info);
    progress = m_session->GetCompletionPercent();
    TEST_ALMOST_EQUAL_ABS(progress, 33.3, 0.5, ());
    followSignal.Signal();
  });
  TEST(followSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Not followed."));

  auto const rebuild = [&, this](SessionState expected)
  {
    TestLeavingRoute(*m_session, info);
    TimedSignal signal;
    GetPlatform().RunTask(Platform::Thread::Gui, [&signal, expected, this]()
    {
      m_session->SetChangeSessionStateCallback([&signal, expected](SessionState, SessionState to)
      {
        if (to == expected)
          signal.Signal();
      });
      m_session->RebuildRoute({0.0, 0.002}, [](RoutesResult const &, RouterResultCode) {},
                              nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */,
                              RouterDelegate::kNoTimeout, SessionState::RouteRebuilding, true /* adjustToPrevRoute */);
    });
    TEST(signal.WaitUntil(steady_clock::now() + seconds(5)), ("The rebuild did not end."));
  };
  auto const check = [&, this](double percent)
  {
    TimedSignal signal;
    GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
    {
      TEST_ALMOST_EQUAL_ABS(m_session->GetCompletionPercent(), percent, 0.5, ());
      signal.Signal();
    });
    TEST(signal.WaitUntil(steady_clock::now() + seconds(5)), ("Not checked."));
  };

  rebuild(SessionState::OnRoute);
  check(progress);
  rebuild(SessionState::OnRoute);
  check(progress);
  // A new route of the same length: a third of a route is behind, a whole one ahead.
  rebuild(SessionState::RouteNotStarted);
  check(25.0);
}

// Picking an alternative route must reach the router: IndexRouter remembers the chosen variant
// there and keeps its weights on the next rebuild.
// https://github.com/organicmaps/organicmaps/issues/13205
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestSwapActiveAlternative)
{
  TimedSignal builtSignal;
  size_t swapCount = 0;

  GetPlatform().RunTask(Platform::Thread::Gui, [&builtSignal, &swapCount, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<AltRoutesRouter>(swapCount), nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) {
      builtSignal.Signal();
    }, nullptr /* rebuildReadyCallback */, nullptr /* needMoreMapsCallback */, nullptr /* removeRouteCallback */);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route was not built."));

  TimedSignal swappedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&swappedSignal, &swapCount, this]()
  {
    TEST(m_session->SwapActiveAlternative(1), ());
    TEST_EQUAL(swapCount, 1, ());

    // Picking the route which is already active changes nothing.
    TEST(!m_session->SwapActiveAlternative(1), ());
    TEST_EQUAL(swapCount, 1, ());

    // Switching back is forwarded just the same.
    TEST(m_session->SwapActiveAlternative(0), ());
    TEST_EQUAL(swapCount, 2, ());

    swappedSignal.Signal();
  });
  TEST(swappedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Alternative was not swapped."));
}

// VoltNav: the trip variants come after the ready callback, and are drawn with the direct route, same indices.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestDeferredAlternativesAppended)
{
  TimedSignal altSignal;
  uint64_t readyId = 0;
  size_t readyRoutes = 0;
  bool shown = false;
  size_t tripRoutes = 0;
  size_t routesAfter = 0;
  size_t activeAfter = 1;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DeferredAltRouter>(), nullptr);
    m_session->SetRoutingCallbacks([&](RoutesResult const & r, RouterResultCode)
    {
      readyId = r.m_routesId;
      readyRoutes = r.m_routes.size();
    }, nullptr, nullptr, nullptr);
    m_session->SetAlternativesReadyCallback([&](RoutesResult const & trip, bool s)
    {
      TEST_EQUAL(trip.m_routesId, readyId, ());
      shown = s;
      tripRoutes = trip.m_routes.size();
      m_session->RouteCall([&](RoutesResult const & r)
      {
        routesAfter = r.m_routes.size();
        activeAfter = r.m_activeIdx;
      });
      altSignal.Signal();
    });
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(altSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("No alternatives event."));
  TEST_EQUAL(readyRoutes, 1, ());
  TEST(shown, ());
  TEST_EQUAL(tripRoutes, 2, ());
  TEST_EQUAL(routesAfter, 2, ());
  TEST_EQUAL(activeAfter, 0, ());

  TimedSignal selected;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    TEST(m_session->SelectTripVariant(1), ());
    TEST_EQUAL(m_session->GetTripVariants()->m_activeIdx, 1, ());
    TEST(!m_session->SelectTripVariant(2), ());
    selected.Signal();
  });
  TEST(selected.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ());

  // A route of another trip: the old variants are gone as soon as it is ready.
  TimedSignal otherTrip;
  bool variantsAtReady = true;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    m_session->SetRoutingCallbacks([&](RoutesResult const &, RouterResultCode)
    {
      variantsAtReady = m_session->GetTripVariants() != nullptr;
      otherTrip.Signal();
    }, nullptr, nullptr, nullptr);
    m_session->SetAlternativesReadyCallback(nullptr);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(otherTrip.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ());
  TEST(!variantsAtReady, ());
}

// VoltNav: another route of the trip taken while driving, or kept as it was when it cannot be built.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestFollowTripVariant)
{
  for (auto const rebuild : {RouterResultCode::NoError, RouterResultCode::RouteNotFound})
  {
    TimedSignal altSignal;
    GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
    {
      m_session = make_unique<RoutingSession>();
      InitRoutingSession();
      m_session->SetRouter(make_unique<DeferredAltRouter>(rebuild), nullptr);
      m_session->SetRoutingCallbacks([](RoutesResult const &, RouterResultCode) {}, nullptr, nullptr, nullptr);
      m_session->SetAlternativesReadyCallback([&](RoutesResult const &, bool) { altSignal.Signal(); });
      m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
    });
    TEST(altSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("No alternatives event."));

    TimedSignal answered;
    GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
    {
      Checkpoints const ahead(kTestRoute.front(), kTestRoute.back());
      TEST(!m_session->FollowTripVariant(1, ahead, {}), ("Only while driving."));
      TEST(m_session->EnableFollowMode(), ());
      TEST(!m_session->FollowTripVariant(0, ahead, {}), ("Already the one followed."));
      TEST(!m_session->FollowTripVariant(2, ahead, {}), ());
      TEST(m_session->FollowTripVariant(1, ahead,
                                        [&, this](RoutesResult const &, RouterResultCode code)
      {
        TEST_EQUAL(code, rebuild, ());
        TEST(m_session->IsFollowing(), ());
        TEST(m_session->IsRouteValid(), ());
        TEST(m_session->GetTripVariants(), ());
        TEST_EQUAL(m_session->GetTripVariants()->m_activeIdx, code == RouterResultCode::NoError ? 1 : 0, ());
        answered.Signal();
      }),
           ());
    });
    TEST(answered.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("No answer."));
  }
}

// VoltNav: a position on the route during the preview, before the variants are found. The picked one must still be the
// route that guidance follows.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestDeferredAlternativesAfterPosition)
{
  TimedSignal altSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DeferredAltRouter>(), nullptr);
    m_session->SetRoutingCallbacks([this](RoutesResult const &, RouterResultCode)
    {
      auto const start = mercator::ToLatLon(kTestRoute.front());
      location::GpsInfo info;
      info.m_latitude = start.m_lat;
      info.m_longitude = start.m_lon;
      info.m_horizontalAccuracy = 5.0;
      TEST_EQUAL(m_session->OnLocationPositionChanged(info), SessionState::OnRoute, ());
    }, nullptr, nullptr, nullptr);
    m_session->SetAlternativesReadyCallback([&](RoutesResult const & trip, bool shown)
    {
      TEST(shown, ());
      TEST_EQUAL(trip.m_routes.size(), 2, ());
      TEST(m_session->SelectTripVariant(1), ());
      m_session->EnableFollowMode();
      auto const & points = m_session->GetRoute()->GetPoly().GetPoints();
      TEST(std::find(points.begin(), points.end(), kTestAltRoute[2]) != points.end(), (points));
      altSignal.Signal();
    });
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(altSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("No alternatives event."));
}

// VoltNav: once the driver started the route, late alternatives are not given.
UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestDeferredAlternativesNotDuringGuidance)
{
  TimedSignal altSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [&, this]()
  {
    InitRoutingSession();
    m_session->SetRouter(make_unique<DeferredAltRouter>(), nullptr);
    m_session->SetRoutingCallbacks([this](RoutesResult const &, RouterResultCode) { m_session->EnableFollowMode(); },
                                   nullptr, nullptr, nullptr);
    m_session->SetAlternativesReadyCallback([&](RoutesResult const &, bool) { altSignal.Signal(); });
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(!altSignal.WaitUntil(steady_clock::now() + seconds(2)), ("Alternatives during guidance."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestFollowingInfoPreservesSeconds)
{
  TimedSignal signal;
  GetPlatform().RunTask(Platform::Thread::Gui, [this, &signal]()
  {
    InitRoutingSession();
    struct Case
    {
      double m_timeSec;
      int m_expectedSeconds;
    };
    Case const cases[] = {{0.0, 0},     {0.9, 0},   {20.75, 20},    {59.99, 59},      {60.0, 60},    {89.5, 89},
                          {89.999, 89}, {90.0, 90}, {1649.5, 1649}, {1649.999, 1649}, {1650.0, 1650}};
    for (auto const & test : cases)
    {
      Route route;
      route.SetGeometry(kTestRoute.begin(), kTestRoute.end());
      FillSubroutesInfo(route, kTestTurnsReachOnly, {test.m_timeSec / 3, test.m_timeSec * 2 / 3, test.m_timeSec});
      m_session->AssignRouteForTesting(std::move(route), RouterResultCode::NoError);

      for (bool const navigable : {true, false})
      {
        if (!navigable)
          TEST(m_session->DisableFollowMode(), ());
        TEST_EQUAL(m_session->IsNavigable(), navigable, ());
        FollowingInfo info;
        m_session->GetRouteFollowingInfo(info);
        TEST(info.IsValid(), (test.m_timeSec));
        TEST_EQUAL(info.m_time, test.m_expectedSeconds, ());
        TEST_EQUAL(platform::Duration(info.m_time).GetRoutingString(),
                   platform::Duration(test.m_timeSec).GetRoutingString(), (test.m_timeSec));
        TEST(!m_session->IsFinished(), (test.m_timeSec));
      }
    }
    signal.Signal();
  });
  TEST(signal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Following info timeout."));
}

UNIT_CLASS_TEST(AsyncGuiThreadTestWithRoutingSession, TestAlternativeEstimatesPreserveSeconds)
{
  TimedSignal builtSignal;
  size_t swapCount = 0;
  GetPlatform().RunTask(Platform::Thread::Gui, [this, &builtSignal, &swapCount]()
  {
    InitRoutingSession();
    m_session->SetRouter(
        make_unique<AltRoutesRouter>(swapCount, vector<double>{500, 1000, 1665}, vector<double>{600, 1200, 2085}),
        nullptr);
    m_session->SetRoutingCallbacks([&builtSignal](RoutesResult const &, RouterResultCode) { builtSignal.Signal(); },
                                   nullptr, nullptr, nullptr);
    m_session->BuildRoute(Checkpoints(kTestRoute.front(), kTestRoute.back()), RouterDelegate::kNoTimeout);
  });
  TEST(builtSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Route building timeout."));

  TimedSignal checkedSignal;
  GetPlatform().RunTask(Platform::Thread::Gui, [this, &checkedSignal]()
  {
    for (size_t const idx : {0, 1, 0})
    {
      m_session->SwapActiveAlternative(idx);
      FollowingInfo info;
      m_session->GetRouteFollowingInfo(info);
      TEST_EQUAL(info.m_time, idx == 0 ? 1665 : 2085, ());
      auto const expected = platform::Duration(idx == 0 ? 1680 : 2100).GetPlatformLocalizedString();
      TEST_EQUAL(platform::Duration(info.m_time).GetRoutingString(), expected, ());
      TEST_EQUAL(platform::Duration(m_session->GetRoute()->GetTotalTimeSec()).GetRoutingString(), expected, ());
    }
    checkedSignal.Signal();
  });
  TEST(checkedSignal.WaitUntil(steady_clock::now() + kRouteBuildingMaxDuration), ("Alternative checking timeout."));
}
}  // namespace routing_session_test
