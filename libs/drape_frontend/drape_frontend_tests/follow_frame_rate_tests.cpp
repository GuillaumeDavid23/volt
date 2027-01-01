#include "testing/testing.hpp"

#include "drape_frontend/follow_frame_rate.hpp"

#include <cmath>

namespace follow_frame_rate_tests
{
using df::FollowFrameRate;

void Run(FollowFrameRate & rate, double workSec, int frames)
{
  for (int i = 0; i < frames; ++i)
    rate.OnFrame(workSec);
}

UNIT_TEST(FollowFrameRate_KeepsFastFrames)
{
  FollowFrameRate rate;
  // The display holds each frame until its next refresh.
  for (int i = 0; i < 6000; ++i)
  {
    // A long frame each second, when tiles are loaded.
    rate.OnFrame(i % 60 == 0 ? 0.05 : FollowFrameRate::kFastFrameSec);
    TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kFastFrameSec, (i));
    TEST(rate.HasShadows(), (i));
  }
}

UNIT_TEST(FollowFrameRate_SlowDeviceGetsSteadyFrames)
{
  FollowFrameRate rate;
  Run(rate, 0.025, 200);
  TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kSlowFrameSec, ());
  Run(rate, 0.025, 10000);
  TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kSlowFrameSec, ());
}

UNIT_TEST(FollowFrameRate_LosesEffectsFirst)
{
  FollowFrameRate rate;
  Run(rate, 0.025, 95);
  TEST(!rate.HasShadows(), ());
  TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kFastFrameSec, ());

  // Without the shadows the device has enough time.
  Run(rate, FollowFrameRate::kFastFrameSec, 200);
  TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kFastFrameSec, ());
  TEST_EQUAL(rate.GetBuildingsVisibility(), 1.0, ());

  Run(rate, 0.06, 400);
  TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kSlowFrameSec, ());
  TEST_EQUAL(rate.GetBuildingsVisibility(), 0.0, ());

  Run(rate, 0.005, 100000);
  TEST_EQUAL(rate.GetBuildingsVisibility(), 1.0, ());
  TEST(rate.HasShadows(), ());
}

UNIT_TEST(FollowFrameRate_BuildingsNeverChangeInOneFrame)
{
  FollowFrameRate rate;
  double previous = rate.GetBuildingsVisibility();
  auto const run = [&](double workSec, double target)
  {
    int partial = 0;
    for (int i = 0; i < 100000 && rate.GetBuildingsVisibility() != target; ++i)
    {
      rate.OnFrame(workSec);
      double const visibility = rate.GetBuildingsVisibility();
      TEST_LESS(std::fabs(visibility - previous), 0.2, (i));
      // The scene must be drawn until the end of the change, also when the car does not move.
      bool const isPartial = visibility > 0.0 && visibility < 1.0;
      TEST(!isPartial || rate.AreEffectsChanging(true /* isFollowing */), (i, visibility));
      partial += isPartial;
      previous = visibility;
    }
    TEST_EQUAL(rate.GetBuildingsVisibility(), target, ());
    TEST(!rate.AreEffectsChanging(true /* isFollowing */), ());
    TEST_GREATER(partial, 4, ());
  };
  run(0.06, 0.0);
  run(0.005, 1.0);
}

UNIT_TEST(FollowFrameRate_FreeMapGetsEffectsBack)
{
  FollowFrameRate rate;
  Run(rate, 0.06, 400);
  TEST_EQUAL(rate.GetShadowsVisibility(), 0.0, ());
  TEST_EQUAL(rate.GetBuildingsVisibility(), 0.0, ());

  // The driver moves the map: it has everything again, but not in one frame.
  TEST(rate.AreEffectsChanging(false /* isFollowing */), ());
  rate.OnFreeFrame(FollowFrameRate::kSlowFrameSec);
  TEST_LESS(rate.GetShadowsVisibility(), 0.2, ());
  TEST_GREATER(rate.GetShadowsVisibility(), 0.0, ());
  for (int i = 0; i < 30; ++i)
    rate.OnFreeFrame(FollowFrameRate::kSlowFrameSec);
  TEST_EQUAL(rate.GetShadowsVisibility(), 1.0, ());
  TEST_EQUAL(rate.GetBuildingsVisibility(), 1.0, ());
  TEST(!rate.AreEffectsChanging(false /* isFollowing */), ());

  // Back to the car, they leave progressively too.
  TEST(rate.AreEffectsChanging(true /* isFollowing */), ());
  rate.OnFrame(0.06);
  TEST_GREATER(rate.GetBuildingsVisibility(), 0.8, ());
}

UNIT_TEST(FollowFrameRate_ComesBackAndWaitsLongerEachTime)
{
  FollowFrameRate rate;
  int previous = 0;
  for (int attempt = 0; attempt < 4; ++attempt)
  {
    Run(rate, 0.025, 200);
    TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kSlowFrameSec, (attempt));
    int frames = 0;
    for (; rate.GetFrameTime() == FollowFrameRate::kSlowFrameSec; ++frames)
      rate.OnFrame(0.006);
    TEST_GREATER(frames, previous, (attempt));
    previous = frames;
  }
}
}  // namespace follow_frame_rate_tests
