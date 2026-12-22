#include "map/map_context_tracker.hpp"

#include "platform/measurement_utils.hpp"

#include <utility>

namespace
{
double constexpr kFastEnterKmPH = 85.0;
double constexpr kFastLeaveKmPH = 65.0;
// A ramp or an overtaking is not a change of road.
double constexpr kRoadChangeSec = 8.0;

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
  m_context = {.m_energy = m_context.m_energy};
  m_roadChangeSinceSec.reset();
}

void MapContextTracker::Update(Sample const & sample)
{
  m_context.m_isNavigating = true;

  m_context.m_isNearDestination =
      sample.m_distanceToEndM <= (m_context.m_isNearDestination ? kFarFromDestinationM : kNearDestinationM);

  // A traffic jam does not turn a motorway into a street.
  double const threshold = m_context.m_isFastRoad ? kFastLeaveKmPH : kFastEnterKmPH;
  bool const isFast = sample.m_isMotorway || measurement_utils::MpsToKmph(sample.m_speedMps) >= threshold;
  if (isFast == m_context.m_isFastRoad)
  {
    m_roadChangeSinceSec.reset();
    return;
  }

  if (!m_roadChangeSinceSec)
    m_roadChangeSinceSec = sample.m_timeSec;
  else if (sample.m_timeSec - *m_roadChangeSinceSec >= kRoadChangeSec)
  {
    m_context.m_isFastRoad = isFast;
    m_roadChangeSinceSec.reset();
  }
}
