#include "testing/testing.hpp"

#include "drape_frontend/horizon_haze.hpp"

#include "geometry/angles.hpp"

namespace horizon_haze_tests
{
dp::Color const kDay(0xEE, 0xF1, 0xEE);
dp::Color const kNight(0x13, 0x1E, 0x33);

UNIT_TEST(HorizonHaze_FollowsInclination)
{
  for (bool const isDarkMap : {false, true})
  {
    auto const opacity = [isDarkMap](double degrees)
    { return df::GetHorizonHazeColor(isDarkMap ? kNight : kDay, isDarkMap, math::DegToRad(degrees)).GetAlpha(); };

    TEST_EQUAL(opacity(0.0), 0, ("A flat map has no horizon"));
    TEST_LESS(opacity(1.0), 6, ("No jump when the map starts to incline"));
    TEST_LESS(opacity(20.0), opacity(40.0), ());
    TEST_EQUAL(opacity(50.0), opacity(80.0), ());
    TEST_LESS(opacity(80.0), 230, ("The map is still visible at the top"));
  }
}

UNIT_TEST(HorizonHaze_KeepsDayAndNight)
{
  auto const day = df::GetHorizonHazeColor(kDay, false /* isDarkMap */, 1.0);
  auto const night = df::GetHorizonHazeColor(kNight, true /* isDarkMap */, 1.0);
  TEST_GREATER(day.GetRed(), 190, ());
  TEST_LESS(night.GetRed(), 80, ("Does not dazzle at night"));
  TEST_GREATER(day.GetBlue(), day.GetRed(), ());
  TEST_GREATER(night.GetBlue(), night.GetRed(), ());
}
}  // namespace horizon_haze_tests
