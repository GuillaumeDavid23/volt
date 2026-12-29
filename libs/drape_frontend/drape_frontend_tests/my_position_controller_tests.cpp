#include "testing/testing.hpp"

#include "drape_frontend/animation_system.hpp"
#include "drape_frontend/drape_frontend_tests/visual_params_fixture.hpp"
#include "drape_frontend/my_position_controller.hpp"
#include "drape_frontend/screen_operations.hpp"
#include "drape_frontend/user_event_stream.hpp"

#include "geometry/angles.hpp"
#include "geometry/mercator.hpp"

#include "base/math.hpp"
#include "geometry/screenbase.hpp"

#include <atomic>
#include <chrono>
#include <cmath>
#include <deque>
#include <iostream>
#include <map>
#include <optional>
#include <random>
#include <string>
#include <type_traits>
#include <utility>

namespace my_position_controller_tests
{
using df::test_support::VisualParamsFixture;

UNIT_CLASS_TEST(VisualParamsFixture, StopFollowModesAndFirstFix)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 800, 600);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(-100, -100, 100, 100)));
  location::GpsInfo fix;
  fix.m_latitude = 47;
  fix.m_longitude = 8;
  fix.m_horizontalAccuracy = 5;
  fix.m_timestamp = 1;

  df::AnimationSystem animations;
  for (auto mode : {location::Follow, location::FollowAndRotate, location::NotFollow})
  {
    df::MyPositionController controller(
        {mode, 0.0 /* timeInBackground */, {}, false /* isRoutingActive */, false /* isAutozoomEnabled */, {}}, nullptr,
        animations);
    controller.OnUpdateScreen(screen);
    controller.OnLocationUpdate(fix, false /* isNavigable */, screen);
    TEST_EQUAL(controller.GetCurrentMode(), mode, ());
    controller.StopLocationFollow();
    TEST_EQUAL(controller.GetCurrentMode(), location::NotFollow, ());
  }

  df::MyPositionController pending({location::Follow,
                                    0.0 /* timeInBackground */,
                                    {},
                                    false /* isRoutingActive */,
                                    false /* isAutozoomEnabled */,
                                    {}},
                                   nullptr, animations);
  pending.OnUpdateScreen(screen);
  TEST_EQUAL(pending.GetCurrentMode(), location::PendingPosition, ());
  pending.StopLocationFollow();
  pending.OnLocationUpdate(fix, false /* isNavigable */, screen);
  TEST_EQUAL(pending.GetCurrentMode(), location::NotFollow, ());
}

UNIT_CLASS_TEST(VisualParamsFixture, ArrowAnimatesWithinTheTimeLimit)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 800, 600);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(-2.0, -2.0, 2.0, 2.0)));
  df::AnimationSystem animations;
  df::MyPositionController controller({location::NotFollow, 0.0, {}, false, false, {}}, nullptr, animations);
  controller.OnUpdateScreen(screen);

  location::GpsInfo fix;
  fix.m_horizontalAccuracy = 5.0;
  fix.m_timestamp = 1.0;
  controller.OnLocationUpdate(fix, false, screen);
  auto const start = controller.Position();

  // A short move starts at the displayed pose and takes kFollowMoveTimeSec. The controller reads the clock itself, so
  // the test checks only the ends of the move.
  auto const duration =
      std::chrono::duration_cast<df::AnimationClock::duration>(std::chrono::duration<double>(df::kFollowMoveTimeSec));
  fix.m_longitude = mercator::XToLon(start.x + 0.3);
  fix.m_timestamp += 1.0;
  controller.OnLocationUpdate(fix, false, screen);
  auto const moving = animations.GetArrowPose();
  TEST(moving.has_value(), ());
  TEST_EQUAL(moving->m_position, start, ());
  animations.Advance(df::AnimationClock::now() + duration);
  TEST(controller.GetDrawablePosition().EqualDxDy(controller.Position(), 1e-9), ());

  // A move that needs more than kMaxAnimationTimeSec snaps the arrow.
  fix.m_longitude = mercator::XToLon(start.x + 150.0);
  fix.m_timestamp += 1.0;
  controller.OnLocationUpdate(fix, false, screen);
  TEST(!animations.GetArrowPose().has_value(), ());
  TEST(controller.GetDrawablePosition().EqualDxDy(controller.Position(), 1e-9), ());
}

