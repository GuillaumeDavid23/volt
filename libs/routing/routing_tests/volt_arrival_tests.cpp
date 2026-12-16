#include "testing/testing.hpp"

#include "routing/volt_arrival.hpp"

#include "geometry/mercator.hpp"

namespace volt_arrival_tests
{
using routing::volt::ArrivalDetector;
using routing::volt::ArrivalFix;
using routing::volt::ArrivalReason;

m2::PointD const kDestination = mercator::FromLatLon(49.88894, 2.300954);

// A fix `metersEast` east of the destination.
ArrivalFix Fix(double metersEast, double speedMpS, double timeSec, double remainingRouteM, bool onRoute,
               double accuracyM = 5.0)
{
  ArrivalFix fix;
  fix.m_position = mercator::GetSmPoint(kDestination, metersEast, 0.0 /* dY */);
  fix.m_accuracyM = accuracyM;
  fix.m_speedMpS = speedMpS;
  fix.m_timestampSec = timeSec;
  fix.m_remainingRouteM = remainingRouteM;
  fix.m_onRoute = onRoute;
  return fix;
}

// Drives towards the destination on the route at 8 m/s, from 400 m to `untilM` (remaining route = distance).
double DriveIn(ArrivalDetector & detector, double untilM, double timeSec = 1000.0)
{
  for (double d = 400.0; d > untilM; d -= 8.0, timeSec += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 8.0, timeSec, d, true), kDestination), ArrivalReason::None, (d));
  return timeSec;
}

// Stays at `metersEast` for `seconds`, one fix per second. Returns the first non-None reason and when.
std::pair<ArrivalReason, double> Stay(ArrivalDetector & detector, double metersEast, double remainingRouteM,
                                      bool onRoute, double fromSec, double seconds, double speedMpS = 0.0,
                                      double accuracyM = 5.0)
{
  for (double t = fromSec; t <= fromSec + seconds; t += 1.0)
  {
    auto const reason = detector.OnFix(Fix(metersEast, speedMpS, t, remainingRouteM, onRoute, accuracyM), kDestination);
    if (reason != ArrivalReason::None)
      return {reason, t - fromSec};
  }
  return {ArrivalReason::None, seconds};
}

// --- Arrivals that must finish the trip (FB-029). ---

UNIT_TEST(VoltArrival_StoppedJustBeforeDestinationOnRoute)
{
  // Emulator case: stopped 51 m before the destination, on the route.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 51.0);
  auto const [reason, after] = Stay(detector, 51.0, 51.0, true /* onRoute */, t, 300.0);
  TEST_EQUAL(reason, ArrivalReason::StoppedAtDestination, ());
  TEST_EQUAL(after, routing::volt::kArrivalStopDwellSec, ());
}

UNIT_TEST(VoltArrival_ParkedInNearbyStreetOffRoute)
{
  ArrivalDetector detector;
  double const t = DriveIn(detector, 120.0);
  auto const [reason, after] = Stay(detector, 84.0, 120.0, false /* onRoute */, t, 300.0);
  TEST_EQUAL(reason, ArrivalReason::ParkedNearby, ());
  TEST_EQUAL(after, routing::volt::kArrivalParkedDwellSec, ());
}

UNIT_TEST(VoltArrival_ParkedAfterRebuildToTheDestination)
{
  // Emulator case: a rebuild gives a 100 m route starting where the car is parked, 84 m from the destination.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 120.0);
  auto const [reason, after] = Stay(detector, 84.0, 100.0, true /* onRoute */, t, 300.0);
  TEST_EQUAL(reason, ArrivalReason::ParkedNearby, ());
  TEST_EQUAL(after, routing::volt::kArrivalParkedOnRouteDwellSec, ());
}

UNIT_TEST(VoltArrival_PassedDestinationToLookForParking)
{
  // Off the route (destination on the other side of a square), 30 m at the closest, then driving on.
  ArrivalDetector detector;
  double t = DriveIn(detector, 100.0);
  for (double d = 100.0; d >= 30.0; d -= 7.0, t += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 7.0, t, 90.0, false), kDestination), ArrivalReason::None, (d));
  ArrivalReason reason = ArrivalReason::None;
  double d = 30.0;
  for (; d < 200.0 && reason == ArrivalReason::None; d += 7.0, t += 1.0)
    reason = detector.OnFix(Fix(-d, 7.0, t, 90.0, false), kDestination);
  TEST_EQUAL(reason, ArrivalReason::PassedDestination, ());
  TEST_LESS(d, 90.0, ());
}

// --- Situations that must not finish the trip. ---

UNIT_TEST(VoltArrival_MotorwayPassingNextToDestination)
{
  // The motorway runs 20 m from the destination; the route still has 5 km (exit further on).
  ArrivalDetector detector;
  double t = 0.0;
  for (double d = -500.0; d <= 500.0; d += 30.0, t += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 30.0, t, 5000.0, true), kDestination), ArrivalReason::None, (d));
  // Then a jam on that motorway, right next to the destination, for 10 minutes.
  TEST_EQUAL(Stay(detector, 20.0, 5000.0, true, t, 600.0).first, ArrivalReason::None, ());
}

