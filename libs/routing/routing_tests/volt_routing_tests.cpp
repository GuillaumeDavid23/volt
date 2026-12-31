#include "testing/testing.hpp"

#include "geometry/distance_on_sphere.hpp"

#include "routing/route.hpp"
#include "routing/segmented_route.hpp"
#include "routing/volt_avoid.hpp"
#include "routing/volt_closures.hpp"
#include "routing/volt_route_choice.hpp"
#include "routing/volt_weighting.hpp"

#include "routing_common/num_mwm_id.hpp"

#include "platform/country_file.hpp"

#include "base/scope_guard.hpp"

#include <algorithm>
#include <optional>
#include <set>
#include <string>
#include <vector>

namespace volt_routing_tests
{
using namespace routing;
using namespace routing::volt;

RouteCandidate MakeRoute(double etaS, std::vector<uint32_t> const & features, double pieceM = 1000, double tollM = 0,
                         double minorM = 0)
{
  RouteCandidate r;
  r.m_etaS = etaS;
  r.m_tollM = tollM;
  r.m_minorRoadsM = minorM;
  for (auto const f : features)
    r.m_pieces.push_back({EdgeKey{1, f, 0}, pieceM});
  r.m_distanceM = pieceM * features.size();
  return r;
}

UNIT_TEST(Volt_PickedTollFreeVariant_TakesTollsOnlyWhenNoRouteWithout)
{
  // A stop on a toll motorway after the toll-free variant was picked: RouteNotFound on 4 bench trips of 4.
  TEST(RetryPickedVariantWithTolls(true /* routeNotFound */, true /* variantAvoidsTolls */, false), ());
  TEST(!RetryPickedVariantWithTolls(false, true, false), ());
  // Tolls avoided in the settings stay avoided; a variant with tolls has nothing to retry.
  TEST(!RetryPickedVariantWithTolls(true, true, true /* userAvoidsTolls */), ());
  TEST(!RetryPickedVariantWithTolls(true, false, false), ());
}

UNIT_TEST(Volt_Profiles_NeverBelowUpstreamWeight)
{
  for (auto const p : {NavigationProfile::Fast, NavigationProfile::Intelligent, NavigationProfile::Economic,
                       NavigationProfile::Comfort})
  {
    auto const & w = GetCarWeightProfile(p);
    for (auto const type : {HighwayType::HighwayMotorway, HighwayType::HighwayResidential, HighwayType::HighwayTrack,
                            HighwayType::HighwayTertiary, HighwayType::HighwayUnclassified})
    {
      for (bool const inCity : {false, true})
      {
        RoutingOptions dirty;
        dirty.Add(RoutingOptions::Road::Dirty);
        TEST_GREATER_OR_EQUAL(CalcCarWeightFactor(w, type, inCity, RoutingOptions()), 1.0, (p, type));
        TEST_GREATER_OR_EQUAL(CalcCarWeightFactor(w, type, inCity, dirty), 1.0, (p, type));
      }
    }
    TEST_GREATER_OR_EQUAL(CalcCarEnergyCostS(w, 1000, 30), 0.0, (p));
    TEST_GREATER_OR_EQUAL(w.m_turnCostS, 0.0, (p));
  }
}

UNIT_TEST(Volt_Profiles_FastIsUpstream)
{
  auto const & fast = GetCarWeightProfile(NavigationProfile::Fast);
  RoutingOptions dirty;
  dirty.Add(RoutingOptions::Road::Dirty);
  TEST_EQUAL(CalcCarWeightFactor(fast, HighwayType::HighwayResidential, true, dirty), 1.0, ());
  TEST_EQUAL(CalcCarEnergyCostS(fast, 1000, 30), 0.0, ());
  TEST_EQUAL(fast.m_turnCostS, 0.0, ());
}

UNIT_TEST(Volt_Profiles_AvoidMinorRoads)
{
  auto const & comfort = GetCarWeightProfile(NavigationProfile::Comfort);
  for (auto const p : {NavigationProfile::Fast, NavigationProfile::Intelligent, NavigationProfile::Economic,
                       NavigationProfile::Comfort})
  {
    auto const & own = GetCarWeightProfile(p);
    auto const & avoiding = GetCarWeightProfile(p, true /* avoidMinorRoads */);
    // Off: the very same weights.
    TEST_EQUAL(&GetCarWeightProfile(p, false), &own, (p));
    for (auto const type : {HighwayType::HighwayMotorway, HighwayType::HighwayPrimary, HighwayType::HighwayResidential,
                            HighwayType::HighwayService, HighwayType::HighwayTrack, HighwayType::HighwayUnclassified})
    {
      for (bool const inCity : {false, true})
      {
        double const factor = CalcCarWeightFactor(avoiding, type, inCity, RoutingOptions());
        // Comfort's multipliers are the largest of every profile, so the product is Comfort's.
        TEST_ALMOST_EQUAL_ABS(factor,
                              std::max(CalcCarWeightFactor(own, type, inCity, RoutingOptions()),
                                       CalcCarWeightFactor(comfort, type, inCity, RoutingOptions())),
                              1e-12, (p, type, inCity));
      }
    }
    // The rest of the profile is kept: turns and energy stay the driver's choice.
    TEST_EQUAL(avoiding.m_turnCostS, own.m_turnCostS, (p));
    TEST_EQUAL(avoiding.m_energyValueSPerKwh, own.m_energyValueSPerKwh, (p));
  }
}

UNIT_TEST(Volt_Profiles_StructuringRoadsUntouched)
{
  // Anti-shortcut factors must not touch primary/secondary roads: rural destinations stay reachable
  // through them at their normal cost.
  auto const & w = GetCarWeightProfile(NavigationProfile::Intelligent);
  for (auto const type : {HighwayType::HighwayMotorway, HighwayType::HighwayTrunk, HighwayType::HighwayPrimary,
                          HighwayType::HighwaySecondary})
  {
    TEST_EQUAL(CalcCarWeightFactor(w, type, false, RoutingOptions()), 1.0, (type));
    TEST_EQUAL(CalcCarWeightFactor(w, type, true, RoutingOptions()), 1.0, (type));
  }
  TEST_GREATER(CalcCarWeightFactor(w, HighwayType::HighwayResidential, true, RoutingOptions()), 1.0, ());
  TEST_GREATER(CalcCarWeightFactor(w, HighwayType::HighwayTertiary, true, RoutingOptions()),
               CalcCarWeightFactor(w, HighwayType::HighwayTertiary, false, RoutingOptions()), ());
}

UNIT_TEST(Volt_GenericConsumption)
{
  // About 150 Wh/km at 90 km/h and 230 Wh/km at 130 km/h, increasing with speed.
  TEST_ALMOST_EQUAL_ABS(GenericCarWhPerKm(90), 152.9, 0.1, ());
  TEST_ALMOST_EQUAL_ABS(GenericCarWhPerKm(130), 232.1, 0.1, ());
  TEST_LESS(GenericCarWhPerKm(50), GenericCarWhPerKm(90), ());
  // Economic values energy more than Intelligent.
  TEST_GREATER(CalcCarEnergyCostS(GetCarWeightProfile(NavigationProfile::Economic), 1000, 36),
               CalcCarEnergyCostS(GetCarWeightProfile(NavigationProfile::Intelligent), 1000, 36), ());
}

UNIT_TEST(Volt_ProfileNames)
{
  for (auto const p : {NavigationProfile::Fast, NavigationProfile::Intelligent, NavigationProfile::Economic,
                       NavigationProfile::Comfort})
    TEST_EQUAL(NavigationProfileFromString(ToString(p)), std::optional(p), ());
  TEST(!NavigationProfileFromString("waze"), ());
}

UNIT_TEST(Volt_Overlap)
{
  auto const a = MakeRoute(100, {1, 2, 3, 4});
  auto const b = MakeRoute(100, {1, 2, 5, 6});
  auto const c = MakeRoute(100, {7, 8});
  auto const d = MakeRoute(100, {1, 2});
  TEST_ALMOST_EQUAL_ABS(CalcOverlap(a, a), 1.0, 1e-9, ());
  TEST_ALMOST_EQUAL_ABS(CalcOverlap(a, b), 0.5, 1e-9, ());
  TEST_ALMOST_EQUAL_ABS(CalcOverlap(a, c), 0.0, 1e-9, ());
  // Contained route: measured on the shorter one.
  TEST_ALMOST_EQUAL_ABS(CalcOverlap(a, d), 1.0, 1e-9, ());
  TEST_ALMOST_EQUAL_ABS(CalcOverlap(a, RouteCandidate{}), 0.0, 1e-9, ());
}

UNIT_TEST(Volt_Choice_ThreeRoutes)
{
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2, 3, 4}), MakeRoute(3800, {1, 5, 6, 7})};
  std::vector<RouteCandidate> const tollAllowed = {MakeRoute(3000, {10, 11, 12, 4}, 1000, 2000)};
  auto const chosen = ChooseRoutes(tollFree, tollAllowed);
  TEST_EQUAL(chosen.size(), 3, ());
  TEST_EQUAL(chosen[0].m_reason, ChoiceReason::BestWithoutToll, ());
  TEST_EQUAL(chosen[1].m_reason, ChoiceReason::DifferentWithoutToll, ());
  TEST_EQUAL(chosen[2].m_reason, ChoiceReason::TollFaster, ());
  TEST(chosen[2].m_fromTollAllowed, ());
}