namespace
{
// Records the screen anchor of the follow-and-rotate requests.
class AnchorListener : public df::MyPositionController::Listener
{
public:
  void PositionChanged(m2::PointD const &, bool) override {}
  void ChangeModelView(m2::PointD const &, int, std::optional<df::ArrowPose> const &) override {}
  void ChangeModelView(double, std::optional<df::ArrowPose> const &) override {}
  void ChangeModelView(m2::RectD const &, std::optional<df::ArrowPose> const &) override {}
  void ChangeModelView(m2::PointD const &, double, m2::PointD const & pxZero, int,
                       std::optional<df::ArrowPose> const &) override
  {
    m_anchor = pxZero;
  }
  void ChangeModelView(double, m2::PointD const &, double, m2::PointD const & pxZero,
                       std::optional<df::ArrowPose> const &) override
  {
    m_anchor = pxZero;
  }

  std::optional<m2::PointD> m_anchor;
};

// The anchor of the first fix in navigation on a car-like surface with the given routing offset.
m2::PointD GetRoutingAnchor(m2::RectD const & visibleViewport, int routingOffsetY)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 1920, 720);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(-2.0, -2.0, 2.0, 2.0)));
  df::AnimationSystem animations;
  df::MyPositionController controller({location::FollowAndRotate,
                                       0.0 /* timeInBackground */,
                                       {},
                                       true /* isRoutingActive */,
                                       true /* isAutozoomEnabled */,
                                       {}},
                                      nullptr, animations);
  AnchorListener listener;
  controller.SetListener(make_ref(&listener));
  controller.OnUpdateScreen(screen);
  controller.SetVisibleViewport(visibleViewport);
  controller.UpdateRoutingOffsetY(false /* useDefault */, routingOffsetY);

  location::GpsInfo fix;
  fix.m_latitude = 48.8;
  fix.m_longitude = 2.3;
  fix.m_horizontalAccuracy = 5.0;
  fix.m_bearing = 180.0;
  fix.m_speed = 25.0;
  fix.m_timestamp = 1.0;
  controller.OnLocationUpdate(fix, true /* isNavigable */, screen);
  TEST_EQUAL(controller.GetCurrentMode(), location::FollowAndRotate, ());
  TEST(listener.m_anchor.has_value(), ());
  return *listener.m_anchor;
}
}  // namespace

UNIT_CLASS_TEST(VisualParamsFixture, RoutingAnchorKeepsTheOffsetThatFits)
{
  m2::RectD const viewport(0.0, 0.0, 1920.0, 720.0);
  auto const anchor = GetRoutingAnchor(viewport, 200);
  TEST_EQUAL(anchor.x, viewport.Center().x, ());
  TEST_ALMOST_EQUAL_ABS(anchor.y, 720.0 - 200.0 - df::Arrow3d::GetMaxBottomSize(), 1e-9, ());
}

// The Alpha 3 crash of 17/12 under Android Auto: a routing offset taller than the visible viewport put the anchor
// above the top of the 3D view, beyond the horizon. The follow animation then moved the camera far away (black map)
// and out of the world, and ScaleInto aborted on "Bad scale factor" in Debug.
UNIT_CLASS_TEST(VisualParamsFixture, RoutingAnchorStaysInTheVisibleViewport)
{
  m2::RectD const viewport(0.0, 0.0, 1920.0, 720.0);
  auto const anchor = GetRoutingAnchor(viewport, 838);
  TEST_EQUAL(anchor.x, viewport.Center().x, ());
  TEST_ALMOST_EQUAL_ABS(anchor.y, 0.2 * viewport.SizeY(), 1e-9, ());
  // Large text in landscape: the arrow is not left at the very top either.
  TEST_ALMOST_EQUAL_ABS(GetRoutingAnchor(viewport, 700).y, 0.2 * viewport.SizeY(), 1e-9, ());

  // The 3D navigation view keeps this anchor in the world through an auto zoom sweep.
  df::AnimationSystem animations;
  df::UserEventStream stream(animations);
  stream.AddEvent(make_unique_dp<df::ResizeEvent>(1920, 720));
  stream.AddEvent(make_unique_dp<df::SetAutoPerspectiveEvent>(true));
  auto const position = mercator::FromLatLon(48.8, 2.3);
  auto center = make_unique_dp<df::SetCenterEvent>(position, 15, false /* isAnim */, false /* trackVisibleViewport */);
  auto time = center->GetRequestTime();
  stream.AddEvent(std::move(center));
  bool changed, resized, active;
  stream.ProcessEvents(changed, resized, active, time);
  for (double autoScale : {2e-6, 1.2e-5, 1e-6, 1.5e-5})
  {
    auto event = make_unique_dp<df::FollowAndRotateEvent>(position, anchor, math::pi, autoScale);
    time = event->GetRequestTime();
    stream.AddEvent(std::move(event));
    // Fine steps: the horizon sweeps over the screen with the scale.
    for (int i = 0; i < 20000; ++i)
    {
      auto const & screen = stream.ProcessEvents(changed, resized, active, time + std::chrono::microseconds(300 * i));
      TEST(df::CheckBorders(screen), (autoScale, i, screen.ClipRect()));
      TEST_LESS(std::fabs(screen.GetOrg().y - position.y), 0.1, (autoScale, i, screen.GetOrg()));
    }
    TEST_ALMOST_EQUAL_ABS(stream.GetCurrentScreen().GetScale(), autoScale, 1e-12, ());
    TEST(stream.GetCurrentScreen().isPerspective(), (autoScale));
  }
}

