#pragma once

#include "routing/routing_options.hpp"

#include "routing_common/vehicle_model.hpp"

#include <optional>
#include <string>
#include <string_view>

// VoltNav car routing preferences (see docs/volt/ROUTING_ENGINE_REVIEW.md).
//
// Everything here changes only EdgeEstimator::Purpose::Weight, the cost A* minimizes. The ETA
// (Purpose::ETA) and the distance stay physical. Every term is >= the upstream weight (factors >= 1,
// added costs >= 0), so the straight-line heuristic at the maximum speed stays a lower bound and the
// search stays admissible.
namespace routing::volt
{
enum class NavigationProfile : uint8_t
{
  // Upstream Organic Maps weights, unchanged. Reference for the benchmark.
  Fast,
  // Default VoltNav profile: structuring roads, few shortcuts, a little energy awareness.
  Intelligent,
  // Puts a high value on energy: slower, less aerodynamic speeds win when the time loss is small.
  Economic,
  // Strongest preference for big, paved roads and few turns.
  Comfort,
};

std::string_view ToString(NavigationProfile profile);
std::optional<NavigationProfile> NavigationProfileFromString(std::string_view name);
std::string DebugPrint(NavigationProfile profile);

/// All weights of a profile, in one place so they can be tuned and tested.
struct CarWeightProfile
{
  // Multipliers (>= 1) of the segment time, by road class.
  double m_residential = 1.0;
  double m_livingStreet = 1.0;
  double m_service = 1.0;
  double m_unclassified = 1.0;
  double m_track = 1.0;
  // highway=road: unknown class, usually badly mapped.
  double m_unknownRoad = 1.0;
  // Multiplier (>= 1) for tertiary and unclassified roads inside a city: through traffic is not their job.
  double m_minorInCity = 1.0;
  // Multiplier (>= 1) for unpaved / bad surface roads (RoutingOptions::Dirty).
  double m_unpaved = 1.0;

  // Added cost (>= 0 s) for each change of road with a direction change of 30 degrees or more.
  double m_turnCostS = 0.0;

  // Value of energy, in seconds of weight per kWh (0 = energy ignored). Energy comes from the
  // generic model below, never from the vehicle: it only ranks roads.
  double m_energyValueSPerKwh = 0.0;
};

CarWeightProfile const & GetCarWeightProfile(NavigationProfile profile);

/// Product of the class, city and surface multipliers for a road. Always >= 1.
double CalcCarWeightFactor(CarWeightProfile const & profile, std::optional<HighwayType> type, bool inCity,
                           RoutingOptions roadTypes);

/// Generic flat-road consumption of a small EV at a steady |speedKMpH|, in Wh per km:
/// constant losses (rolling, drivetrain, auxiliaries) + aerodynamic losses growing with v^2.
/// Calibrated on public e-208 / Zoe class figures (about 150 Wh/km at 90 km/h, 230 Wh/km at 130 km/h).
/// Used only to rank roads; the displayed consumption is computed by the app's vehicle model.
double GenericCarWhPerKm(double speedKMpH);

/// Added weight (>= 0 s) for the energy of |distanceM| driven at |etaSpeedMpS|.
double CalcCarEnergyCostS(CarWeightProfile const & profile, double distanceM, double etaSpeedMpS);

/// Settings key holding the profile name, read by IndexRouter for each car route.
inline std::string_view constexpr kNavigationProfileSetting = "VoltNavigationProfile";
NavigationProfile LoadNavigationProfileFromSettings();
void SaveNavigationProfileToSettings(NavigationProfile profile);
}  // namespace routing::volt
