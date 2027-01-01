#include "routing/volt_departure.hpp"

#include <algorithm>

namespace routing
{
namespace volt
{
bool DepartureDetector::IsWorthChecking(DepartureFix const & fix)
{
  return fix.m_accuracyM > 0.0 && fix.m_accuracyM <= kDepartureMaxAccuracyM &&
         fix.m_speedMpS >= kDepartureMinSpeedMpS &&
         fix.m_fromRouteM >= std::max(kDepartureFromRouteM, kDepartureFromRouteByAccuracy * fix.m_accuracyM);
}

bool DepartureDetector::OnFix(DepartureFix const & fix, double otherRoadM)
{
  if (m_left)
  {
    if (fix.m_fromRouteM < kDepartureBackM)
      Reset();
    return m_left;
  }

  bool const onOtherRoad =
      IsWorthChecking(fix) && otherRoadM >= 0.0 && otherRoadM <= kDepartureOtherRoadM &&
      fix.m_fromRouteM - otherRoadM >= std::max(kDepartureMarginM, kDepartureMarginByAccuracy * fix.m_accuracyM);
  // Coming back to the route: a wide bend, or a GPS error that fades.
  bool const comesBack = m_fixes > 0 && fix.m_fromRouteM < m_lastFromRouteM - 1.0;
  if (!onOtherRoad || comesBack)
  {
    Reset();
    return false;
  }

  if (m_fixes++ == 0)
    m_sinceSec = fix.m_timestampSec;
  m_lastFromRouteM = fix.m_fromRouteM;
  m_left = m_fixes >= kDepartureFixes && fix.m_timestampSec - m_sinceSec >= kDepartureMinSec;
  return m_left;
}

void DepartureDetector::Reset()
{
  *this = {};
}
}  // namespace volt
}  // namespace routing