UNIT_TEST(VoltArrival_ParallelRoadFarFromRouteEnd)
{
  // Off the route on a parallel road 80 m away, while the route still has 2 km; stopped 5 minutes.
  ArrivalDetector detector;
  double t = 0.0;
  for (double d = -300.0; d <= 80.0; d += 14.0, t += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 14.0, t, 2000.0, false), kDestination), ArrivalReason::None, (d));
  TEST_EQUAL(Stay(detector, 80.0, 2000.0, false, t, 300.0).first, ArrivalReason::None, ());
}

UNIT_TEST(VoltArrival_BridgeOverDestination)
{
  // The route crosses over the destination on a bridge, then loops back to it (250 m left on the route).
  ArrivalDetector detector;
  double t = 0.0;
  for (double d = -300.0; d <= 300.0; d += 12.0, t += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 12.0, t, 250.0, true), kDestination), ArrivalReason::None, (d));
}

UNIT_TEST(VoltArrival_TunnelOrImpreciseGps)
{
  // In a tunnel or between tall buildings, imprecise fixes land on the destination: they prove nothing.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 200.0);
  TEST_EQUAL(Stay(detector, 0.0, 200.0, false, t, 600.0, 0.0, 60.0 /* accuracy */).first, ArrivalReason::None, ());
  // Unknown accuracy either.
  TEST_EQUAL(Stay(detector, 0.0, 200.0, false, t + 601.0, 600.0, 0.0, 0.0).first, ArrivalReason::None, ());
}

UNIT_TEST(VoltArrival_RedLightNearDestination)
{
  // Red light on the route, 100 m before the destination, 90 s.
  ArrivalDetector detector;
  double t = DriveIn(detector, 100.0);
  TEST_EQUAL(Stay(detector, 100.0, 100.0, true, t, 90.0).first, ArrivalReason::None, ());
  // Red light 50 m before the destination, 25 s.
  ArrivalDetector other;
  t = DriveIn(other, 50.0);
  TEST_EQUAL(Stay(other, 50.0, 50.0, true, t, 25.0).first, ArrivalReason::None, ());
}

UNIT_TEST(VoltArrival_JamNearDestination)
{
  // Crawling jam on the route from 290 m to 70 m before the destination: 1 m/s, never 15 m still.
  ArrivalDetector detector;
  double t = DriveIn(detector, 290.0);
  for (double d = 290.0; d > 70.0; d -= 1.0, t += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 1.0, t, d, true), kDestination), ArrivalReason::None, (d));
  // Then fully stopped 110 s, 140 m before it, still on the route.
  ArrivalDetector other;
  t = DriveIn(other, 140.0);
  TEST_EQUAL(Stay(other, 140.0, 140.0, true, t, 110.0).first, ArrivalReason::None, ());
}

UNIT_TEST(VoltArrival_NotBeforeHavingDriven)
{
  // Guidance started 80 m from the destination, car not moved yet.
  ArrivalDetector detector;
  TEST_EQUAL(Stay(detector, 80.0, 100.0, true, 0.0, 600.0).first, ArrivalReason::None, ());
}

UNIT_TEST(VoltArrival_FastThroughRoadOffRoute)
{
  // Off the route, a through road passes 25 m from the destination at 60 km/h.
  ArrivalDetector detector;
  double t = DriveIn(detector, 250.0);
  for (double d = 250.0; d >= -250.0; d -= 17.0, t += 1.0)
    TEST_EQUAL(detector.OnFix(Fix(d, 17.0, t, 250.0, false), kDestination), ArrivalReason::None, (d));
}

UNIT_TEST(VoltArrival_ImpreciseFixDoesNotBreakAStop)
{
  ArrivalDetector detector;
  double t = DriveIn(detector, 51.0);
  TEST_EQUAL(Stay(detector, 51.0, 51.0, true, t, 20.0).first, ArrivalReason::None, ());
  // One wild fix 200 m away, then back.
  TEST_EQUAL(detector.OnFix(Fix(250.0, 0.0, t + 21.0, 51.0, true, 80.0), kDestination), ArrivalReason::None, ());
  TEST_EQUAL(Stay(detector, 51.0, 51.0, true, t + 22.0, 20.0).first, ArrivalReason::StoppedAtDestination, ());
}

UNIT_TEST(VoltArrival_NewDestinationStartsAgain)
{
  ArrivalDetector detector;
  double const t = DriveIn(detector, 51.0);
  TEST_EQUAL(Stay(detector, 51.0, 51.0, true, t, 20.0).first, ArrivalReason::None, ());
  // Another destination: the stop and the "has driven" observation do not carry over.
  m2::PointD const other = mercator::GetSmPoint(kDestination, 51.0, 0.0);
  ArrivalFix fix = Fix(51.0, 0.0, t + 21.0, 10.0, true);
  for (double s = 0.0; s < 120.0; s += 1.0)
  {
    fix.m_timestampSec = t + 21.0 + s;
    TEST_EQUAL(detector.OnFix(fix, other), ArrivalReason::None, (s));
  }
}
}  // namespace volt_arrival_tests