UNIT_TEST(Volt_Choice_NoFakeAlternative)
{
  // 4 of 5 pieces shared: too similar.
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2, 3, 4, 5}), MakeRoute(3610, {1, 2, 3, 4, 9})};
  TEST_EQUAL(ChooseRoutes(tollFree, {}).size(), 1, ());
}

UNIT_TEST(Volt_Choice_SlowAlternativeDropped)
{
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2}), MakeRoute(3600 * 1.3, {3, 4})};
  TEST_EQUAL(ChooseRoutes(tollFree, {}).size(), 1, ());
}

UNIT_TEST(Volt_Choice_LongExtraTimeDropped)
{
  // 3 h trip: +20 min is within 1.25x but too much for a second proposal; +10 min is kept.
  std::vector<RouteCandidate> tollFree = {MakeRoute(3 * 3600, {1, 2}), MakeRoute(3 * 3600 + 20 * 60, {3, 4})};
  TEST_EQUAL(ChooseRoutes(tollFree, {}).size(), 1, ());
  tollFree[1] = MakeRoute(3 * 3600 + 10 * 60, {3, 4});
  TEST_EQUAL(ChooseRoutes(tollFree, {}).size(), 2, ());
}

UNIT_TEST(Volt_Choice_TollNotWorthIt)
{
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2, 3, 4})};
  // 2 minutes saved: below the 5 minutes threshold, and no comfort gain.
  std::vector<RouteCandidate> const tollAllowed = {MakeRoute(3480, {10, 11, 12, 13}, 1000, 2000)};
  TEST_EQUAL(ChooseRoutes(tollFree, tollAllowed).size(), 1, ());
}

