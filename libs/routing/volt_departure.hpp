#pragma once

namespace routing
{
namespace volt
{
// VoltNav: a missed exit, seen before the car is out of the wide corridor (50 m) where a position still counts as on
// the route. A ramp can run along its motorway for a long time inside that corridor, with guidance going on for a road
// the car is no longer on. Being beside the route proves nothing: GPS error, wide motorway, road drawn as one line. The
// proof is another road of the map, in the direction of travel, where the car fits and the route does not, for several
// fixes in a row.

/// Fixes less precise than this prove nothing.
double constexpr kDepartureMaxAccuracyM = 15.0;
/// Slower, the car can be turning into a car park or a filling station.
double constexpr kDepartureMinSpeedMpS = 5.0;
/// The car is at least this far from the route: more than half a motorway and the usual GPS error, and more when the
/// receiver says that it is less precise.
double constexpr kDepartureFromRouteM = 15.0;
double constexpr kDepartureFromRouteByAccuracy = 2.5;
/// It is at most this far from the other road...
double constexpr kDepartureOtherRoadM = 10.0;
/// ...and closer to it than to the route by this much.
double constexpr kDepartureMarginM = 12.0;
double constexpr kDepartureMarginByAccuracy = 2.0;
/// For this many fixes in a row, over at least this time: receivers may give several fixes a second.
int constexpr kDepartureFixes = 3;
double constexpr kDepartureMinSec = 1.9;
/// Closer than this, the car is back on the route.
double constexpr kDepartureBackM = 10.0;

struct DepartureFix
{
  /// Horizontal accuracy in metres, 0 or less when unknown.
  double m_accuracyM = 0.0;
  /// Negative when unknown.
  double m_speedMpS = -1.0;
  double m_timestampSec = 0.0;
  /// Distance from the fix to the route.
  double m_fromRouteM = 0.0;
};

/// Fed with every fix of a followed route.
class DepartureDetector
{
public:
  /// \returns true when |fix| can tell something: only then is the distance to the closest road worth reading.
  static bool IsWorthChecking(DepartureFix const & fix);

  /// \param otherRoadM is the distance to the closest road in the direction of travel, negative when there is none.
  /// \returns true when the car has left the route, until it is back on it or Reset() is called.
  bool OnFix(DepartureFix const & fix, double otherRoadM);
  bool HasLeft() const { return m_left; }
  void Reset();

private:
  int m_fixes = 0;
  double m_sinceSec = 0.0;
  double m_lastFromRouteM = 0.0;
  bool m_left = false;
};
}  // namespace volt
}  // namespace routing
