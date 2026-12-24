#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

enum MapStyle
{
  MapStyleDefaultLight = 0,
  MapStyleDefaultDark = 1,
  MapStyleMerged = 2,
  MapStyleVehicleLight = 3,
  MapStyleVehicleDark = 4,
  MapStyleOutdoorsLight = 5,
  MapStyleOutdoorsDark = 6,
  // Add new map style here

  // Specifies number of MapStyle enum values, must be last
  MapStyleCount
};

// Volt: colours of the map, independent of the style and of its light and dark appearances. All the themes share one
// set of drawing rules; a family file has the light and dark palettes of each theme (tools/unix/generate_drules.sh).
enum class MapTheme : uint8_t
{
  Clarte = 0,
  Graphite = 1,
  Nature = 2,
  // Must be last.
  Count
};

size_t constexpr kMapThemeCount = static_cast<size_t>(MapTheme::Count);

extern MapStyle const kDefaultMapStyle;
extern MapTheme const kDefaultMapTheme;

// The default theme for an unknown name.
extern MapTheme MapThemeFromSettings(std::string const & str);
extern std::string DebugPrint(MapTheme theme);

extern MapStyle MapStyleFromSettings(std::string const & str);
extern std::string MapStyleToString(MapStyle mapStyle);
extern std::string DebugPrint(MapStyle mapStyle);
extern bool MapStyleIsDark(MapStyle mapStyle);
extern bool MapStyleIsVehicle(MapStyle mapStyle);
extern MapStyle GetDarkMapStyleVariant(MapStyle mapStyle);
extern MapStyle GetLightMapStyleVariant(MapStyle mapStyle);