UNIT_TEST(Volt_Choice_TollMoreComfortable)
{
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2, 3, 4}, 10000, 0, 12000)};
  std::vector<RouteCandidate> const tollAllowed = {MakeRoute(3650, {10, 11, 12, 13}, 10000, 20000, 1000)};
  auto const chosen = ChooseRoutes(tollFree, tollAllowed);
  TEST_EQUAL(chosen.size(), 2, ());
  TEST_EQUAL(chosen[1].m_reason, ChoiceReason::TollMoreComfortable, ());
}

UNIT_TEST(Volt_Choice_TollFreeRouteFoundWithTollsAllowed)
{
  // The toll-allowed search found a route without toll: it is not a toll option.
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2})};
  std::vector<RouteCandidate> const tollAllowed = {MakeRoute(3000, {3, 4})};
  TEST_EQUAL(ChooseRoutes(tollFree, tollAllowed).size(), 1, ());
}

UNIT_TEST(Volt_Choice_StrictTollExclusion)
{
  // Strict exclusion: the caller passes no toll-allowed route, nothing with a toll comes out.
  std::vector<RouteCandidate> const tollFree = {MakeRoute(3600, {1, 2})};
  auto const chosen = ChooseRoutes(tollFree, {});
  TEST_EQUAL(chosen.size(), 1, ());
  TEST(!chosen[0].m_fromTollAllowed, ());
}

