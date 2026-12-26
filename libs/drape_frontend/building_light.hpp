#pragma once

#include "drape/color.hpp"

#include "geometry/point2d.hpp"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>

namespace df
{
// Volt: the light comes from the north-west and stays there when the map turns, as on paper maps.
// In mercator coordinates, towards the light.
inline m2::PointD const kLightDirection{-0.6, 0.8};

// Each shade is a separate color of the texture, so there are only a few of them.
size_t constexpr kWallShadesCount = 5;

// |outerNormal| is a unit vector. 0 is the darkest shade.
inline size_t GetWallShade(m2::PointD const & outerNormal)
{
  double const light = (m2::DotProduct(outerNormal, kLightDirection) + 1.0) / 2.0;
  return static_cast<size_t>(std::lround(std::clamp(light, 0.0, 1.0) * (kWallShadesCount - 1)));
}

// Relative to the color of the style. A dark map has about the same color for the ground and the buildings, which
// fits flat outlines but hides a volume.
inline float GetRoofBrightness(bool isDarkMap)
{
  return isDarkMap ? 1.4f : 1.07f;
}

// Relative to the outline color of the style. A bright edge draws the volumes at night, a dark one in the daylight.
inline float GetRoofEdgeBrightness(bool isDarkMap)
{
  return isDarkMap ? 1.65f : 0.92f;
}

// Relative to the color of the style. The shader alone darkens a wall by 20% at most, and buildings lose their volume.
inline float GetWallBrightness(size_t shade, bool isDarkMap)
{
  float constexpr kDark = 0.70f;
  float constexpr kLight = 0.94f;
  return GetRoofBrightness(isDarkMap) * (kDark + (kLight - kDark) * static_cast<float>(shade) / (kWallShadesCount - 1));
}

// The sun is warm and the shadow is blue, as on a photo: two walls of the same grey look flat.
inline dp::Color GetWallColor(dp::Color const & color, size_t shade, bool isDarkMap)
{
  float constexpr kTint = 0.035f;
  float const warmth = kTint * (2.0f * static_cast<float>(shade) / (kWallShadesCount - 1) - 1.0f);
  float const brightness = GetWallBrightness(shade, isDarkMap);
  auto const channel = [](uint8_t value, float factor)
  { return static_cast<uint8_t>(std::min(255.0f, value * factor)); };
  return {channel(color.GetRed(), brightness * (1.0f + warmth)), channel(color.GetGreen(), brightness),
          channel(color.GetBlue(), brightness * (1.0f - warmth)), color.GetAlpha()};
}

// Opacity of the layer of buildings. Fainter around a route, to see the streets behind them. The colors of a dark map
// are so close to each other that faint buildings disappear.
inline float GetBuildingsOpacity(bool hasRoute, bool isDarkMap)
{
  if (isDarkMap)
    return hasRoute ? 0.8f : 0.85f;
  return hasRoute ? 0.75f : 0.88f;
}

// |growth| is the height of the buildings when the map comes closer, from 0 to 1.
inline float GetShadowsOpacity(float growth)
{
  float constexpr kFirstGrowth = 0.7f;
  return std::clamp((growth - kFirstGrowth) / (1.0f - kFirstGrowth), 0.0f, 1.0f);
}

// Shift of the shadow of a point at |height|, which is in the units of the result.
inline m2::PointD GetShadowShift(double height)
{
  // Shorter than a real one: a long shadow hides the street and joins the next building.
  double constexpr kLengthToHeight = 0.45;
  return kLightDirection * (-kLengthToHeight * height);
}
}  // namespace df
