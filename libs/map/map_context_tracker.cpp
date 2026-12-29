#include "map/map_context_tracker.hpp"

#include "platform/measurement_utils.hpp"

#include <utility>

namespace
{
double constexpr kFastEnterKmPH = 85.0;
double constexpr kFastLeaveKmPH = 65.0;
// Without a speed limit in the map. The limits of the French towns are at most 50 km/h, or 70 on a few avenues.
double constexpr kCountryEnterKmPH = 65.0;
double constexpr kCountryLeaveKmPH = 50.0;
double constexpr kMaxCityLimitKmPH = 50.0;
// A ramp or an overtaking is not a change of road.
double constexpr kRoadChangeSec = 8.0;
// Longer than a stop at a light or behind a tractor.
double constexpr kSlowerRoadChangeSec = 25.0;

double constexpr kNearDestinationM = 800.0;
// Higher than the first one to survive a detour around the block.
double constexpr kFarFromDestinationM = 1500.0;
}  // namespace

void MapContextTracker::SetHouseNumbers(std::shared_ptr<std::vector<FeatureID> const> houseNumbers)
{
  m_context.m_houseNumbers = std::move(houseNumbers);
}

void MapContextTracker::StopNavigation()
{
  m_context = {.m_energy = m_context.m_energy, .m_appDrawsChargers = m_context.m_appDrawsChargers};
  m_roadChangeSinceSec.reset();
}

void MapContextTracker::Update(Sample const & sample)
{
  m_context.m_isNavigating = true;

  m_context.m_isNearDestination =
      sample.m_distanceToEndM <= (m_context.m_isNearDestination ? kFarFromDestinationM : kNearDestinationM);

  auto const wanted = GetWantedRoad(sample);
  if (wanted == m_context.m_road)
  {
    m_roadChangeSinceSec.reset();
    return;
  }

  if (!m_roadChangeSinceSec || wanted != m_wantedRoad)
  {
    m_wantedRoad = wanted;
    m_roadChangeSinceSec = sample.m_timeSec;
    return;
  }

  // The map knows the limit, the speed is only a guess.
  bool const isGuessOfSlowerRoad = wanted == df::RoadContext::City && sample.m_speedLimitKmPH <= 0.0;
  if (sample.m_timeSec - *m_roadChangeSinceSec >= (isGuessOfSlowerRoad ? kSlowerRoadChangeSec : kRoadChangeSec))
  {
    m_context.m_road = wanted;
    m_roadChangeSinceSec.reset();
  }
}

df::RoadContext MapContextTracker::GetWantedRoad(Sample const & sample) const
{
  using df::RoadContext;
  // A traffic jam does not turn a motorway into a street.
  if (sample.m_isMotorway)
    return RoadContext::Fast;

  double const speed = measurement_utils::MpsToKmph(sample.m_speedMps);
  if (speed >= (m_context.m_road == RoadContext::Fast ? kFastLeaveKmPH : kFastEnterKmPH))
    return RoadContext::Fast;
  if (sample.m_speedLimitKmPH > 0.0)
    return sample.m_speedLimitKmPH > kMaxCityLimitKmPH ? RoadContext::Country : RoadContext::City;
  return speed >= (m_context.m_road == RoadContext::City ? kCountryEnterKmPH : kCountryLeaveKmPH) ? RoadContext::Country
                                                                                                  : RoadContext::City;
}
