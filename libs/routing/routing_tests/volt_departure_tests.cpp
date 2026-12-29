#include "testing/testing.hpp"

#include "routing/volt_departure.hpp"

#include <initializer_list>
#include <utility>

namespace volt_departure_tests
{
using namespace routing::volt;

struct Drive
{
  /// One fix a second at 108 km/h: distance to the route, distance to the other road (negative when none is found).
  bool Fix(double fromRouteM, double otherRoadM)
  {
    m_fix.m_fromRouteM = fromRouteM;
    m_fix.m_timestampSec += m_stepSec;
    return m_detector.OnFix(m_fix, otherRoadM);
  }

  bool Any(std::initializer_list<std::pair<double, double>> fixes)
  {
    bool left = false;
    for (auto const & [fromRouteM, otherRoadM] : fixes)
      left = Fix(fromRouteM, otherRoadM) || left;
    return left;
  }

  DepartureDetector m_detector;
  DepartureFix m_fix{.m_accuracyM = 5.0, .m_speedMpS = 30.0};
  double m_stepSec = 1.0;
};

UNIT_TEST(VoltDeparture_RampAlongTheMotorway)
{
  Drive drive;
  TEST(!drive.Any({{4, 2}, {9, 2}, {14, 1}, {17, 2}, {20, 1}}), ());
  TEST(drive.Fix(22, 2), ("Still inside the corridor of the route"));
  // Told until the new route is there, or the car is back.
  TEST(drive.Fix(22, 22), ());
  TEST(!drive.Fix(6, 6), ());
  TEST(!drive.Fix(20, 2), ());
}

UNIT_TEST(VoltDeparture_NoDoubtNeeded)
{
  // The left lane of a wide motorway, or a GPS error with no other road there.
  TEST(!Drive().Any({{14, 1}, {14, 1}, {14, 1}, {14, 1}, {14, 1}}), ());
  TEST(!Drive().Any({{25, 25}, {30, 30}, {35, 35}, {35, 35}}), ());
  TEST(!Drive().Any({{25, -1}, {30, -1}, {35, -1}, {35, -1}}), ("Tunnel, field, calculation under way"));
  // Between two roads.
  TEST(!Drive().Any({{18, 9}, {18, 9}, {18, 9}, {18, 9}}), ());
  // A jump of the GPS onto the next road, that fades.
  TEST(!Drive().Any({{3, 3}, {28, 2}, {22, 6}, {16, 4}, {4, 4}}), ());
  TEST(!Drive().Any({{28, 2}, {28, 2}, {4, 4}, {28, 2}, {28, 2}}), ());
}

UNIT_TEST(VoltDeparture_PoorOrSlowFixesProveNothing)
{
  auto const fits = {std::pair{20.0, 2.0}, {25.0, 2.0}, {30.0, 2.0}, {35.0, 2.0}, {40.0, 2.0}};
  TEST(Drive().Any(fits), ());

  // The same errors are more likely with a less precise receiver.
  Drive street;
  street.m_fix.m_accuracyM = 12.0;
  TEST(!street.Any({{20.0, 2.0}, {25.0, 2.0}, {26.0, 2.0}, {27.0, 2.0}, {28.0, 2.0}}), ());
  TEST(street.Any({{31.0, 2.0}, {34.0, 2.0}, {38.0, 2.0}}), ());

  Drive tunnel;
  tunnel.m_fix.m_accuracyM = 25.0;
  TEST(!tunnel.Any(fits), ());
  tunnel.m_fix.m_accuracyM = 0.0;
  TEST(!tunnel.Any(fits), ("Unknown accuracy"));

  Drive carPark;
  carPark.m_fix.m_speedMpS = 3.0;
  TEST(!carPark.Any(fits), ());
  carPark.m_fix.m_speedMpS = -1.0;
  TEST(!carPark.Any(fits), ("Unknown speed"));
}

UNIT_TEST(VoltDeparture_SeveralFixesASecond)
{
  Drive drive;
  drive.m_stepSec = 0.2;
  TEST(!drive.Any({{20, 2}, {20, 2}, {20, 2}, {20, 2}, {20, 2}}), ("Less than a second of the same error"));
  TEST(drive.Any({{20, 2}, {20, 2}, {20, 2}, {20, 2}, {20, 2}, {20, 2}}), ());
}
}  // namespace volt_departure_tests