// VoltNav (FB-025): the speed-based auto zoom follows the speed smoothly and ignores small fluctuations.
UNIT_TEST(SmoothAutoScale_UnknownTakesTarget)
{
  TEST_EQUAL(df::SmoothAutoScale(-1.0, 2.0, 1.0), 2.0, ());
  TEST_EQUAL(df::SmoothAutoScale(1.0, -1.0, 1.0), -1.0, ());
}

UNIT_TEST(SmoothAutoScale_DeadBandKeepsZoom)
{
  TEST_EQUAL(df::SmoothAutoScale(1.0, 1.05, 1.0), 1.0, ());
  TEST_EQUAL(df::SmoothAutoScale(1.0, 0.95, 1.0), 1.0, ());
}

UNIT_TEST(SmoothAutoScale_MovesPartiallyAndMonotonically)
{
  double scale = 1.0;
  double previous = scale;
  for (int i = 0; i < 30; ++i)
  {
    scale = df::SmoothAutoScale(scale, 2.0, 1.0 /* elapsedSec */);
    TEST_GREATER_OR_EQUAL(scale, previous, ());
    TEST_LESS_OR_EQUAL(scale, 2.0, ());
    previous = scale;
  }
  // One fix moves less than half of the way; after 30 s the zoom is within the dead band of the target.
  TEST_LESS(df::SmoothAutoScale(1.0, 2.0, 1.0), 1.5, ());
  TEST_GREATER(scale, 2.0 / 1.08, ());
}

UNIT_TEST(SmoothAutoScale_FluctuatingSpeedDoesNotOscillate)
{
  // Speed alternating around a value: targets alternate by +/- 5 %, the zoom stays still.
  double scale = 1.0;
  for (int i = 0; i < 20; ++i)
    scale = df::SmoothAutoScale(scale, i % 2 == 0 ? 1.05 : 0.95, 1.0);
  TEST_EQUAL(scale, 1.0, ());
}

UNIT_TEST(SmoothAutoScale_BadTimeCountsAsOneFix)
{
  TEST_EQUAL(df::SmoothAutoScale(1.0, 2.0, 0.0), df::SmoothAutoScale(1.0, 2.0, 1.0), ());
  TEST_EQUAL(df::SmoothAutoScale(1.0, 2.0, 100.0), df::SmoothAutoScale(1.0, 2.0, 5.0), ());
}

UNIT_TEST(SmoothCompass_ShakingHandKeepsMapStill)
{
  double constexpr kStep = 0.05;
  double const north = math::DegToRad(90.0);
  double direction = north;
  for (int i = 0; i < 200; ++i)
  {
    direction = df::SmoothCompass(direction, north + math::DegToRad(i % 2 == 0 ? 2.0 : -2.0), kStep);
    TEST_LESS(std::abs(direction - north), math::DegToRad(0.3), (i));
  }
}

