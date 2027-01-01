#include "routing/volt_weighting.hpp"

#include "platform/settings.hpp"

#include "base/assert.hpp"

#include <algorithm>
#include <array>
#include <string>

namespace routing::volt
{
namespace
{
// Rationale for the values: docs/volt/ROUTING_ENGINE_REVIEW.md, section "Profils".
CarWeightProfile MakeIntelligent()
{
  CarWeightProfile p;
  p.m_residential = 1.3;
  p.m_livingStreet = 1.6;
  p.m_service = 1.3;
  p.m_unclassified = 1.15;
  p.m_track = 2.0;
  p.m_unknownRoad = 1.5;
  p.m_minorInCity = 1.1;
  p.m_unpaved = 1.5;
  p.m_turnCostS = 4.0;
  p.m_energyValueSPerKwh = 30.0;
  return p;
}

CarWeightProfile MakeEconomic()
{
  CarWeightProfile p = MakeIntelligent();
  p.m_energyValueSPerKwh = 90.0;
  return p;
}

CarWeightProfile MakeComfort()
{
  CarWeightProfile p;
  p.m_residential = 1.5;
  p.m_livingStreet = 2.0;
  p.m_service = 1.5;
  p.m_unclassified = 1.3;
  p.m_track = 3.0;
  p.m_unknownRoad = 2.0;
  p.m_minorInCity = 1.2;
  p.m_unpaved = 2.5;
  p.m_turnCostS = 8.0;
  p.m_energyValueSPerKwh = 30.0;
  return p;
}

bool IsValid(CarWeightProfile const & p)
{
  return p.m_residential >= 1.0 && p.m_livingStreet >= 1.0 && p.m_service >= 1.0 && p.m_unclassified >= 1.0 &&
         p.m_track >= 1.0 && p.m_unknownRoad >= 1.0 && p.m_minorInCity >= 1.0 && p.m_unpaved >= 1.0 &&
         p.m_turnCostS >= 0.0 && p.m_energyValueSPerKwh >= 0.0;
}

// Generic model constants, see GenericCarWhPerKm().
double constexpr kConstantWhPerKm = 80.0;
double constexpr kAeroWhPerKmAt100 = 90.0;

// Upstream behaviour until the profiles are validated on the road (Alpha 2 plan, A2-7).
NavigationProfile constexpr kDefaultProfile = NavigationProfile::Fast;
}  // namespace

std::string_view ToString(NavigationProfile profile)
{
  switch (profile)
  {
  case NavigationProfile::Fast: return "fast";
  case NavigationProfile::Intelligent: return "intelligent";
  case NavigationProfile::Economic: return "economic";
  case NavigationProfile::Comfort: return "comfort";
  }
  UNREACHABLE();
}

std::optional<NavigationProfile> NavigationProfileFromString(std::string_view name)
{
  for (auto const p : {NavigationProfile::Fast, NavigationProfile::Intelligent, NavigationProfile::Economic,
                       NavigationProfile::Comfort})
    if (ToString(p) == name)
      return p;
  return {};
}

std::string DebugPrint(NavigationProfile profile)
{
  return std::string(ToString(profile));
}

CarWeightProfile const & GetCarWeightProfile(NavigationProfile profile, bool avoidMinorRoads)
{
  static std::array<CarWeightProfile, 8> const kProfiles = []
  {
    std::array<CarWeightProfile, 8> profiles = {CarWeightProfile{}, MakeIntelligent(), MakeEconomic(), MakeComfort()};
    CarWeightProfile const comfort = MakeComfort();
    for (size_t i = 0; i < 4; ++i)
    {
      CarWeightProfile p = profiles[i];
      for (auto m : {&CarWeightProfile::m_residential, &CarWeightProfile::m_livingStreet, &CarWeightProfile::m_service,
                     &CarWeightProfile::m_unclassified, &CarWeightProfile::m_track, &CarWeightProfile::m_unknownRoad,
                     &CarWeightProfile::m_minorInCity, &CarWeightProfile::m_unpaved})
        p.*m = std::max(p.*m, comfort.*m);
      profiles[4 + i] = p;
    }
    for (auto const & p : profiles)
      CHECK(IsValid(p), ("A VoltNav weight below the upstream one breaks the A* heuristic"));
    return profiles;
  }();
  return kProfiles[static_cast<size_t>(profile) + (avoidMinorRoads ? 4 : 0)];
}

double CalcCarWeightFactor(CarWeightProfile const & profile, std::optional<HighwayType> type, bool inCity,
                           RoutingOptions roadTypes)
{
  double factor = 1.0;
  if (type)
  {
    switch (*type)
    {
    case HighwayType::HighwayResidential: factor = profile.m_residential; break;
    case HighwayType::HighwayLivingStreet: factor = profile.m_livingStreet; break;
    case HighwayType::HighwayService: factor = profile.m_service; break;
    case HighwayType::HighwayUnclassified: factor = profile.m_unclassified; break;
    case HighwayType::HighwayTrack: factor = profile.m_track; break;
    case HighwayType::HighwayRoad: factor = profile.m_unknownRoad; break;
    default: break;
    }

    if (inCity && (*type == HighwayType::HighwayTertiary || *type == HighwayType::HighwayUnclassified))
      factor *= profile.m_minorInCity;
  }

  if (roadTypes.Has(RoutingOptions::Road::Dirty))
    factor *= profile.m_unpaved;

  return factor;
}

double GenericCarWhPerKm(double speedKMpH)
{
  double const ratio = speedKMpH / 100.0;
  return kConstantWhPerKm + kAeroWhPerKmAt100 * ratio * ratio;
}

double CalcCarEnergyCostS(CarWeightProfile const & profile, double distanceM, double etaSpeedMpS)
{
  if (profile.m_energyValueSPerKwh == 0.0)
    return 0.0;
  double const kwh = GenericCarWhPerKm(etaSpeedMpS * 3.6) * distanceM / 1e6;
  return kwh * profile.m_energyValueSPerKwh;
}

NavigationProfile LoadNavigationProfileFromSettings()
{
  std::string name;
  if (settings::Get(kNavigationProfileSetting, name))
    if (auto const profile = NavigationProfileFromString(name))
      return *profile;
  return kDefaultProfile;
}

bool LoadAvoidMinorRoadsFromSettings()
{
  bool avoid = false;
  return settings::Get(kAvoidMinorRoadsSetting, avoid) && avoid;
}

void SaveNavigationProfileToSettings(NavigationProfile profile)
{
  settings::Set(kNavigationProfileSetting, std::string(ToString(profile)));
}
bool KeepSmootherRoute(DetourSummary const & reference, DetourSummary const & smoother)
{
  // What a gain is worth, in seconds of extra driving time. Tuned on the Amiens / Abbeville / Arras / Lille and
  // long-distance benches (docs/volt/reviews/ROUTING_NATURAL.md).
  double constexpr kSPerMinorKmAvoided = 90.0;
  double constexpr kSPerTurnAvoided = 5.0;
  double constexpr kSPerKwhSaved = 120.0;
  // Extra distance costs on its own (energy aside): wear, exposure, and a detour a driver notices.
  double constexpr kSPerExtraKm = 45.0;
  // And never more than a quarter of the reference distance, whatever the gain.
  double constexpr kMaxExtraDistanceShare = 0.25;
  // A turn back costs what the router charges for a U-turn (Purpose::Weight only, absent from the ETA): without
  // it a smoother route could bring back a U-turn the fast one avoided.
  double constexpr kSPerReversal = 120.0;
  if (smoother.m_distanceM > reference.m_distanceM * (1.0 + kMaxExtraDistanceShare))
    return false;

  double const cost =
      (smoother.m_etaS - reference.m_etaS) + kSPerExtraKm * (smoother.m_distanceM - reference.m_distanceM) / 1000.0 +
      kSPerReversal * (static_cast<double>(smoother.m_reversals) - static_cast<double>(reference.m_reversals));
  double const value = kSPerMinorKmAvoided * (reference.m_minorRoadsM - smoother.m_minorRoadsM) / 1000.0 +
                       kSPerTurnAvoided * (static_cast<double>(reference.m_turns) - smoother.m_turns) +
                       kSPerKwhSaved * (reference.m_energyKwh - smoother.m_energyKwh);
  return cost <= value;
}
}  // namespace routing::volt
