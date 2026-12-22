#include "map/extrapolation/vehicle_motion.hpp"

#include "map/extrapolation/extrapolator.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"

#include "base/math.hpp"

#include <algorithm>
#include <cmath>
#include <utility>

namespace extrapolation
{
namespace
{
// Below this speed the vehicle is standing: GPS noise must not move or turn it.
double constexpr kStandingSpeedMps = 0.5;

// FixPredictor.
// The known best delay grows slowly, to follow a clock drift or a slower provider.
double constexpr kDelayLeakPerFixSec = 0.005;
double constexpr kMaxExtraDelaySec = 1.0;
double constexpr kMinAccelerationMps2 = -5.0;
double constexpr kMaxAccelerationMps2 = 3.0;
// Some providers report a zero speed for a moving device.
double constexpr kMaxSpeedMismatchMps = 5.0;

// DisplaySmoother.
double constexpr kPositionTauSec = 0.7;
double constexpr kBearingTauSec = 0.25;
// Larger corrections are not GPS noise: show them at once.
double constexpr kMaxOffsetM = 30.0;
// The target also jumps without a new fix, when the route changes or the vehicle leaves it.
double constexpr kTargetJumpM = 2.0;
double constexpr kMaxStandingOffsetM = 5.0;
double constexpr kMaxStandingTurnDeg = 45.0;
// Without updates for this time the shown position is too old to continue from it.
double constexpr kMaxPauseSec = 3.0;

double GetTurn(double fromDeg, double toDeg)
{
  return std::remainder(toDeg - fromDeg, 360.0);
}

m2::PointD GetDirection(double bearingDeg)
{
  double const angle = math::DegToRad(bearingDeg);
  return {std::sin(angle), std::cos(angle)};
}
}  // namespace

void FixPredictor::OnFix(location::GpsInfo const & fix, double nowSec)
{
  double const delay = nowSec - fix.m_timestamp;
  if (m_minDelaySec)
    m_minDelaySec = std::min(delay, *m_minDelaySec + kDelayLeakPerFixSec);
  // The first fix, or the clock of the fixes was changed.
  if (!m_minDelaySec || delay - *m_minDelaySec > kMaxPredictionSec)
    m_minDelaySec = delay;
  m_extraDelaySec = std::min(delay - *m_minDelaySec, kMaxExtraDelaySec);

  m_beforeLast = m_last;
  m_last = fix;
  m_arrivedAtSec = nowSec;
}

void FixPredictor::Reset()
{
  *this = {};
}

location::GpsInfo FixPredictor::Predict(double nowSec, bool canPredict) const
{
  if (!canPredict || !AreCoordsGoodForExtrapolation(m_beforeLast, m_last))
    return m_last;

  double const time = std::clamp(nowSec - m_arrivedAtSec + m_extraDelaySec, 0.0, kMaxPredictionSec);
  double const interval = m_last.m_timestamp - m_beforeLast.m_timestamp;
  double const pathSpeed = ms::DistanceOnEarth(m_beforeLast.GetLatLon(), m_last.GetLatLon()) / interval;

  // The receiver measures the speed and the direction much better than two noisy positions give them.
  if (!m_last.HasSpeed() || !m_last.HasBearing() ||
      (m_last.m_speed < kStandingSpeedMps && pathSpeed > kMaxSpeedMismatchMps))
  {
    return LinearExtrapolation(m_beforeLast, m_last, static_cast<uint64_t>(time * 1000.0));
  }

  auto result = m_last;
  result.m_timestamp += time;
  if (m_last.m_speed < kStandingSpeedMps)
    return result;

  double acceleration = 0.0;
  if (m_beforeLast.HasSpeed())
  {
    acceleration =
        std::clamp((m_last.m_speed - m_beforeLast.m_speed) / interval, kMinAccelerationMps2, kMaxAccelerationMps2);
  }
  // A braking vehicle stops, it does not go back.
  double const moving = acceleration < 0.0 ? std::min(time, -m_last.m_speed / acceleration) : time;
  double const distance = (m_last.m_speed + acceleration * moving / 2.0) * moving;
  result.m_speed = std::max(0.0, m_last.m_speed + acceleration * moving);

  auto const shift = GetDirection(m_last.m_bearing) * distance;
  auto const point = mercator::GetSmPoint(mercator::FromLatLon(m_last.GetLatLon()), shift.x, shift.y);
  auto const latLon = mercator::ToLatLon(point);
  result.m_latitude = latLon.m_lat;
  result.m_longitude = latLon.m_lon;
  return result;
}

DisplaySmoother::Pose DisplaySmoother::Update(Pose const & target, double speedMps, bool isNewFix, double nowSec)
{
  double const elapsed = nowSec - m_lastSec;
  auto const previousTarget = std::exchange(m_target, target.m_position);
  m_lastSec = nowSec;
  // Mercator units in a meter at this latitude.
  double const meter =
      mercator::MetersToMercator(1.0) / std::cos(math::DegToRad(mercator::YToLat(target.m_position.y)));

  if (!m_shown || elapsed < 0.0 || elapsed > kMaxPauseSec ||
      m_shown->m_position.Length(target.m_position) > kMaxOffsetM * meter)
  {
    m_offset = m2::PointD::Zero();
    m_shown = target;
    return target;
  }

  bool const standing = speedMps >= 0.0 && speedMps < kStandingSpeedMps;
  auto shown = *m_shown;
  if (standing && shown.m_position.Length(target.m_position) < kMaxStandingOffsetM * meter)
  {
    m_offset = shown.m_position - target.m_position;
  }
  else
  {
    bool const hasDirection = speedMps > 0.0 && target.m_bearing >= 0.0;
    auto const direction = hasDirection ? GetDirection(target.m_bearing) : m2::PointD::Zero();
    auto const move = direction * (std::max(speedMps, 0.0) * elapsed * meter);
    // The target jumped: continue from the shown position, then come back to the target little by little.
    if (isNewFix || target.m_position.Length(previousTarget + move) > kTargetJumpM * meter)
      m_offset = shown.m_position + move - target.m_position;
    m_offset = m_offset * std::exp(-elapsed / kPositionTauSec);

    auto position = target.m_position + m_offset;
    // Wait for a target that is behind instead of driving backwards.
    if (double const step = m2::DotProduct(position - shown.m_position, direction); step < 0.0)
    {
      position = position - direction * step;
      m_offset = position - target.m_position;
    }
    shown.m_position = position;
  }

  if (shown.m_bearing < 0.0 || target.m_bearing < 0.0)
  {
    shown.m_bearing = target.m_bearing;
  }
  else
  {
    double const turn = GetTurn(shown.m_bearing, target.m_bearing);
    if (!standing || std::abs(turn) > kMaxStandingTurnDeg)
      shown.m_bearing = std::fmod(shown.m_bearing + turn * (1.0 - std::exp(-elapsed / kBearingTauSec)) + 360.0, 360.0);
  }

  m_shown = shown;
  return shown;
}
}  // namespace extrapolation