UNIT_TEST(SmoothCompass_FollowsRealTurnByShortestWay)
{
  double constexpr kStep = 0.05;
  double const target = math::DegToRad(80.0);
  double direction = math::DegToRad(350.0);
  for (int i = 0; i < 10; ++i)
  {
    direction = df::SmoothCompass(direction, target, kStep);
    TEST(direction > math::DegToRad(349.0) || direction < target + 1e-9, ("Turns through the north", direction));
  }
  TEST_LESS(std::abs(ang::GetShortestDistance(direction, target)), math::DegToRad(9.0), ("Half a second for 90°"));
  for (int i = 0; i < 40; ++i)
    direction = df::SmoothCompass(direction, target, kStep);
  TEST_LESS(std::abs(ang::GetShortestDistance(direction, target)), math::DegToRad(1.0), ());
}

UNIT_TEST(SmoothCompass_OldOrBadValues)
{
  TEST_ALMOST_EQUAL_ABS(df::SmoothCompass(1.0, 2.0, 5.0), 2.0, 1e-9, ("Compass back after a pause"));
  TEST_EQUAL(df::SmoothCompass(1.0, std::numeric_limits<double>::quiet_NaN(), 0.05), 1.0, ());
}

UNIT_TEST(VehicleTilt_LeansWithTheMap)
{
  TEST_EQUAL(df::GetVehicleTilt(0.0), 0.0, ("From above on a flat map"));
  double previous = 0.0;
  for (int degrees = 1; degrees <= 60; ++degrees)
  {
    double const mapTilt = math::DegToRad(static_cast<double>(degrees));
    double const tilt = df::GetVehicleTilt(mapTilt);
    TEST_GREATER_OR_EQUAL(tilt, mapTilt, (degrees));
    TEST_GREATER_OR_EQUAL(tilt, previous - 1e-9, (degrees));
    TEST_LESS(tilt - previous, math::DegToRad(5.0), ("No jump when the view goes to 3D", degrees));
    previous = tilt;
  }
}

UNIT_TEST(SmoothDriveCamera_FollowsTheCarThroughATurn)
{
  double constexpr kStep = 0.2;
  // The car turns by 90 degrees in 2 seconds, through the north.
  double car = math::DegToRad(320.0);
  double camera = car;
  double maxLag = 0.0;
  for (int i = 0; i < 10; ++i)
  {
    car = ang::AngleIn2PI(car + math::DegToRad(9.0));
    camera = df::SmoothDriveCamera(camera, car, kStep);
    double const lag = ang::GetShortestDistance(camera, car);
    TEST_GREATER(lag, 0.0, ("The car turns before the map", i));
    maxLag = std::max(maxLag, lag);
  }
  TEST_GREATER(maxLag, math::DegToRad(10.0), ());
  TEST_LESS(maxLag, math::DegToRad(25.0), ("The road ahead stays ahead"));
  for (int i = 0; i < 10; ++i)
    camera = df::SmoothDriveCamera(camera, car, kStep);
  TEST_LESS(std::abs(ang::GetShortestDistance(camera, car)), math::DegToRad(0.5), ("Behind the car after the turn"));
}

UNIT_TEST(SmoothDriveCamera_LimitsAndBadValues)
{
  double const lag =
      ang::GetShortestDistance(df::SmoothDriveCamera(0.0, math::DegToRad(170.0), 0.0), math::DegToRad(170.0));
  TEST_ALMOST_EQUAL_ABS(lag, math::DegToRad(30.0), 1e-9, ("A U-turn is not hidden"));
  TEST_EQUAL(df::SmoothDriveCamera(1.0, 2.0, 10.0), 2.0, ("Signal back after a tunnel"));
  TEST_EQUAL(df::SmoothDriveCamera(1.0, std::numeric_limits<double>::quiet_NaN(), 0.2), 1.0, ());
  TEST_ALMOST_EQUAL_ABS(df::SmoothDriveCamera(1.0, 1.2, -0.5), 1.0, 1e-9, ("The clock went back"));
}

// VoltNav (native crashes of 17/12 and 20/12): a camera animation that leaves the world, or turns NaN, must not reach
// ScaleInto, whose LOG(LERROR) aborts Debug builds while driving.
UNIT_TEST(UsableCameraScreen_RejectsNonFiniteAndBeyondThePole)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 1200, 600);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(2.0, 58.0, 2.1, 58.05)));
  TEST(df::IsUsableCameraScreen(screen), (screen.ClipRect()));

  ScreenBase beyond = screen;
  beyond.SetOrg(m2::PointD(2.0, -389.6));
  TEST(!df::IsUsableCameraScreen(beyond), (beyond.ClipRect()));

