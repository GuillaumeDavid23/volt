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

std::vector<size_t> TollPlazaPassages(std::vector<RouteSegment> const & segments)
{
  // Toll runs as [first, end) segment indexes, the short gaps joined.
  std::vector<std::pair<size_t, size_t>> runs;
  double prevDistM = 0.0;
  double lastTollEndM = 0.0;
  for (size_t i = 0; i < segments.size(); ++i)
  {
    auto const & s = segments[i];
    double const startM = prevDistM;
    prevDistM = s.GetDistFromBeginningMeters();
    if (!s.GetSegment().IsRealSegment() || !s.GetRoadTypes().Has(RoutingOptions::Road::Toll))
      continue;
    if (!runs.empty() && startM - lastTollEndM < kTollGapM)
      runs.back().second = i + 1;
    else
      runs.emplace_back(i, i + 1);
    lastTollEndM = prevDistM;
  }

  auto const noRealSegment = [&segments](size_t from, size_t to)
  {
    for (size_t j = from; j < to; ++j)
      if (segments[j].GetSegment().IsRealSegment())
        return false;
    return true;
  };
  std::vector<size_t> passages;
  for (auto const & [first, end] : runs)
  {
    // A route starting or ending on tolled roads passes no plaza there.
    if (!noRealSegment(0, first))
      passages.push_back(first);
    if (!noRealSegment(end, segments.size()))
      passages.push_back(end);
  }
  return passages;
}

void ApplyMeasuredMotorwaySpeeds(std::vector<RouteSegment> & segments, time_t time)
{
  auto const plazas = TollPlazaPassages(segments);
  size_t nextPlaza = 0;
  size_t index = 0;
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
    if (nextPlaza < plazas.size() && plazas[nextPlaza] == index)
    {
      extraS += kTollPlazaS;
      ++nextPlaza;
    }
    ++index;
    s.SetVoltEtaExtra(oldS + extraS, extraS);
  }
}
}  // namespace routing::volt
