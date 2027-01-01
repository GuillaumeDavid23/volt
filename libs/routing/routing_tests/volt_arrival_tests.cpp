#include "testing/testing.hpp"

#include "routing/volt_arrival.hpp"

#include "geometry/mercator.hpp"

namespace volt_arrival_tests
{
using routing::volt::ArrivalDetector;
using routing::volt::ArrivalFix;
using routing::volt::ArrivalStatus;

m2::PointD const kDestination = mercator::FromLatLon(49.88894, 2.300954);

// A fix `metersEast` east of the destination.
ArrivalFix Fix(double metersEast, double speedMpS, double timeSec, double remainingRouteM, bool onRoute,
               double accuracyM = 5.0, double metersNorth = 0.0)
{
  ArrivalFix fix;
  fix.m_position = mercator::GetSmPoint(kDestination, metersEast, metersNorth);
  fix.m_accuracyM = accuracyM;
  fix.m_speedMpS = speedMpS;
  fix.m_timestampSec = timeSec;
  fix.m_remainingRouteM = remainingRouteM;
  fix.m_onRoute = onRoute;
  return fix;
}

struct Outcome
{
  bool m_confirmed = false;
  bool m_probable = false;
  // Seconds from the first fix to the first Probable, or -1.
  double m_probableAfterSec = -1.0;
  ArrivalStatus m_last = ArrivalStatus::None;
  double m_timeSec = 0.0;
};

void Record(Outcome & out, ArrivalStatus status, double sinceStartSec)
{
  out.m_last = status;
  out.m_confirmed |= status == ArrivalStatus::Confirmed;
  if (status == ArrivalStatus::Probable && !out.m_probable)
  {
    out.m_probable = true;
    out.m_probableAfterSec = sinceStartSec;
  }
}

// Drives on the route at `speedMpS`, one fix per second, from `fromM` to `toM` east of the destination;
// the route left is the distance (the route ends at the destination).
Outcome Drive(ArrivalDetector & detector, double fromM, double toM, double speedMpS, double timeSec,
              bool onRoute = true, double remainingRouteM = -1.0, double northM = 0.0)
{
  Outcome out;
  double const step = fromM > toM ? -speedMpS : speedMpS;
  double const start = timeSec;
  for (double d = fromM; fromM > toM ? d > toM : d < toM; d += step, timeSec += 1.0)
  {
    double const left = remainingRouteM >= 0.0 ? remainingRouteM : std::abs(d);
    Record(out, detector.OnFix(Fix(d, speedMpS, timeSec, left, onRoute, 5.0, northM), kDestination), timeSec - start);
  }
  out.m_timeSec = timeSec;
  return out;
}

// Stays at `metersEast` for `seconds`, one fix per second.
Outcome Stay(ArrivalDetector & detector, double metersEast, double remainingRouteM, bool onRoute, double fromSec,
             double seconds, double speedMpS = 0.0, double accuracyM = 5.0)
{
  Outcome out;
  double t = fromSec;
  for (; t <= fromSec + seconds; t += 1.0)
  {
    Record(out, detector.OnFix(Fix(metersEast, speedMpS, t, remainingRouteM, onRoute, accuracyM), kDestination),
           t - fromSec);
  }
  out.m_timeSec = t;
  return out;
}

// Approach on the route from 400 m at 8 m/s; nothing may happen on the way.
double DriveIn(ArrivalDetector & detector, double untilM)
{
  auto const out = Drive(detector, 400.0, untilM, 8.0, 1000.0);
  TEST(!out.m_confirmed && !out.m_probable, ());
  return out.m_timeSec;
}

// --- Confirmed: guidance ends. ---

UNIT_TEST(VoltArrival_PassedDestinationToLookForParking)
{
  // Off the route (destination on the other side of a square), 28 m at the closest, then driving on.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 100.0);
  auto const in = Drive(detector, 100.0, 28.0, 6.0, t, false /* onRoute */, 90.0);
  TEST(!in.m_confirmed, ());
  auto const out = Drive(detector, -28.0, -200.0, 6.0, in.m_timeSec, false /* onRoute */, 90.0);
  TEST(out.m_confirmed, ());
}

// Stopped `eastM` and `northM` from the destination; returns the seconds before the arrival is confirmed, or -1.
double ParkedUntilConfirmed(double eastM, double northM, double remainingRouteM, double fromRouteM,
                            double accuracyM = 5.0)
{
  ArrivalDetector detector;
  double const t = DriveIn(detector, 40.0);
  for (double s = 0.0; s <= 600.0; s += 1.0)
  {
    auto fix = Fix(eastM, 0.0, t + s, remainingRouteM, true /* onRoute */, accuracyM, northM);
    fix.m_fromRouteM = fromRouteM;
    if (detector.OnFix(fix, kDestination) == ArrivalStatus::Confirmed)
      return s;
  }
  return -1.0;
}

UNIT_TEST(VoltArrival_ParkedAtTheDestinationBesideItsRoad)
{
  // In the yard of a house: the route ends at the house, 16 m from its road, just over the router's own tolerance.
  TEST_EQUAL(ParkedUntilConfirmed(15.0, 0.0, 16.0, 15.0), routing::volt::kArrivalParkedBesideDwellSec, ());
}

UNIT_TEST(VoltArrival_StoppedOnTheRoadAtTheDestination)
{
  // On the road (or only its GPS error away), it may be a red light: longer than one, the car is parked.
  double const parked = routing::volt::kArrivalParkedOnRoadDwellSec;
  TEST_EQUAL(ParkedUntilConfirmed(25.0, 0.0, 25.0, 0.0), parked, ());
  TEST_EQUAL(ParkedUntilConfirmed(25.0, 0.0, 25.0, 9.0), parked, ());
  TEST_EQUAL(ParkedUntilConfirmed(25.0, 0.0, 25.0, 18.0, 20.0 /* accuracy */), parked, ());
}

UNIT_TEST(VoltArrival_ParkedInACarParkNearby)
{
  double const beside = routing::volt::kArrivalNearbyBesideDwellSec;
  TEST_EQUAL(ParkedUntilConfirmed(45.0, 0.0, 45.0, 15.0), beside, ());
  TEST_EQUAL(ParkedUntilConfirmed(120.0, 0.0, 140.0, 40.0), beside, ());
  // On the road, a jam has to be ruled out.
  double const onRoad = routing::volt::kArrivalNearbyOnRoadDwellSec;
  TEST_EQUAL(ParkedUntilConfirmed(100.0, 0.0, 110.0, 4.0), onRoad, ());
}

UNIT_TEST(VoltArrival_ParkedButNotAtTheDestination)
{
  // Too far, or next to it while the route still goes round the block.
  TEST_EQUAL(ParkedUntilConfirmed(160.0, 0.0, 170.0, 40.0), -1.0, ());
  TEST_EQUAL(ParkedUntilConfirmed(20.0, 0.0, 180.0, 20.0), -1.0, ());
}

UNIT_TEST(VoltArrival_RedLightNextToTheDestination)
{
  ArrivalDetector detector;
  double const t = DriveIn(detector, 25.0);
  auto const stop = Stay(detector, 25.0, 25.0, true /* onRoute */, t, 120.0);
  TEST(!stop.m_confirmed, ());
  TEST(!Drive(detector, 25.0, 0.0, 8.0, stop.m_timeSec).m_confirmed, ());
}

// --- Probable: guidance goes on, ending it is only offered. ---

UNIT_TEST(VoltArrival_StoppedJustBeforeDestinationIsOnlyProbable)
{
  // Emulator case: stopped 51 m before the destination, on the route, for 4 minutes.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 51.0);
  auto const out = Stay(detector, 51.0, 51.0, true /* onRoute */, t, 240.0);
  TEST(!out.m_confirmed, ());
  TEST(out.m_probable, ());
  TEST_EQUAL(out.m_probableAfterSec, routing::volt::kArrivalProbableDwellSec, ());
}

UNIT_TEST(VoltArrival_ParkedNearbyIsOnlyProbable)
{
  // Nearby street off the route, and the same place after a rebuild has put the car back on a 100 m route.
  for (bool const onRoute : {false, true})
  {
    ArrivalDetector detector;
    double const t = DriveIn(detector, 120.0);
    auto const out = Stay(detector, 84.0, onRoute ? 100.0 : 120.0, onRoute, t, 240.0);
    TEST(!out.m_confirmed, (onRoute));
    TEST(out.m_probable, (onRoute));
  }
}

UNIT_TEST(VoltArrival_ImpreciseFixKeepsTheOffer)
{
  ArrivalDetector detector;
  double const t = DriveIn(detector, 51.0);
  TEST_EQUAL(Stay(detector, 51.0, 51.0, true, t, 30.0).m_last, ArrivalStatus::Probable, ());
  // One wild fix 200 m away does not withdraw the offer or confirm anything.
  TEST_EQUAL(detector.OnFix(Fix(250.0, 0.0, t + 31.0, 51.0, true, 80.0), kDestination), ArrivalStatus::Probable, ());
  TEST_EQUAL(Stay(detector, 51.0, 51.0, true, t + 32.0, 5.0).m_last, ArrivalStatus::Probable, ());
}

// --- Red light then the trip goes on (Guillaume's case). ---

UNIT_TEST(VoltArrival_RedLightOf90sNearDestinationThenDrivingOn)
{
  for (double const lightM : {50.0, 100.0})
  {
    ArrivalDetector detector;
    double const t = DriveIn(detector, lightM);
    auto const stop = Stay(detector, lightM, lightM, true /* onRoute */, t, 90.0);
    TEST(!stop.m_confirmed, (lightM));
    // Driving on withdraws the offer at once, and the trip is never confirmed on the way to the destination.
    auto const on = Drive(detector, lightM, 0.0, 8.0, stop.m_timeSec);
    TEST(!on.m_confirmed && !on.m_probable, (lightM));
    TEST_EQUAL(on.m_last, ArrivalStatus::None, (lightM));
  }
}

// --- Simple stops and passages: nothing at all. ---

UNIT_TEST(VoltArrival_MotorwayPassingNextToDestination)
{
  // The motorway runs 20 m from the destination; the route still has 5 km (exit further on).
  ArrivalDetector detector;
  auto const pass = Drive(detector, -500.0, 500.0, 30.0, 0.0, true, 5000.0, 20.0);
  TEST(!pass.m_confirmed && !pass.m_probable, ());
  // Then a jam on that motorway, right next to the destination, for 10 minutes.
  auto const jam = Stay(detector, 20.0, 5000.0, true, pass.m_timeSec, 600.0);
  TEST(!jam.m_confirmed && !jam.m_probable, ());
}

UNIT_TEST(VoltArrival_ParallelRoadFarFromRouteEnd)
{
  // Off the route on a parallel road 80 m away, while the route still has 2 km; stopped 5 minutes.
  ArrivalDetector detector;
  auto const pass = Drive(detector, -300.0, 80.0, 14.0, 0.0, false, 2000.0);
  auto const stop = Stay(detector, 80.0, 2000.0, false, pass.m_timeSec, 300.0);
  TEST(!pass.m_confirmed && !pass.m_probable && !stop.m_confirmed && !stop.m_probable, ());
}

UNIT_TEST(VoltArrival_ParallelStreetNearRouteEnd)
{
  // Off the route, a parallel street 60 m from the destination near the end of the route: not "passed".
  ArrivalDetector detector;
  double const t = DriveIn(detector, 250.0);
  auto const pass = Drive(detector, 250.0, -250.0, 8.0, t, false, 250.0, 60.0);
  TEST(!pass.m_confirmed, ());
}

UNIT_TEST(VoltArrival_BridgeOverDestination)
{
  // The route crosses over the destination on a bridge, then loops back to it (250 m left on the route).
  ArrivalDetector detector;
  auto const out = Drive(detector, -300.0, 300.0, 12.0, 0.0, true, 250.0);
  TEST(!out.m_confirmed && !out.m_probable, ());
}

UNIT_TEST(VoltArrival_TunnelOrImpreciseGps)
{
  // In a tunnel or between tall buildings, imprecise fixes land on the destination: they prove nothing.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 200.0);
  auto const bad = Stay(detector, 0.0, 200.0, false, t, 600.0, 0.0, 60.0 /* accuracy */);
  auto const unknown = Stay(detector, 0.0, 200.0, false, bad.m_timeSec, 600.0, 0.0, 0.0 /* unknown */);
  TEST(!bad.m_confirmed && !bad.m_probable && !unknown.m_confirmed && !unknown.m_probable, ());
}

UNIT_TEST(VoltArrival_JamBeforeTheEnd)
{
  // Crawling jam on the route from 290 m to 160 m before the destination, then stopped 5 minutes there.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 290.0);
  auto const crawl = Drive(detector, 290.0, 160.0, 1.0, t);
  auto const stop = Stay(detector, 160.0, 160.0, true, crawl.m_timeSec, 300.0);
  TEST(!crawl.m_confirmed && !crawl.m_probable && !stop.m_confirmed && !stop.m_probable, ());
}

UNIT_TEST(VoltArrival_NotBeforeHavingDriven)
{
  // Guidance started 80 m from the destination, car not moved yet.
  ArrivalDetector detector;
  auto const out = Stay(detector, 80.0, 100.0, true, 0.0, 600.0);
  TEST(!out.m_confirmed && !out.m_probable, ());
}

UNIT_TEST(VoltArrival_FastThroughRoadOffRoute)
{
  // Off the route, a through road passes 25 m from the destination at 60 km/h.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 250.0);
  auto const out = Drive(detector, 250.0, -250.0, 17.0, t, false, 250.0, 25.0);
  TEST(!out.m_confirmed && !out.m_probable, ());
}

UNIT_TEST(VoltArrival_GpsNoiseAroundAParkedCarIsNotAPass)
{
  // Parked 25 m from the destination off the route; noisy fixes jump 70 m away without speed.
  ArrivalDetector detector;
  double const t = DriveIn(detector, 100.0);
  Stay(detector, 25.0, 100.0, false, t, 10.0);
  for (double s = 0.0; s < 60.0; s += 1.0)
  {
    auto const status = detector.OnFix(
        Fix(s == 30.0 ? 95.0 : 25.0, -1.0 /* unknown */, t + 11.0 + s, 100.0, false, 25.0), kDestination);
    TEST_NOT_EQUAL(status, ArrivalStatus::Confirmed, (s));
  }
}

UNIT_TEST(VoltArrival_NewDestinationStartsAgain)
{
  ArrivalDetector detector;
  double const t = DriveIn(detector, 51.0);
  TEST_EQUAL(Stay(detector, 51.0, 51.0, true, t, 30.0).m_last, ArrivalStatus::Probable, ());
  // Another destination: the stop and the "has driven" observation do not carry over.
  m2::PointD const other = mercator::GetSmPoint(kDestination, 51.0, 0.0);
  ArrivalFix fix = Fix(51.0, 0.0, t + 31.0, 10.0, true);
  for (double s = 0.0; s < 120.0; s += 1.0)
  {
    fix.m_timestampSec = t + 31.0 + s;
    TEST_EQUAL(detector.OnFix(fix, other), ArrivalStatus::None, (s));
  }
}
}  // namespace volt_arrival_tests