#ifndef DEBUG
  // In Debug the rect's own ASSERT stops such a screen before it exists.
  ScreenBase nan = screen;
  nan.SetOrg(m2::PointD(math::Nan(), 58.0));
  TEST(!df::IsUsableCameraScreen(nan), (nan.ClipRect()));
#endif
}

UNIT_CLASS_TEST(VisualParamsFixture, AnchorBeyondTheHorizonNeverGivesAnUnusableScreen)
{
  // The 17/12 reproduction: the anchor 150 px above a 1920x720 3D view, without the GetRoutingRotationPixelCenter
  // bound. The camera used to jump ~1000 km and ScaleInto logged "Bad scale factor"; now the bad frames are dropped.
  df::AnimationSystem animations;
  df::UserEventStream stream(animations);
  stream.AddEvent(make_unique_dp<df::ResizeEvent>(1920, 720));
  stream.AddEvent(make_unique_dp<df::SetAutoPerspectiveEvent>(true));
  auto const position = mercator::FromLatLon(48.8, 2.3);
  auto center = make_unique_dp<df::SetCenterEvent>(position, 15, false /* isAnim */, false /* trackVisibleViewport */);
  auto time = center->GetRequestTime();
  stream.AddEvent(std::move(center));
  bool changed, resized, active;
  stream.ProcessEvents(changed, resized, active, time);
  for (double autoScale : {2e-6, 1.5e-5, 1e-6, 1.2e-5})
  {
    auto event = make_unique_dp<df::FollowAndRotateEvent>(position, m2::PointD(960, -150), math::pi, autoScale);
    time = event->GetRequestTime();
    stream.AddEvent(std::move(event));
    for (int i = 0; i < 20000; ++i)
    {
      auto const & screen = stream.ProcessEvents(changed, resized, active, time + std::chrono::microseconds(300 * i));
      TEST(df::IsUsableCameraScreen(screen), (autoScale, i, screen.ClipRect()));
    }
  }
}

UNIT_CLASS_TEST(VisualParamsFixture, AutoZoomDoesNotJumpAfterAStop)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 800, 600);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(2.0, 58.0, 2.1, 58.05)));
  df::AnimationSystem animations;
  df::MyPositionController controller({location::FollowAndRotate, 0.0, {}, true, true, {}}, nullptr, animations);
  controller.OnUpdateScreen(screen);

  location::GpsInfo fix;
  fix.m_latitude = 49.9;
  fix.m_longitude = 2.3;
  fix.m_horizontalAccuracy = 5;
  fix.m_timestamp = 1;
  double previous = 0.0;
  double maxStep = 0.0;
  // 90 km/h, braking to a light, 20 s of stop, then departure. The routing session sends five positions per second.
  double constexpr kPeriod = 0.2;
  for (double t = 0; t < 90; t += kPeriod)
  {
    double const speed =
        t < 20 ? 25 : (t < 28 ? 25 - 25 * (t - 20) / 8 : (t < 48 ? 0 : std::min(25.0, 1.5 * (t - 48))));
    fix.m_speed = std::max(speed, 0.0);
    fix.m_timestamp += kPeriod;
    fix.m_latitude += fix.m_speed * kPeriod / 111000.0;
    controller.OnLocationUpdate(fix, true /* isNavigable */, screen);
    double const scale = controller.GetAutoScale();
    TEST_GREATER(scale, 0.0, (t));
    if (t > kPeriod)
      maxStep = std::max(maxStep, std::abs(std::log2(scale / previous)));
    previous = scale;
  }
  // In zoom levels per position.
  TEST_LESS(maxStep, 0.2, ());
}

UNIT_TEST(SmoothAutoScale_NonFiniteNeverSticks)
{
  double const nan = math::Nan();
  // A fix without accuracy gives a NaN target: the zoom stays.
  TEST_EQUAL(df::SmoothAutoScale(1.0, nan, 1.0), 1.0, ());
  TEST_EQUAL(df::SmoothAutoScale(1.0, math::Infinity(), 1.0), 1.0, ());
  // A zoom already broken takes the next good target.
  TEST_EQUAL(df::SmoothAutoScale(nan, 2.0, 1.0), 2.0, ());
}

