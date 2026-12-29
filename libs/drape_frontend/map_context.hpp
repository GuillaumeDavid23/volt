#pragma once

#include "indexer/feature_decl.hpp"

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace feature
{
class TypesHolder;
}

namespace df
{
enum class VehicleEnergy : uint8_t
{
  Unknown,
  Electric,
  Thermal,
  Hybrid  // Plug-in hybrids use both chargers and fuel stations.
};

// The road under the vehicle, which tells how much of the surroundings the driver can use.
enum class RoadContext : uint8_t
{
  City = 0,
  Country,
  Fast  // A motorway or a sustained high speed: nobody reads a small label there.
};

// Volt: what the map is used for right now. It only selects what is drawn: the search and the place page see
// everything. Each change makes the engine read the visible tiles again, so it must not follow a noisy value directly.
struct MapContext
{
  bool operator==(MapContext const & rhs) const;

  bool ShowsHouseNumber(FeatureID const & id) const;

  bool m_isNavigating = false;
  RoadContext m_road = RoadContext::City;
  bool m_isNearDestination = false;
  VehicleEnergy m_energy = VehicleEnergy::Unknown;
  // Volt: the app draws the car chargers from its own data, so those of the map would be drawn twice.
  bool m_appDrawsChargers = false;
  // Sorted buildings and address points of the destination street, null when the destination is not a precise address.
  std::shared_ptr<std::vector<FeatureID> const> m_houseNumbers;
};

std::string DebugPrint(RoadContext road);
std::string DebugPrint(MapContext const & context);

// Icon and caption of a point or an area,
// where |type| is the one that gives them.
bool IsLabelHidden(MapContext const & context, uint32_t type);
// Whole line with its name.
bool IsLineHidden(MapContext const & context, feature::TypesHolder const & types);
}  // namespace df
