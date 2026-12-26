#include "testing/testing.hpp"

#include "drape_frontend/building_light.hpp"

#include "drape/color.hpp"

namespace building_light_tests
{
UNIT_TEST(BuildingLight_WallShades)
{
  TEST_EQUAL(df::GetWallShade(df::kLightDirection), df::kWallShadesCount - 1, ());
  TEST_EQUAL(df::GetWallShade(-df::kLightDirection), 0, ());
  TEST_GREATER(df::GetWallShade({0.0, 1.0}), df::GetWallShade({0.0, -1.0}), ("The north wall is lit"));
  TEST_GREATER(df::GetWallShade({-1.0, 0.0}), df::GetWallShade({1.0, 0.0}), ("The west wall is lit"));

  for (bool const isDarkMap : {false, true})
    for (size_t shade = 1; shade < df::kWallShadesCount; ++shade)
      TEST_GREATER(df::GetWallBrightness(shade, isDarkMap), df::GetWallBrightness(shade - 1, isDarkMap), (shade));
  for (bool const isDarkMap : {false, true})
    TEST_LESS(df::GetWallBrightness(df::kWallShadesCount - 1, isDarkMap), df::GetRoofBrightness(isDarkMap),
              ("A roof is lighter than each wall"));
}

UNIT_TEST(BuildingLight_WarmSunAndBlueShadow)
{
  dp::Color const grey(150, 150, 150, 200);
  for (bool const isDarkMap : {false, true})
  {
    auto const lit = df::GetWallColor(grey, df::kWallShadesCount - 1, isDarkMap);
    TEST_GREATER(lit.GetRed(), lit.GetBlue(), (isDarkMap));
    auto const shaded = df::GetWallColor(grey, 0, isDarkMap);
    TEST_LESS(shaded.GetRed(), shaded.GetBlue(), (isDarkMap));
    TEST_EQUAL(lit.GetAlpha(), grey.GetAlpha(), ());
  }
  auto const white = df::GetWallColor(dp::Color(255, 255, 255, 255), df::kWallShadesCount - 1, true /* isDarkMap */);
  TEST_EQUAL(white.GetGreen(), 255, ("No overflow"));
}

UNIT_TEST(BuildingLight_RoofEdgeIsDrawn)
{
  TEST_GREATER(df::GetRoofEdgeBrightness(true /* isDarkMap */), df::GetRoofBrightness(true), ("Bright edge at night"));
  TEST_LESS(df::GetRoofEdgeBrightness(false /* isDarkMap */), df::GetRoofBrightness(false), ("Dark edge by day"));
}

// The three dark themes, from tools/volt/map_style/palettes.py.
UNIT_TEST(BuildingLight_NightBuildingsStandOut)
{
  struct Theme
  {
    dp::Color m_background, m_building;
  };
  auto const luma = [](dp::Color const & c) { return 0.299 * c.GetRed() + 0.587 * c.GetGreen() + 0.114 * c.GetBlue(); };

  for (auto const & theme :
       {Theme{{0x13, 0x1E, 0x33}, {0x22, 0x30, 0x4B}}, Theme{{0x1C, 0x24, 0x30}, {0x30, 0x3B, 0x4D}},
        Theme{{0x14, 0x26, 0x2F}, {0x24, 0x40, 0x4B}}})
  {
    double const ground = luma(theme.m_background);
    for (bool const hasRoute : {false, true})
    {
      double const opacity = df::GetBuildingsOpacity(hasRoute, true /* isDarkMap */);
      double const roof = luma(theme.m_building * df::GetRoofBrightness(true /* isDarkMap */));
      TEST_GREATER(opacity * (roof - ground), 25.0, (hasRoute));
      // The driver sees the walls that face them, often the darkest ones when the car goes north.
      // As in area3d.vsh.glsl, a wall gets 80% of its color or more.
      double const wall = 0.8 * luma(df::GetWallColor(theme.m_building, 0, true /* isDarkMap */));
      TEST_GREATER(opacity * (roof - wall), 15.0, (hasRoute));
    }
  }
}

UNIT_TEST(BuildingLight_StreetsStayVisibleAroundRoute)
{
  for (bool const isDarkMap : {false, true})
    TEST_LESS(df::GetBuildingsOpacity(true, isDarkMap), df::GetBuildingsOpacity(false, isDarkMap), (isDarkMap));
}

UNIT_TEST(BuildingLight_ShadowComesWithHeight)
{
  TEST_EQUAL(df::GetShadowsOpacity(0.0f), 0.0f, ());
  TEST_EQUAL(df::GetShadowsOpacity(0.5f), 0.0f, ("The shadow is longer than such a low building"));
  TEST_GREATER(df::GetShadowsOpacity(0.9f), 0.0f, ());
  TEST_LESS(df::GetShadowsOpacity(0.9f), 1.0f, ());
  TEST_EQUAL(df::GetShadowsOpacity(1.0f), 1.0f, ());
}

UNIT_TEST(BuildingLight_ShadowIsOppositeToLight)
{
  auto const shift = df::GetShadowShift(10.0);
  TEST_LESS(m2::DotProduct(shift, df::kLightDirection), 0.0, ());
  TEST_LESS(shift.Length(), 10.0, ());
}
}  // namespace building_light_tests