namespace camera_fuzz
{
// VoltNav (contre-expertise 21/12): the NaN guard of 882af5cf only shows that one reproduction no longer reaches
// ScaleInto. These tests drive UserEventStream with long random sequences of the camera requests the app sends
// (follow and rotate with the guidance anchor, rotations, perspective switches, surface resizes as when Android Auto
// connects or the phone turns, centre/rect jumps, gestures) at random frame times, including multi-minute gaps as on
// resume, and check that no frame gives an unusable screen and that nothing logs an error (fatal in Debug APKs).
std::atomic<int> g_errors{0};
std::atomic<int> g_guards{0};
int g_lastKind = -1;
std::map<int, int> g_errorsByKind;
std::map<int, int> g_guardsByKind;
base::LogMessageFn g_previousLog = nullptr;

void CountingLog(base::LogLevel level, base::SrcPoint const & src, std::string const & msg)
{
  if (level == base::LERROR)
  {
    ++g_errorsByKind[g_lastKind];
    if (g_errors.fetch_add(1) < 5)
      std::cerr << "LOG ERROR after request " << g_lastKind << " " << DebugPrint(src) << msg << std::endl;
    return;
  }
  if (level == base::LWARNING && msg.find("unusable screen") != std::string::npos)
  {
    ++g_guardsByKind[g_lastKind];
    g_guards.fetch_add(1);
    return;
  }
  g_previousLog(level, src, msg);
}

struct LogCounter
{
  LogCounter()
  {
    g_errors = 0;
    g_guards = 0;
    g_errorsByKind.clear();
    g_guardsByKind.clear();
    g_previousLog = base::SetLogMessageFn(&CountingLog);
  }
  ~LogCounter() { base::SetLogMessageFn(g_previousLog); }
};

class Driver
{
public:
  Driver(uint32_t seed, bool extreme) : m_rng(seed), m_stream(m_animations), m_extreme(extreme)
  {
    m_time = std::chrono::steady_clock::now();
    Add(make_unique_dp<df::ResizeEvent>(1080, 2340));
    Add(make_unique_dp<df::SetCenterEvent>(Position(), 15, false /* isAnim */, false /* trackVisibleViewport */));
    Process(0);
  }

