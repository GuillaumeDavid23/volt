#include "testing/testing.hpp"

#include "drape_frontend/building_light.hpp"

namespace building_light_tests
{
UNIT_TEST(BuildingLight_WallShades)
{
  TEST_EQUAL(df::GetWallShade(df::kLightDirection), df::kWallShadesCount - 1, ());
  TEST_EQUAL(df::GetWallShade(-df::kLightDirection), 0, ());
  TEST_GREATER(df::GetWallShade({0.0, 1.0}), df::GetWallShade({0.0, -1.0}), ("The north wall is lit"));
  TEST_GREATER(df::GetWallShade({-1.0, 0.0}), df::GetWallShade({1.0, 0.0}), ("The west wall is lit"));

  for (size_t shade = 1; shade < df::kWallShadesCount; ++shade)
    TEST_GREATER(df::GetWallBrightness(shade), df::GetWallBrightness(shade - 1), (shade));
  TEST_LESS(df::GetWallBrightness(df::kWallShadesCount - 1), 1.0f, ("A roof is lighter than each wall"));
}

UNIT_TEST(BuildingLight_ShadowIsOppositeToLight)
{
  auto const shift = df::GetShadowShift(10.0);
  TEST_LESS(m2::DotProduct(shift, df::kLightDirection), 0.0, ());
  TEST_LESS(shift.Length(), 10.0, ());
}
}  // namespace building_light_tests
