#pragma once

#include "platform/location.hpp"

#include "geometry/point2d.hpp"

#include <optional>

namespace extrapolation
{
/// Predicts where the vehicle is between two GPS fixes. All times are seconds of one monotonic clock.
class FixPredictor
{
public:
  // A prediction never goes further than this after the measurement of the last fix.
  static double constexpr kMaxPredictionSec = 2.0;

  void OnFix(location::GpsInfo const & fix, double nowSec);
  void Reset();

  /// \returns the last fix moved to |nowSec| when |canPredict| and the last fixes allow it, or the last fix as is.
  /// Invalid without a fix.
  location::GpsInfo Predict(double nowSec, bool canPredict) const;
  location::GpsInfo const & GetLastFix() const { return m_last; }
  /// \returns seconds since the last fix arrived.
  double GetSecondsSinceFix(double nowSec) const { return nowSec - m_arrivedAtSec; }

private:
  location::GpsInfo m_beforeLast;
  location::GpsInfo m_last;
  double m_arrivedAtSec = 0.0;
  // The smallest recent difference between the arrival and the measurement times. Fixes that arrive with a larger one
  // were delayed on their way, and are older than they look.
  std::optional<double> m_minDelaySec;
  double m_extraDelaySec = 0.0;
};

/// Hides the corrections that each fix brings to the predicted position. For display only: the route following must
/// get the predicted locations as they are.
class DisplaySmoother
{
public:
  struct Pose
  {
    m2::PointD m_position = m2::PointD::Zero();  // Mercator.
    double m_bearing = -1.0;                     // Degrees from the north, negative when unknown.
  };

  /// \param target is the position matched to the road and the direction to show.
  /// \param isNewFix is true for the first target that uses a new fix.
  Pose Update(Pose const & target, double speedMps, bool isNewFix, double nowSec);
  void Reset() { m_shown.reset(); }

private:
  std::optional<Pose> m_shown;
  m2::PointD m_target = m2::PointD::Zero();
  // From the target to the shown position.
  m2::PointD m_offset = m2::PointD::Zero();
  double m_lastSec = 0.0;
};
}  // namespace extrapolation