  void Step()
  {
    int const kind = Int(0, 15);
    g_lastKind = std::min(kind, 10);
    switch (kind)
    {
    case 0:
    {
      // Phone portrait/landscape, Android Auto surfaces (wide, narrow, with a tiny first layout).
      static uint32_t const kSizes[][2] = {{1080, 2340}, {2340, 1080}, {800, 480}, {1920, 720},
                                           {1280, 720},  {480, 800},   {64, 48},   {1, 1}};
      auto const & s = kSizes[Int(0, 7)];
      m_size = {s[0], s[1]};
      Note("resize", s[0], s[1]);
      Add(make_unique_dp<df::ResizeEvent>(s[0], s[1]));
      break;
    }
    case 1:
    {
      bool const on = Int(0, 1) == 1;
      Note("perspective", on);
      Add(make_unique_dp<df::SetAutoPerspectiveEvent>(on));
      break;
    }
    case 2:
    {
      double const azimuth = Real(-50.0, 50.0);
      bool const anim = Int(0, 1) == 1;
      Note("rotate", azimuth, anim);
      Add(make_unique_dp<df::RotateEvent>(azimuth, anim));
      break;
    }
    case 3:
    {
      auto const c = Position();
      int const zoom = Int(-1, 20);
      bool const anim = Int(0, 1) == 1, track = Int(0, 1) == 1;
      Note("center", c, zoom, anim, track);
      Add(make_unique_dp<df::SetCenterEvent>(c, zoom, anim, track));
      break;
    }
    case 4:
    {
      auto const c = Position();
      double const half = Real(1e-5, 5.0);
      m2::RectD const r(c.x - half, c.y - half * Real(0.1, 2.0), c.x + half, c.y + half);
      bool const rotate = Int(0, 1) == 1;
      int const zoom = Int(-1, 19);
      bool const anim = Int(0, 1) == 1, visible = Int(0, 1) == 1;
      Note("rect", r, rotate, zoom, anim, visible);
      Add(make_unique_dp<df::SetRectEvent>(r, rotate, zoom, anim, visible));
      break;
    }
    case 5:
    {
      auto const c = Position();
      double const half = Real(1e-5, 2.0);
      m2::AnyRectD const r(c, ang::AngleD(Real(-7.0, 7.0)), m2::RectD(-half, -half, half, half));
      bool const anim = Int(0, 1) == 1, fit = Int(0, 1) == 1, visible = Int(0, 1) == 1;
      Note("anyrect", r, anim, fit, visible);
      Add(make_unique_dp<df::SetAnyRectEvent>(r, anim, fit, visible));
      break;
    }
    case 6:
    {
      double const f = std::exp(Real(-4.0, 4.0));
      auto const px = Pixel();
      bool const anim = Int(0, 1) == 1;
      Note("scale", f, px, anim);
      Add(make_unique_dp<df::ScaleEvent>(f, px, anim));
      break;
    }
    case 7:
    {
      double const range = m_extreme ? 3.0 : 1.0;
      double const x = Real(-range, range), y = Real(-range, range);
      bool const anim = Int(0, 1) == 1;
      Note("move", x, y, anim);
      Add(make_unique_dp<df::MoveEvent>(x, y, anim));
      break;
    }
    case 8:
    {
      double const range = m_extreme ? 5000 : 300;
      double const x = Real(-range, range), y = Real(-range, range);
      Note("scroll", x, y);
      Add(make_unique_dp<df::ScrollEvent>(x, y));
      break;
    }
    case 9:
    {
      double const w = m_size.first, h = m_size.second;
      m2::RectD const r(Real(0, w / 2), Real(0, h / 2), Real(w / 2 + 1, w), Real(h / 2 + 1, h));
      Note("viewport", r);
      Add(make_unique_dp<df::SetVisibleViewportEvent>(r));
      break;
    }
    default:
    {
      // Guidance: the arrow anchor sits low in the view, sometimes outside it (17/12 reproduction), with the speed
      // auto zoom or a preferred zoom level, while the position moves a few metres per fix.
      m_follow = m_follow + m2::PointD(Real(-2e-4, 2e-4), Real(-2e-4, 2e-4));
      if (Int(0, 30) == 0)
        m_follow = Position();
      // The app keeps the anchor inside the view (GetRoutingRotationPixelCenter); the extreme run does not.
      m2::PointD const anchor = m_extreme ? m2::PointD(Real(-0.2, 1.2) * m_size.first, Real(-0.3, 1.1) * m_size.second)
                                          : m2::PointD(Real(0.1, 0.9) * m_size.first, Real(0.3, 0.95) * m_size.second);
      double const azimuth = Real(-10.0, 10.0);
      if (Int(0, 1) == 0)
      {
        double const autoScale = Real(1e-7, 1e-3);
        Note("follow", m_follow, anchor, azimuth, "autoscale", autoScale);
        Add(make_unique_dp<df::FollowAndRotateEvent>(m_follow, anchor, azimuth, autoScale));
      }
      else
      {
        // Guidance asks for street zooms; the extreme run also asks for the whole world.
        int const zoom = m_extreme ? Int(-1, 19) : Int(10, 19);
        Note("follow", m_follow, anchor, azimuth, "zoom", zoom);
        Add(make_unique_dp<df::FollowAndRotateEvent>(m_follow, anchor, azimuth, zoom));
      }
      break;
    }
    }

    // Frame cadence: several events in one frame, 60 fps, a stalled frame, or the app coming back after minutes.
    static int const kStepsMs[] = {0, 1, 16, 16, 16, 33, 120, 700, 2500, 180000};
    int const stepMs = kStepsMs[Int(0, 9)];
    m_history.back() += " +" + std::to_string(stepMs) + "ms";
    Process(stepMs);
  }

  void Process(int stepMs)
  {
    m_time += std::chrono::milliseconds(stepMs);
    bool changed, resized, active;
    auto const & screen = m_stream.ProcessEvents(changed, resized, active, m_time);
    if (!df::IsUsableCameraScreen(screen))
      ++m_unusable;
  }