UNIT_TEST(Volt_Choice_OnlyTollRouteExists)
{
  std::vector<RouteCandidate> const tollAllowed = {MakeRoute(3000, {3, 4}, 1000, 1000)};
  auto const chosen = ChooseRoutes({}, tollAllowed);
  TEST_EQUAL(chosen.size(), 1, ());
  TEST_EQUAL(chosen[0].m_reason, ChoiceReason::BestWithToll, ());
}

UNIT_TEST(Volt_Switch_Hysteresis)
{
  SwitchInput in;
  in.m_currentRemainingS = 7200;
  // 1 minute saved on two hours: keep.
  in.m_candidateRemainingS = 7140;
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::Keep, ());
  // 6 minutes saved: above 3 minutes but below 8 % of the remaining time (9.6 min), keep.
  in.m_candidateRemainingS = 6840;
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::Keep, ());
  // 12 minutes saved: propose.
  in.m_candidateRemainingS = 6480;
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::Propose, ());
  // Same gain, but it costs 10 % more energy: needs twice the gain (19.2 min).
  in.m_currentRemainingKwh = 10.0;
  in.m_candidateRemainingKwh = 11.0;
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::Keep, ());
  // Unknown energy is not guessed: the rule is off.
  in.m_candidateRemainingKwh.reset();
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::Propose, ());
  // Just proposed: wait.
  in.m_sinceLastProposalS = 60;
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::Keep, ());
  // A confirmed closure overrides everything.
  in.m_confirmedClosureOnCurrent = true;
  in.m_candidateRemainingS = 8000;
  TEST_EQUAL(DecideSwitch(in), SwitchDecision::SwitchNow, ());
}
// Amiens cathedral, about 1.1 km from the station.
ms::LatLon const kCathedral(49.8944, 2.3022);
ms::LatLon const kStation(49.8906, 2.3078);
ms::LatLon const kLongueau(49.8726, 2.3573);

UNIT_TEST(Volt_Avoid_Circle)
{
  auto const area = AvoidArea::Circle(kCathedral, 1000.0, AvoidMode::Strict);
  TEST(area.IsValid(), ());
  TEST(area.Contains(kCathedral), ());
  TEST_GREATER(ms::DistanceOnEarth(kCathedral, kStation), 500.0, ());
  TEST(area.Contains(kStation), (ms::DistanceOnEarth(kCathedral, kStation)));
  TEST(!area.Contains(kLongueau), ());
  TEST(!AvoidArea::Circle(kCathedral, 0.0, AvoidMode::Strict).IsValid(), ());
}

UNIT_TEST(Volt_Avoid_Polygon)
{
  // Concave "L": the notch must stay outside.
  auto const area =
      AvoidArea::Polygon({{0.0, 0.0}, {0.0, 2.0}, {1.0, 2.0}, {1.0, 1.0}, {2.0, 1.0}, {2.0, 0.0}}, AvoidMode::Prefer);
  TEST(area.IsValid(), ());
  TEST(area.Contains({0.5, 0.5}), ());
  TEST(area.Contains({0.5, 1.5}), ());
  TEST(area.Contains({1.5, 0.5}), ());
  TEST(!area.Contains({1.5, 1.5}), ("notch"));
  TEST(!area.Contains({3.0, 0.5}), ());
  TEST(!AvoidArea::Polygon({{0.0, 0.0}, {1.0, 1.0}}, AvoidMode::Prefer).IsValid(), ());
}

