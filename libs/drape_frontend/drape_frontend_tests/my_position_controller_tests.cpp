#include "testing/testing.hpp"

#include "drape_frontend/animation_system.hpp"
#include "drape_frontend/drape_frontend_tests/visual_params_fixture.hpp"
#include "drape_frontend/my_position_controller.hpp"
#include "drape_frontend/screen_operations.hpp"
#include "drape_frontend/user_event_stream.hpp"

#include "geometry/mercator.hpp"

#include "base/math.hpp"
#include "geometry/screenbase.hpp"

#include <chrono>
#include <cmath>
#include <optional>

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

  // A short move starts at the displayed pose and takes kShortMoveTimeSec. The controller reads the clock itself, so
  // the test checks only the ends of the move.
  auto const duration =
      std::chrono::duration_cast<df::AnimationClock::duration>(std::chrono::duration<double>(df::kShortMoveTimeSec));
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
  TEST_EQUAL(anchor, m2::PointD(viewport.Center().x, viewport.minY()), ());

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

  ScreenBase nan = screen;
  nan.SetOrg(m2::PointD(math::Nan(), 58.0));
  TEST(!df::IsUsableCameraScreen(nan), (nan.ClipRect()));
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

UNIT_TEST(SmoothAutoScale_NonFiniteNeverSticks)
{
  double const nan = math::Nan();
  // A fix without accuracy gives a NaN target: the zoom stays.
  TEST_EQUAL(df::SmoothAutoScale(1.0, nan, 1.0), 1.0, ());
  TEST_EQUAL(df::SmoothAutoScale(1.0, math::Infinity(), 1.0), 1.0, ());
  // A zoom already broken takes the next good target.
  TEST_EQUAL(df::SmoothAutoScale(nan, 2.0, 1.0), 2.0, ());
}
}  // namespace my_position_controller_tests
