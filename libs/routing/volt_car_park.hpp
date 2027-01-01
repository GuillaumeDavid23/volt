#pragma once

namespace routing
{
namespace volt
{
// VoltNav: a car looking for the way out of a car park leaves its route at every aisle. A new route each time changes
// its mind about the exit every few seconds, and says so. Inside a car park the route is kept and replaced rarely;
// back on a street, the usual rules apply at once.
// A car park is told by the roads of the map: the closest one is a service road (aisles, driveways), or the car drives
// where the map has no road at all. Speed alone proves nothing: a street in town is driven as slowly.

/// Less precise fixes prove nothing.
double constexpr kCarParkMaxAccuracyM = 20.0;
/// Faster (about 30 km/h), the car is not in a car park.
double constexpr kCarParkMaxSpeedMpS = 8.5;
/// Slower, the car waits: at a barrier, in its space, at a red light. Neither proves anything new.
double constexpr kCarParkMinSpeedMpS = 1.0;
/// Closer to a street than this, the car can be on it.
double constexpr kCarParkStreetM = 12.0;
/// The street (or the aisle) has to be closer than the other one by this much.
double constexpr kCarParkMarginM = 3.0;
/// Proofs in a row, over at least this time: receivers may give several fixes a second.
int constexpr kCarParkFixes = 3;
double constexpr kCarParkMinSec = 1.9;

/// A route is kept this long inside a car park...
double constexpr kCarParkRouteSec = 60.0;
/// ...or only this long once the car is this far from it: large area, or a service road that leads elsewhere.
double constexpr kCarParkFarRouteSec = 20.0;
double constexpr kCarParkFarM = 200.0;
/// Farther from the route than this, a car in a car park is not drawn on it: it would jump to the street beside.
double constexpr kCarParkBesideRouteM = 20.0;

/// Distances from a position to the closest roads of each kind, negative when there is none around.
struct RoadsAround
{
  double m_serviceM = -1.0;
  double m_streetM = -1.0;
  /// The closest street in the direction of travel. The same as |m_streetM| when the direction is unknown.
  double m_streetAlongM = -1.0;
};

struct CarParkFix
{
  /// Horizontal accuracy in metres, 0 or less when unknown.
  double m_accuracyM = 0.0;
  /// Negative when unknown.
  double m_speedMpS = -1.0;
  double m_timestampSec = 0.0;
};

class CarParkDetector
{
public:
  /// \returns true when the roads around |fix| are worth reading.
  static bool IsWorthChecking(CarParkFix const & fix);

  /// |roads| is null when they were not read: speed only.
  void OnFix(CarParkFix const & fix, RoadsAround const * roads);
  bool IsInside() const { return m_inside; }

  /// Another route is followed from the next fix on.
  void OnNewRoute() { m_routeSec = -1.0; }
  /// \returns true when a car |fromRouteM| away from its route gets another one.
  bool MayRebuild(double timestampSec, double fromRouteM) const;

  void Reset() { *this = {}; }

private:
  bool m_inside = false;
  /// Fixes in a row that prove the opposite of |m_inside|.
  int m_fixes = 0;
  double m_sinceSec = 0.0;
  /// The first fix with the present route, negative before it.
  double m_routeSec = -1.0;
};
}  // namespace volt
}  // namespace routing