UNIT_TEST(Volt_Avoid_Factor)
{
  AvoidAreas const none;
  TEST_EQUAL(none.CalcFactor(kCathedral, kStation), 1.0, ("no area: upstream weight"));

  AvoidAreas const areas(
      {AvoidArea::Circle(kCathedral, 300.0, AvoidMode::Prefer), AvoidArea::Circle(kStation, 300.0, AvoidMode::Strict)});
  TEST_EQUAL(areas.CalcFactor(kLongueau, kLongueau), 1.0, ());
  TEST_EQUAL(areas.CalcFactor(kCathedral, kCathedral), kPreferAvoidFactor, ());
  // One end inside is enough, and the strictest area wins.
  TEST_EQUAL(areas.CalcFactor(kLongueau, kStation), kStrictAvoidFactor, ());
  TEST_EQUAL(areas.CalcFactor(kCathedral, kStation), kStrictAvoidFactor, ());
  // A segment crossing a small area with both ends outside is caught by its middle.
  ms::LatLon const west(49.8944, 2.2972), east(49.8944, 2.3072);
  TEST_EQUAL(areas.CalcFactor(west, east), kPreferAvoidFactor, ());
  TEST_GREATER_OR_EQUAL(kPreferAvoidFactor, 1.0, ("factors >= 1 keep A* admissible"));
  TEST_EQUAL(areas.FindArea(kStation), std::optional<size_t>(1), ());
  TEST(!areas.FindArea(kLongueau), ());
}

UNIT_TEST(Volt_Avoid_LongSegmentThroughSmallArea)
{
  // A 100 m circle on a straight road whose nodes are 1.4 km apart: ends and middle are all outside.
  ms::LatLon const west(49.8944, 2.2850), east(49.8944, 2.3045);
  AvoidAreas const circle({AvoidArea::Circle(kCathedral, 100.0, AvoidMode::Strict)});
  TEST_EQUAL(circle.CalcFactor(west, east), kStrictAvoidFactor, ());
  TEST_EQUAL(circle.CalcFactor(east, west), kStrictAvoidFactor, ());
  // Same road 300 m to the north: passes by.
  TEST_EQUAL(circle.CalcFactor({49.8971, 2.2850}, {49.8971, 2.3045}), 1.0, ());

  // A thin polygon across the road (a closed bridge), away from both ends and the middle.
  AvoidAreas const bridge({AvoidArea::Polygon({{49.890, 2.2990}, {49.899, 2.2990}, {49.899, 2.2995}, {49.890, 2.2995}},
                                              AvoidMode::Prefer)});
  TEST_EQUAL(bridge.CalcFactor(west, east), kPreferAvoidFactor, ());
  TEST_EQUAL(bridge.CalcFactor({49.900, 2.2850}, {49.900, 2.3045}), 1.0, ());
}

UNIT_TEST(Volt_Avoid_RouteAreas)
{
  // No area: nothing changes the route.
  TEST(RouteAvoidAreas({}, {}, {kStation}).IsEmpty(), ());
  // The driver's areas join the caller's, relaxed where a checkpoint is.
  auto const areas = RouteAvoidAreas({AvoidArea::Circle(kLongueau, 300.0, AvoidMode::Strict)},
                                     {AvoidArea::Circle(kCathedral, 300.0, AvoidMode::Strict)}, {kCathedral});
  TEST_EQUAL(areas.Get().size(), 2, ());
  TEST_EQUAL(areas.Get()[0].GetMode(), AvoidMode::Strict, ());
  TEST_EQUAL(areas.Get()[1].GetMode(), AvoidMode::Prefer, ("finish inside"));
}

