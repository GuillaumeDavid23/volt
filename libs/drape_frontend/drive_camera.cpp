#include "drape_frontend/drive_camera.hpp"

#include "platform/measurement_utils.hpp"

#include "base/math.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <utility>

namespace df
{
namespace
{
using SpeedScale = std::pair<double, double>;  // km/h, m/px.

// The perspective shows at least twice as far, so it does not need to be as far as the flat map at high speed.
std::array<SpeedScale, 7> constexpr kScales3d = {
    {{20.0, 0.35}, {40.0, 0.75}, {60.0, 1.30}, {75.0, 1.80}, {90.0, 2.40}, {110.0, 3.00}, {130.0, 3.50}}};
std::array<SpeedScale, 6> constexpr kScales2d = {
    {{20.0, 0.70}, {40.0, 1.25}, {60.0, 2.25}, {75.0, 3.00}, {85.0, 3.75}, {95.0, 6.00}}};

double constexpr kUnknownSpeedKmPH = 80.0;

// The camera starts to come closer this long before the maneuver.
double constexpr kApproachSec = 18.0;
double constexpr kMinApproachM = 120.0;
double constexpr kMaxApproachM = 700.0;
// How much closer it can come at the maneuver itself, and the scale that needs no approach.
double constexpr kApproachFactor = 0.5;
double constexpr kClosest3d = 0.35;
double constexpr kClosest2d = 0.60;
// The maneuver stays in the lower part of the visible map, with the road after it above.
double constexpr kManeuverPlace = 0.65;
// Lower estimate of how much farther than the flat map the perspective shows at the same scale.
double constexpr kPerspectiveReach = 1.5;

template <size_t N>
double GetScaleBySpeed(std::array<SpeedScale, N> const & scales, double speedKmPH)
{
  if (speedKmPH <= scales.front().first)
    return scales.front().second;
  for (size_t i = 1; i < N; ++i)
  {
    auto const [speed, scale] = scales[i];
    if (speedKmPH > speed)
      continue;
    auto const [prevSpeed, prevScale] = scales[i - 1];
    return prevScale + (speedKmPH - prevSpeed) / (speed - prevSpeed) * (scale - prevScale);
  }
  return scales.back().second;
}
}  // namespace

double GetDriveCameraScale(DriveCameraParams const & params)
{
  double const speedKmPH =
      params.m_speedMps >= 0.0 ? measurement_utils::MpsToKmph(params.m_speedMps) : kUnknownSpeedKmPH;
  double const bySpeed =
      params.m_isPerspective ? GetScaleBySpeed(kScales3d, speedKmPH) : GetScaleBySpeed(kScales2d, speedKmPH);
  if (!params.m_distanceToManeuverM)
    return bySpeed;

  double const distance = std::max(0.0, *params.m_distanceToManeuverM);
  double const approach = math::Clamp(std::max(0.0, params.m_speedMps) * kApproachSec, kMinApproachM, kMaxApproachM);
  double const closest =
      std::min(bySpeed, std::max(bySpeed * kApproachFactor, params.m_isPerspective ? kClosest3d : kClosest2d));
  if (distance >= approach)
    return bySpeed;

  double const t = 1.0 - distance / approach;
  double const smooth = t * t * (3.0 - 2.0 * t);
  double const byDistance = bySpeed * std::pow(closest / bySpeed, smooth);

  double const reachPx = params.m_visibleAheadPx * (params.m_isPerspective ? kPerspectiveReach : 1.0) * kManeuverPlace;
  double const toSeeManeuver = reachPx > 0.0 ? distance / reachPx : bySpeed;
  return math::Clamp(toSeeManeuver, byDistance, bySpeed);
}
}  // namespace df
