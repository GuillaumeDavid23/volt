#include "routing/volt_car_park.hpp"

namespace routing
{
namespace volt
{
bool CarParkDetector::IsWorthChecking(CarParkFix const & fix)
{
  return fix.m_accuracyM > 0.0 && fix.m_accuracyM <= kCarParkMaxAccuracyM && fix.m_speedMpS >= kCarParkMinSpeedMpS &&
         fix.m_speedMpS <= kCarParkMaxSpeedMpS;
}

void CarParkDetector::OnFix(CarParkFix const & fix, RoadsAround const * roads)
{
  if (m_routeSec < 0.0)
    m_routeSec = fix.m_timestampSec;

  if (fix.m_speedMpS > kCarParkMaxSpeedMpS)
  {
    m_inside = false;
    m_fixes = 0;
    return;
  }
  if (!roads || !IsWorthChecking(fix))
    return;

  auto const isCloser = [](double a, double b) { return a >= 0.0 && (b < 0.0 || a + kCarParkMarginM <= b); };
  bool const streetNear = roads->m_streetM >= 0.0 && roads->m_streetM <= kCarParkStreetM;
  bool const onStreet = roads->m_streetAlongM >= 0.0 && roads->m_streetAlongM <= kCarParkStreetM &&
                        isCloser(roads->m_streetAlongM, roads->m_serviceM);
  bool const offStreet = !streetNear || isCloser(roads->m_serviceM, roads->m_streetM);
  if (m_inside ? !onStreet : !offStreet)
  {
    m_fixes = 0;
    return;
  }

  if (m_fixes++ == 0)
    m_sinceSec = fix.m_timestampSec;
  if (m_fixes >= kCarParkFixes && fix.m_timestampSec - m_sinceSec >= kCarParkMinSec)
  {
    m_inside = !m_inside;
    m_fixes = 0;
  }
}

bool CarParkDetector::MayRebuild(double timestampSec, double fromRouteM) const
{
  if (!m_inside || m_routeSec < 0.0)
    return true;
  return timestampSec - m_routeSec >= (fromRouteM >= kCarParkFarM ? kCarParkFarRouteSec : kCarParkRouteSec);
}
}  // namespace volt
}  // namespace routing