UNIT_TEST(Volt_Avoid_RelaxedForCheckpoints)
{
  AvoidAreas const areas({AvoidArea::Circle(kCathedral, 300.0, AvoidMode::Strict),
                          AvoidArea::Circle(kLongueau, 300.0, AvoidMode::Strict)});
  auto const relaxed = areas.RelaxedFor({kStation, kCathedral});
  TEST_EQUAL(relaxed.Get()[0].GetMode(), AvoidMode::Prefer, ("finish inside"));
  TEST_EQUAL(relaxed.Get()[1].GetMode(), AvoidMode::Strict, ());
  TEST(areas.RelaxedFor({kStation}) == areas, ());
  TEST(relaxed != areas, ());

  // A ready-made area is dropped for a journey that starts, stops or ends inside it, kept for one passing by.
  AvoidAreas const preset({AvoidArea::Circle(kCathedral, 300.0, AvoidMode::Prefer).WithSkipWhenInside(true)});
  TEST(preset.RelaxedFor({kStation, kCathedral}).IsEmpty(), ());
  TEST(preset.RelaxedFor({kStation, kLongueau}) == preset, ());
}
UNIT_TEST(Volt_Avoid_ParseFile)
{
  std::string_view constexpr json = R"({"version": 1, "future": true, "areas": [
    {"id": "a", "name": "Amiens", "mode": "strict", "circle": {"lat": 49.8941, "lon": 2.2958, "radiusM": 3000}},
    {"id": "b", "mode": "prefer", "polygon": [[50.45, 2.78], [50.45, 2.88], [50.40, 2.88], [50.40, 2.78]]},
    {"id": "c", "enabled": false, "circle": {"lat": 50.0, "lon": 2.0, "radiusM": 100}},
    {"id": "d", "expiresAtMs": 1000, "circle": {"lat": 50.0, "lon": 2.0, "radiusM": 100}},
    {"id": "e", "circle": {"lat": 50.0, "lon": 2.0, "radiusM": 0}},
    {"id": "f", "expiresAtMs": 5000, "circle": {"lat": 50.0, "lon": 2.0, "radiusM": 100}}
  ]})";
  auto const areas = ParseAvoidAreasJson(json, 2000 /* nowMs */);
  TEST_EQUAL(areas.size(), 3, ("disabled, expired and invalid areas are skipped"));
  TEST_EQUAL(areas[0].GetMode(), AvoidMode::Strict, ());
  TEST(areas[0].Contains({49.8941, 2.2958}), ());
  TEST_EQUAL(areas[1].GetMode(), AvoidMode::Prefer, ());
  TEST(areas[1].Contains({50.42, 2.80}), ());
  TEST(ParseAvoidAreasJson("not json", 0).empty(), ());
  TEST(ParseAvoidAreasJson("", 0).empty(), ());

  // Exactly what the app writes (AvoidAreasFileTest.writesTheFormatTheRouterReads).
  std::string_view constexpr fromApp =
      R"({"version":1,"areas":[{"id":"k","name":"Centre \"A\"","enabled":true,"mode":"prefer",)"
      R"("expiresAtMs":1800000000000,"circle":{"lat":49.894,"lon":2.2957,"radiusM":1500}}]})";
  auto const appAreas = ParseAvoidAreasJson(fromApp, 1700000000000);
  TEST_EQUAL(appAreas.size(), 1, ());
  TEST_EQUAL(appAreas[0].GetMode(), AvoidMode::Prefer, ());
  TEST(appAreas[0].Contains({49.894, 2.2957}), ());
  TEST(!appAreas[0].SkipsWhenInside(), ());

  // A ready-made area (AvoidPresetsTest.presetsAreWrittenSkippingWhenInside).
  std::string_view constexpr preset =
      R"({"version":1,"areas":[{"id":"preset:paris:0","name":"Paris","enabled":true,"mode":"prefer",)"
      R"("skipWhenInside":true,"circle":{"lat":48.8566,"lon":2.3522,"radiusM":12000}}]})";
  auto const presetAreas = ParseAvoidAreasJson(preset, 0);
  TEST_EQUAL(presetAreas.size(), 1, ());
  TEST(presetAreas[0].SkipsWhenInside(), ());
}
UNIT_TEST(Volt_DetourBound)
{
  using routing::volt::DetourSummary;
  using routing::volt::KeepSmootherRoute;
  DetourSummary const reference{4000.0 /* m */, 420.0 /* s */, 1500.0 /* minor m */, 0.60 /* kWh */, 12};

  // Same route: kept.
  TEST(KeepSmootherRoute(reference, reference), ());
  // 1 km of residential streets avoided for 20 s and 200 m more: worth it.
  TEST(KeepSmootherRoute(reference, {4200.0, 440.0, 500.0, 0.62, 10}), ());
  // A ring road 2.4 km longer for 10 s, nothing avoided, more energy: not worth it (Abbeville-02).
  TEST(!KeepSmootherRoute(reference, {6400.0, 430.0, 1500.0, 1.0, 12}), ());
  // 300 m of residential street avoided for 2 minutes more: not worth it.
  TEST(!KeepSmootherRoute(reference, {4300.0, 540.0, 1200.0, 0.62, 12}), ());
  // A ring road 3 km longer, same time, avoiding 1.2 km of streets but using 70 % more energy (Abbeville-23).
  TEST(!KeepSmootherRoute({6620.0, 685.0, 1251.0, 0.62, 21}, {9582.0, 688.0, 9.0, 1.04, 16}), ());
  // Faster, shorter and calmer: always kept.
  TEST(KeepSmootherRoute(reference, {3900.0, 400.0, 1000.0, 0.58, 10}), ());
  // 600 m of streets avoided and 36 s faster, but through a U-turn the fast route avoided (Beauvais, validation
  // set of 19/12): the U-turn costs what the router charges for it, so the smoother route is not kept.
  DetourSummary const fast{5191.0, 500.0, 785.0, 0.70, 14, 0};
  TEST(!KeepSmootherRoute(fast, {5389.0, 464.0, 182.0, 0.74, 14, 1}), ());
  TEST(KeepSmootherRoute(fast, {5389.0, 464.0, 182.0, 0.74, 14, 0}), ());
}
UNIT_TEST(VoltClosures_FileRoundTrip)
{
  ClosuresFile file;
  file.m_producedS = 1000;
  file.m_validUntilS = 2800;
  file.m_segments = {{"bf:1", "A13", "France_Ile-de-France_Paris", 261223, 42, 3, true},
                     {"bf:1", "A13", "France_Ile-de-France_Paris", 261223, 42, 4, false}};
  auto const parsed = ParseClosures(FormatClosures(file));
  TEST(parsed, ());
  TEST_EQUAL(parsed->m_producedS, 1000, ());
  TEST_EQUAL(parsed->m_validUntilS, 2800, ());
  TEST(parsed->m_segments == file.m_segments, ());
}

