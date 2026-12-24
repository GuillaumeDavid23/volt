#include "testing/testing.hpp"

#include "drape_frontend/drive_camera.hpp"

#include "platform/measurement_utils.hpp"

namespace drive_camera_tests
{
double constexpr kAheadPx = 450.0;

double Scale(double speedKmPH, std::optional<double> distance = {}, bool is3d = true)
{
  return df::GetDriveCameraScale({.m_speedMps = measurement_utils::KmphToMps(speedKmPH),
                                  .m_distanceToManeuverM = distance,
                                  .m_visibleAheadPx = kAheadPx,
                                  .m_isPerspective = is3d});
}

UNIT_TEST(DriveCamera_FasterIsFarther)
{
  for (bool const is3d : {false, true})
    for (int speed = 5; speed <= 150; speed += 5)
      TEST_LESS_OR_EQUAL(Scale(speed - 5, {}, is3d), Scale(speed, {}, is3d), (speed, is3d));
  TEST_LESS(Scale(50), Scale(130), ());
}

UNIT_TEST(DriveCamera_UnknownSpeed)
{
  double const scale = df::GetDriveCameraScale({.m_isPerspective = true});
  TEST_LESS(Scale(50), scale, ());
  TEST_LESS(scale, Scale(110), ());
}

UNIT_TEST(DriveCamera_ComesCloserToManeuver)
{
  for (bool const is3d : {false, true})
  {
    for (double const speed : {30.0, 50.0, 80.0, 130.0})
    {
      TEST_EQUAL(Scale(speed, 2000.0, is3d), Scale(speed, {}, is3d), (speed));
      double previous = Scale(speed, {}, is3d);
      for (double distance = 1000.0; distance >= 0.0; distance -= 10.0)
      {
        double const scale = Scale(speed, distance, is3d);
        TEST_LESS_OR_EQUAL(scale, previous + 1e-9, (speed, distance));
        // No jump for the camera to catch up with.
        TEST_LESS(previous / scale, 1.12, (speed, distance));
        previous = scale;
      }
      TEST_LESS(previous, Scale(speed, {}, is3d), (speed));
      TEST_GREATER_OR_EQUAL(previous, Scale(speed, {}, is3d) * 0.5 - 1e-9, (speed));
    }
  }
}

UNIT_TEST(DriveCamera_ManeuverStaysOnScreen)
{
  for (double const speed : {30.0, 50.0, 90.0, 130.0})
    for (double distance = 700.0; distance > 0.0; distance -= 10.0)
      if (double const scale = Scale(speed, distance, false); scale < Scale(speed, {}, false))
        TEST_LESS_OR_EQUAL(distance / scale, kAheadPx, (speed, distance));
}

UNIT_TEST(DriveCamera_NoViewport)
{
  double const scale = df::GetDriveCameraScale({.m_speedMps = 20.0, .m_distanceToManeuverM = 50.0});
  TEST_EQUAL(scale, df::GetDriveCameraScale({.m_speedMps = 20.0}), ());
}
}  // namespace drive_camera_tests
