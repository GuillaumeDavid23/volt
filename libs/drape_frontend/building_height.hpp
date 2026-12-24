#pragma once

#include <algorithm>

namespace df
{
enum class BuildingKind
{
  Regular,
  Garage,
  PlaceOfWorship
};

// Most buildings have neither a height nor a number of levels in OpenStreetMap, and drawing all of them at one level
// makes a flat city. This is a plausible height for the 3D view only: never show it to the user as a known height.
inline double EstimateBuildingHeightInMeters(BuildingKind kind, double footprintInSquareMeters)
{
  if (kind == BuildingKind::Garage)
    return 2.5;
  // From a chapel to a large church.
  if (kind == BuildingKind::PlaceOfWorship)
    return std::clamp(5.0 + footprintInSquareMeters / 60.0, 5.0, 18.0);

  if (footprintInSquareMeters < 25.0)
    return 2.5;  // Shed.
  if (footprintInSquareMeters < 60.0)
    return 4.0;
  if (footprintInSquareMeters < 250.0)
    return 6.5;  // House.
  if (footprintInSquareMeters < 1500.0)
    return 9.0;
  return 7.5;  // Warehouses and shops are wide but not high.
}
}  // namespace df