UNIT_TEST(VoltClosures_RejectsOtherFormatsAndSkipsBadLines)
{
  TEST(!ParseClosures(""), ());
  TEST(!ParseClosures("#volt-traffic-1\tvalid_until_s=5\n"), ());
  TEST(!ParseClosures("#volt-closures-1\tproduced_s=1\n"), ("no validity"));
  std::string const columns = "event_id\troad\tmwm\tversion\tfeature\tsegment\tforward\n";
  auto const parsed = ParseClosures("#volt-closures-1\tvalid_until_s=5\n" + columns +
                                    "e\tA1\tm\t1\t2\t3\t1\n"
                                    "e\tA1\tm\tx\t2\t3\t1\n"
                                    "e\tA1\tm\t1\t2\t3\t2\n"
                                    "\tA1\tm\t1\t2\t3\t1\n"
                                    "e\tA1\tm\t1\t2\n");
  TEST(parsed, ());
  TEST_EQUAL(parsed->m_segments.size(), 1, ());
}

UNIT_TEST(VoltClosures_OnlyTheMapVersionRoutedOn)
{
  NumMwmIds ids;
  ids.RegisterFile(platform::CountryFile("A"));
  ids.RegisterFile(platform::CountryFile("B"));
  auto const a = ids.GetId(platform::CountryFile("A"));
  auto const b = ids.GetId(platform::CountryFile("B"));
  std::vector<ClosedSegment> const closed = {{"e1", "A1", "A", 7, 10, 0, true},
                                             {"e1", "A1", "A", 7, 10, 1, true},
                                             {"e2", "N2", "B", 6, 20, 0, false},  // matched on an older map
                                             {"e3", "N3", "C", 7, 30, 0, true}};  // map not known
  Closures const closures(closed, ids, [](NumMwmId) { return std::optional<int64_t>(7); });
  TEST_EQUAL(closures.GetSize(), 2, ());
  TEST(closures.IsClosed(Segment(a, 10, 1, true)), ());
  TEST(!closures.IsClosed(Segment(a, 10, 1, false)), ("the other way is open"));
  TEST(!closures.IsClosed(Segment(b, 20, 0, false)), ());
  std::vector<Segment> const path = {Segment(kFakeNumMwmId, 10, 0, true), Segment(a, 9, 0, true),
                                     Segment(a, 10, 0, true)};
  TEST_EQUAL(closures.ClosuresOn(path), std::set<std::string>{"e1"}, ());
  TEST(Closures().ClosuresOn(path).empty(), ());
}

