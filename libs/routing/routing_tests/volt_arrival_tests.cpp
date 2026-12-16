#include "testing/testing.hpp"

#include "routing/volt_arrival.hpp"

#include "geometry/mercator.hpp"

namespace volt_arrival_tests
{
using routing::volt::IsArrivedNearDestination;

// A point `metersEast` east of `destination`.
m2::PointD East(m2::PointD const & destination, double metersEast)
{
  return mercator::GetSmPoint(destination, metersEast, 0.0 /* dY */);
}

UNIT_TEST(VoltArrival_CloseAtAnySpeed)
{
  m2::PointD const destination = mercator::FromLatLon(50.0, 2.0);
  TEST(IsArrivedNearDestination(destination, destination, 15.0), ());
  TEST(IsArrivedNearDestination(East(destination, 35.0), destination, 15.0), ());
  TEST(IsArrivedNearDestination(East(destination, 35.0), destination, -1.0 /* unknown speed */), ());
}

UNIT_TEST(VoltArrival_PassingByFastIsNotArrival)
{
  m2::PointD const destination = mercator::FromLatLon(50.0, 2.0);
  // Parallel road 80 m away at 50 km/h.
  TEST(!IsArrivedNearDestination(East(destination, 80.0), destination, 14.0), ());
  TEST(!IsArrivedNearDestination(East(destination, 80.0), destination, -1.0 /* unknown speed */), ());
}

UNIT_TEST(VoltArrival_StoppedNearby)
{
  m2::PointD const destination = mercator::FromLatLon(50.0, 2.0);
  // Parked 100 m away (nearby street, opposite side of a wide road).
  TEST(IsArrivedNearDestination(East(destination, 100.0), destination, 0.5), ());
  TEST(!IsArrivedNearDestination(East(destination, 200.0), destination, 0.0), ());
}
}  // namespace volt_arrival_tests
