#include "testing/testing.hpp"

#include "routing/route.hpp"
#include "routing/routing_options.hpp"
#include "routing/segment.hpp"
#include "routing/volt_eta.hpp"

#include "routing_common/maxspeed_conversion.hpp"

#include "platform/measurement_utils.hpp"

#include <vector>

namespace volt_eta_tests
{
using namespace routing;

time_t constexpr kTime = 1798416000;  // Any time: none of these limits is conditional.

// A real segment of |lengthM| driven in |timeS| on a road of |types| with the limit |limitKmPH| (0 = none).
void Add(std::vector<RouteSegment> & segments, double lengthM, double timeS, RoutingOptions::RoadType types,
         MaxspeedType limitKmPH)
{
  double distM = segments.empty() ? 0.0 : segments.back().GetDistFromBeginningMeters();
  double t = segments.empty() ? 0.0 : segments.back().GetTimeFromBeginningSec();
  RouteSegment s(Segment(1 /* mwm */, 7 /* feature */, static_cast<uint32_t>(segments.size()), true /* forward */),
                 turns::TurnItem(), geometry::PointWithAltitude(), RouteSegment::RoadNameInfo());
  s.SetDistancesAndTime(distM + lengthM, distM + lengthM, t + timeS);
  s.SetRoadTypes(RoutingOptions(types));
  if (limitKmPH != 0)
    s.SetSpeedLimit(Maxspeed(measurement_utils::Units::Metric, limitKmPH, kInvalidSpeed));
  segments.push_back(std::move(s));
}

double SpeedKmPH(double lengthM, double timeS)
{
  return lengthM / timeS * 3.6;
}

UNIT_TEST(VoltEta_MotorwayAtTheMeasuredSpeed)
{
  auto constexpr kMotorway = RoutingOptions::Road::Motorway | RoutingOptions::Road::Toll;
  std::vector<RouteSegment> segs;
  // 130 road modelled at 121 km/h (limit x 0.93), 110 road at 102 km/h.
  Add(segs, 10000, 10000 / (130 * 0.93 / 3.6), kMotorway, 130);
  Add(segs, 5000, 5000 / (110 * 0.93 / 3.6), kMotorway, 110);
  volt::ApplyMeasuredMotorwaySpeeds(segs, kTime);

  TEST_ALMOST_EQUAL_ABS(SpeedKmPH(10000, segs[0].GetTimeFromBeginningSec()), 114.3, 1e-6, ());
  double const dt = segs[1].GetTimeFromBeginningSec() - segs[0].GetTimeFromBeginningSec();
  TEST_ALMOST_EQUAL_ABS(SpeedKmPH(5000, dt), 99.2, 1e-6, ());
  // The energy profile gets the cruise times back.
  TEST_ALMOST_EQUAL_ABS(segs[1].GetTimeFromBeginningSec() - segs[1].GetVoltEtaExtraSec(),
                        10000 / (130 * 0.93 / 3.6) + 5000 / (110 * 0.93 / 3.6), 1e-6, ());
}

UNIT_TEST(VoltEta_OtherSegmentsUnchanged)
{
  auto constexpr kMotorway = RoutingOptions::Road::Motorway;
  std::vector<RouteSegment> segs;
  Add(segs, 1000, 60, RoutingOptions::Road::Usual, 130);  // Not a motorway (a 2x2 trunk road has its own model).
  Add(segs, 1000, 40, kMotorway, 0);                      // No limit: nothing measured.
  Add(segs, 1000, 40, kMotorway, 90);                     // No measure for this limit.
  Add(segs, 1000, 60, kMotorway, 130);                    // Already slower (traffic, link): kept.
  std::vector<double> before;
  for (auto const & s : segs)
    before.push_back(s.GetTimeFromBeginningSec());

  volt::ApplyMeasuredMotorwaySpeeds(segs, kTime);
  for (size_t i = 0; i < segs.size(); ++i)
  {
    TEST_EQUAL(segs[i].GetTimeFromBeginningSec(), before[i], (i));
    TEST_EQUAL(segs[i].GetVoltEtaExtraSec(), 0.0, (i));
  }
}

UNIT_TEST(VoltEta_ExtraCarriesToTheFollowingSegments)
{
  std::vector<RouteSegment> segs;
  Add(segs, 12100, 360, RoutingOptions::Road::Motorway, 130);  // 121 km/h -> 381.1 s at 114.3.
  Add(segs, 500, 60, RoutingOptions::Road::Usual, 50);
  volt::ApplyMeasuredMotorwaySpeeds(segs, kTime);

  double const extra = 12100 / (114.3 / 3.6) - 360;
  TEST_ALMOST_EQUAL_ABS(segs[0].GetVoltEtaExtraSec(), extra, 1e-6, ());
  TEST_ALMOST_EQUAL_ABS(segs[1].GetTimeFromBeginningSec(), 420 + extra, 1e-6, ());
  TEST_ALMOST_EQUAL_ABS(segs[1].GetVoltEtaExtraSec(), extra, 1e-6, ());
}

UNIT_TEST(VoltEta_TollPlazaAtEachEntryAndExit)
{
  auto constexpr kToll = RoutingOptions::Road::Motorway | RoutingOptions::Road::Toll;
  std::vector<RouteSegment> segs;
  Add(segs, 2000, 120, RoutingOptions::Road::Usual, 50);
  Add(segs, 30000, 1000, kToll, 0);                            // Entry plaza (index 1).
  Add(segs, 400, 20, kToll & ~RoutingOptions::Road::Toll, 0);  // A short gap in the tag: no plaza.
  Add(segs, 20000, 700, kToll, 0);
  Add(segs, 3000, 180, RoutingOptions::Road::Usual, 50);  // Exit plaza (index 4).
  TEST_EQUAL(volt::TollPlazaPassages(segs), std::vector<size_t>({1, 4}), ());

  volt::ApplyMeasuredMotorwaySpeeds(segs, kTime);
  TEST_EQUAL(segs[0].GetVoltEtaExtraSec(), 0.0, ());
  TEST_EQUAL(segs[1].GetVoltEtaExtraSec(), volt::kTollPlazaS, ());
  TEST_EQUAL(segs[4].GetVoltEtaExtraSec(), 2 * volt::kTollPlazaS, ());
  TEST_ALMOST_EQUAL_ABS(segs[4].GetTimeFromBeginningSec(), 2020 + 2 * volt::kTollPlazaS, 1e-6, ());
}

UNIT_TEST(VoltEta_NoTollPlazaAtTheStartOrTheFinish)
{
  auto constexpr kToll = RoutingOptions::Road::Motorway | RoutingOptions::Road::Toll;
  std::vector<RouteSegment> segs;
  Add(segs, 10000, 300, kToll, 0);  // The route starts on the motorway, past its plaza.
  Add(segs, 2000, 120, RoutingOptions::Road::Usual, 50);
  Add(segs, 1500, 90, RoutingOptions::Road::Usual, 50);  // A gap of more than 1 km: the plaza after is real.
  Add(segs, 10000, 300, kToll, 0);
  TEST_EQUAL(volt::TollPlazaPassages(segs), std::vector<size_t>({1, 3}), ());
}
}  // namespace volt_eta_tests
