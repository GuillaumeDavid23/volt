#include "routing/volt_eta.hpp"

#include "routing/route.hpp"
#include "routing/routing_options.hpp"

#include <algorithm>
#include <cmath>

namespace routing::volt
{
std::optional<double> MeasuredMotorwaySpeedKmPH(double limitKmPH)
{
  if (std::abs(limitKmPH - 130.0) < 0.5)
    return 114.3;
  if (std::abs(limitKmPH - 110.0) < 0.5)
    return 99.2;
  return {};
}

void ApplyMeasuredMotorwaySpeeds(std::vector<RouteSegment> & segments, time_t time)
{
  double prevOldS = 0.0;
  double prevDistM = 0.0;
  double extraS = 0.0;
  for (auto & s : segments)
  {
    double const oldS = s.GetTimeFromBeginningSec();
    double const distM = s.GetDistFromBeginningMeters();
    double dtS = oldS - prevOldS;
    double const lenM = distM - prevDistM;
    prevOldS = oldS;
    prevDistM = distM;

    if (s.GetSegment().IsRealSegment() && s.GetRoadTypes().Has(RoutingOptions::Road::Motorway) && lenM > 0.0)
    {
      auto const limit = s.GetSpeedLimit(time);
      if (limit.IsNumeric())
      {
        if (auto const measured = MeasuredMotorwaySpeedKmPH(limit.GetSpeedKmPH()))
        {
          double const minS = lenM / (*measured / 3.6);
          if (dtS < minS)
          {
            extraS += minS - dtS;
            dtS = minS;
          }
        }
      }
    }
    s.SetVoltEtaExtra(oldS + extraS, extraS);
  }
}
}  // namespace routing::volt
