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

/// |avoidMinorRoads|: the driver's « avoid small roads » setting; each road class, city and surface multiplier is the
/// larger of the profile's and the Comfort profile's. Off, the profile is unchanged.
CarWeightProfile const & GetCarWeightProfile(NavigationProfile profile, bool avoidMinorRoads = false);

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

/// What a car route costs and offers, for the detour bound of the smoother profiles.
struct DetourSummary
{
  double m_distanceM = 0.0;
  double m_etaS = 0.0;
  // Residential, unclassified, living street, service and track roads.
  double m_minorRoadsM = 0.0;
  // Generic model (GenericCarWhPerKm), only to compare two routes.
  double m_energyKwh = 0.0;
  size_t m_turns = 0;
  // Turning back (heading change over 160 degrees): a U-turn the router paid a penalty for, not in the ETA.
  size_t m_reversals = 0;
};

/// Detour bound of the Intelligent profile. The profile prefers bigger roads, but must not pay any price for
/// it: the smoother route is kept only if what it costs (extra time, extra distance) is covered by what it
/// gains (minor roads and turns avoided, energy saved). Otherwise the router keeps the |reference| route
/// built with the upstream weights.
bool KeepSmootherRoute(DetourSummary const & reference, DetourSummary const & smoother);

/// Settings key holding the profile name, read by IndexRouter for each car route.
inline std::string_view constexpr kNavigationProfileSetting = "VoltNavigationProfile";
NavigationProfile LoadNavigationProfileFromSettings();
void SaveNavigationProfileToSettings(NavigationProfile profile);
/// Written by the app's route options (2.11 of the 6.1 list); false when absent.
inline std::string_view constexpr kAvoidMinorRoadsSetting = "VoltAvoidMinorRoads";
bool LoadAvoidMinorRoadsFromSettings();
}  // namespace routing::volt
