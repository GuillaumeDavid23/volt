#include "testing/testing.hpp"

#include "routing/volt_car_park.hpp"

namespace volt_car_park_tests
{
using namespace routing::volt;

RoadsAround constexpr kAisle = {4.0 /* service */, 45.0 /* street */, 45.0 /* street along */};
RoadsAround constexpr kNoRoad = {};
RoadsAround constexpr kStreet = {40.0, 3.0, 3.0};

struct Drive
{
  /// One fix a second, at 15 km/h unless told otherwise.
  bool Fix(RoadsAround const & roads, double speedMpS = 4.2, double accuracyM = 5.0)
  {
    m_sec += m_stepSec;
    CarParkFix const fix{accuracyM, speedMpS, m_sec};
    m_detector.OnFix(fix, CarParkDetector::IsWorthChecking(fix) ? &roads : nullptr);
    return m_detector.IsInside();
  }

  bool Fixes(int count, RoadsAround const & roads, double speedMpS = 4.2, double accuracyM = 5.0)
  {
    for (int i = 0; i < count; ++i)
      Fix(roads, speedMpS, accuracyM);
    return m_detector.IsInside();
  }

  CarParkDetector m_detector;
  double m_sec = 1000.0;
  double m_stepSec = 1.0;
};

UNIT_TEST(VoltCarPark_AislesAndUnmappedGround)
{
  for (auto const & roads : {kAisle, kNoRoad})
  {
    Drive drive;
    TEST(!drive.Fixes(2, roads), ());
    TEST(drive.Fix(roads), ());
  }
}

UNIT_TEST(VoltCarPark_SlowStreetIsNotACarPark)
{
  Drive drive;
  TEST(!drive.Fixes(60, kStreet), ("Jam in town"));
  // A driveway beside the street, as close to the car within the GPS error.
  TEST(!drive.Fixes(60, {6.0, 7.0, 7.0}), ());
  // Across a junction, the street does not go the way of the car.
  TEST(!drive.Fixes(60, {-1.0, 5.0, -1.0}), ());
}

UNIT_TEST(VoltCarPark_LeftOnTheStreetOrBySpeed)
{
  Drive drive;
  TEST(drive.Fixes(5, kAisle), ());
  TEST(drive.Fixes(20, {2.0, 8.0, 8.0}), ("The aisle along the street"));
  TEST(drive.Fixes(20, {9.0, 2.0, -1.0}), ("About to cross or join the street"));
  TEST(drive.Fixes(2, kStreet), ());
  TEST(!drive.Fix(kStreet), ());

  TEST(drive.Fixes(5, kAisle), ());
  TEST(!drive.Fix(kAisle, 10.0), ("36 km/h"));
}

UNIT_TEST(VoltCarPark_StopsAndVagueFixesChangeNothing)
{
  Drive drive;
  TEST(!drive.Fixes(60, kAisle, 0.0), ("Parked"));
  TEST(!drive.Fixes(60, kNoRoad, 4.2, 40.0), ("Vague"));
  TEST(drive.Fixes(5, kAisle), ());
  TEST(drive.Fixes(60, kStreet, 0.0), ("At the barrier"));
  TEST(drive.Fixes(60, kStreet, -1.0), ("Unknown speed"));
}

UNIT_TEST(VoltCarPark_SeveralFixesASecond)
{
  Drive drive;
  drive.m_stepSec = 0.2;
  TEST(!drive.Fixes(9, kAisle), ());
  TEST(drive.Fixes(2, kAisle), ());
}

UNIT_TEST(VoltCarPark_RouteKept)
{
  Drive drive;
  TEST(drive.m_detector.MayRebuild(drive.m_sec, 60.0), ("Not in a car park"));
  TEST(drive.Fixes(3, kAisle), ());
  double const since = 1001.0;
  TEST(!drive.m_detector.MayRebuild(since + kCarParkRouteSec - 1.0, 60.0), ());
  TEST(drive.m_detector.MayRebuild(since + kCarParkRouteSec, 60.0), ());
  TEST(!drive.m_detector.MayRebuild(since + kCarParkFarRouteSec - 1.0, kCarParkFarM), ());
  TEST(drive.m_detector.MayRebuild(since + kCarParkFarRouteSec, kCarParkFarM), ());

  // The next route is kept as long, counted from its first fix.
  drive.m_sec = 1100.0;
  drive.m_detector.OnNewRoute();
  TEST(drive.Fix(kAisle), ());
  TEST(!drive.m_detector.MayRebuild(1101.0 + kCarParkRouteSec - 1.0, 60.0), ());
  TEST(drive.m_detector.MayRebuild(1101.0 + kCarParkRouteSec, 60.0), ());

  // Back on a street: at once.
  TEST(!drive.Fixes(3, kStreet), ());
  TEST(drive.m_detector.MayRebuild(drive.m_sec, 60.0), ());
}
}  // namespace volt_car_park_tests
