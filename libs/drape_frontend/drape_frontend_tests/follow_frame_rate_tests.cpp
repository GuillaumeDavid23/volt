#include "testing/testing.hpp"

#include "drape_frontend/follow_frame_rate.hpp"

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
  TEST(rate.HasBuildings(), ());

  Run(rate, 0.06, 400);
  TEST_EQUAL(rate.GetFrameTime(), FollowFrameRate::kSlowFrameSec, ());
  TEST(!rate.HasBuildings(), ());

  Run(rate, 0.005, 100000);
  TEST(rate.HasBuildings(), ());
  TEST(rate.HasShadows(), ());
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
