#pragma once

#include <optional>

namespace df
{
// Volt: what decides how close the camera is while following a route. The tilt follows the scale, see
// ScreenBase::CalculateAutoPerspectiveAngle().
struct DriveCameraParams
{
  double m_speedMps = -1.0;  // Negative when unknown.
  // Along the route, empty when the driver just follows the road.
  std::optional<double> m_distanceToManeuverM;
  // Visible map above the vehicle, in pixels of a screen of visual scale 1.
  double m_visibleAheadPx = 0.0;
  bool m_isPerspective = false;
};

// Meters per pixel of a screen of visual scale 1. The faster, the farther. The camera comes closer to an approaching
// maneuver to show its shape, but never so much that the maneuver leaves the screen.
double GetDriveCameraScale(DriveCameraParams const & params);
}  // namespace df
