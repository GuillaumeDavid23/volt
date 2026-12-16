#include "routing/volt_arrival.hpp"

#include "geometry/mercator.hpp"

namespace routing
{
namespace volt
{
bool IsArrivedNearDestination(m2::PointD const & position, m2::PointD const & destination, double speedMpS)
{
  double const distM = mercator::DistanceOnEarth(position, destination);
  if (distM <= kArrivalRadiusM)
    return true;
  return speedMpS >= 0.0 && speedMpS < kArrivalStoppedSpeedMpS && distM <= kArrivalStoppedRadiusM;
}
}  // namespace volt
}  // namespace routing