  int Unusable() const { return m_unusable; }
  std::string History() const
  {
    std::string h;
    for (auto const & line : m_history)
      h += "\n    " + line;
    return h + "\n    -> screen " + ToString(m_stream.GetCurrentScreen().GlobalRect());
  }

private:
  template <typename... Args>
  void Note(Args const &... args)
  {
    std::string line = ToString(m_stream.GetCurrentScreen().GlobalRect()) + " :";
    ((line += " " + ToString(args)), ...);
    m_history.push_back(std::move(line));
    if (m_history.size() > 4)
      m_history.pop_front();
  }
  template <typename T>
  static std::string ToString(T const & v)
  {
    if constexpr (std::is_convertible_v<T, std::string>)
      return v;
    else
    {
      using ::DebugPrint;
      return DebugPrint(v);
    }
  }

  void Add(drape_ptr<df::UserEvent> && e) { m_stream.AddEvent(std::move(e)); }
  int Int(int lo, int hi) { return std::uniform_int_distribution<int>(lo, hi)(m_rng); }
  double Real(double lo, double hi) { return std::uniform_real_distribution<double>(lo, hi)(m_rng); }
  m2::PointD Pixel() { return {Real(0, m_size.first), Real(0, m_size.second)}; }

  // Mostly France, sometimes the edges of the world (antimeridian, far north and south).
  m2::PointD Position()
  {
    switch (m_extreme ? Int(0, 9) : 9)
    {
    case 0: return mercator::FromLatLon(Real(80.0, 85.0), Real(-180.0, 180.0));
    case 1: return mercator::FromLatLon(Real(-85.0, -80.0), Real(-180.0, 180.0));
    case 2: return mercator::FromLatLon(Real(-60.0, 60.0), Int(0, 1) ? Real(179.0, 180.0) : Real(-180.0, -179.0));
    default: return mercator::FromLatLon(Real(43.0, 51.0), Real(-4.5, 7.5));
    }
  }

  std::mt19937 m_rng;
  df::AnimationSystem m_animations;
  df::UserEventStream m_stream;
  std::chrono::steady_clock::time_point m_time;
  std::pair<uint32_t, uint32_t> m_size{1080, 2340};
  m2::PointD m_follow = mercator::FromLatLon(49.9, 2.3);
  bool m_extreme;
  int m_unusable = 0;
  std::deque<std::string> m_history;
};

int RunFuzz(bool extreme)
{
  int unusable = 0;
  int faults = 0;
  for (uint32_t seed = 1; seed <= 200; ++seed)
  {
    Driver driver(seed, extreme);
    for (int i = 0; i < 2000; ++i)
    {
      int const errorsBefore = g_errors;
      driver.Step();
      if (g_errors != errorsBefore || driver.Unusable() > 0)
      {
        if (++faults <= 3)
          LOG(LWARNING, ("Camera fuzz: first fault, seed", seed, "step", i, driver.History()));
        break;
      }
    }
    unusable += driver.Unusable();
  }
  LOG(LINFO, ("Camera fuzz", extreme ? "extreme" : "app-like", "requests: 400000 steps, unusable frames", unusable,
              "errors", g_errors.load(), "animations refused by the guard", g_guards.load(), "errors by request",
              g_errorsByKind, "refusals by request", g_guardsByKind));
  return unusable;
}

// Requests the app sends: France, guidance anchor inside the view, gestures of normal amplitude.
UNIT_CLASS_TEST(VisualParamsFixture, CameraFuzz_AppLikeRequests)
{
  LogCounter counter;
  TEST_EQUAL(RunFuzz(false /* extreme */), 0, ());
  TEST_EQUAL(g_errors.load(), 0, (g_errorsByKind));
}

// Edges of the world, anchors outside the view, flings of several screens: before the ScaleInto fix, a scroll or a
// rotation of a zoomed-out map past a pole logged "Bad scale factor" (fatal in Debug) in a few dozen requests.
UNIT_CLASS_TEST(VisualParamsFixture, CameraFuzz_ExtremeRequests)
{
  LogCounter counter;
  TEST_EQUAL(RunFuzz(true /* extreme */), 0, ());
  TEST_EQUAL(g_errors.load(), 0, (g_errorsByKind));
}
}  // namespace camera_fuzz
}  // namespace my_position_controller_tests