UNIT_TEST(VoltFacts_AnAdjustedRouteKeepsThem)
{
  Route built;
  built.SetVoltArrival({.m_shiftM = 180.0, .m_closedNow = true});
  built.SetVoltAvoidedClosures({"e1"});
  SegmentedRoute last({0, 0}, {1, 1}, {});
  last.SaveVoltFacts(built);

  // Built from the previous one after the driver left the road for a moment.
  Route adjusted;
  TEST(!adjusted.GetVoltArrival().IsMoved(), ());
  last.RestoreVoltFacts(adjusted);
  TEST(adjusted.GetVoltArrival().m_closedNow, ());
  TEST_EQUAL(adjusted.GetVoltArrival().m_shiftM, 180.0, ());
  TEST_EQUAL(adjusted.GetVoltAvoidedClosures(), std::vector<std::string>{"e1"}, ());
}

UNIT_TEST(VoltRouteChoice_LongTripsLookForTheTollFreeRouteWhenAsked)
{
  using enum volt::AlternativesBudget;
  SCOPE_GUARD(restore, [] { volt::SetLongTripAlternatives(false); });
  TEST_EQUAL(volt::GetAlternativesBudget(200'000, true), All, ());
  TEST_EQUAL(volt::GetAlternativesBudget(390'000, true), None, ("as in Organic Maps by default"));
  volt::SetLongTripAlternatives(true);
  TEST_EQUAL(volt::GetAlternativesBudget(200'000, false), All, ());
  TEST_EQUAL(volt::GetAlternativesBudget(390'000, true), TollFreeOnly, ());
  TEST_EQUAL(volt::GetAlternativesBudget(390'000, false), None, ("no toll to save"));
  TEST_EQUAL(volt::GetAlternativesBudget(660'000, true), TollFreeOnly, ("Paris to Marseille"));
  TEST_EQUAL(volt::GetAlternativesBudget(850'000, true), None, ("too long for a phone"));
}

UNIT_TEST(Volt_Destination_SemicolonsBecomeCommas)
{
  TEST_EQUAL(FormatVoltDestination("Camon;Rivery; Daours ;Corbie"), "Camon, Rivery, Daours, Corbie", ());
  TEST_EQUAL(FormatVoltDestination("Amiens"), "Amiens", ());
  TEST_EQUAL(FormatVoltDestination("Lille;;"), "Lille", ());
  TEST_EQUAL(FormatVoltDestination(""), "", ());
}
}  // namespace volt_routing_tests
