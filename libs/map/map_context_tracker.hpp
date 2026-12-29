#pragma once

#include "drape_frontend/map_context.hpp"

#include <optional>

// Volt: turns the noisy values of a trip into a map context that changes rarely, because each change makes the map read
// the visible tiles again.
class MapContextTracker
{
public:
  struct Sample
  {
    double m_timeSec = 0.0;  // Monotonic.
    double m_speedMps = -1.0;
    bool m_isMotorway = false;
    double m_speedLimitKmPH = 0.0;  // Not positive when unknown.
    double m_distanceToEndM = 0.0;
  };

  void SetEnergy(df::VehicleEnergy energy) { m_context.m_energy = energy; }
  void SetAppDrawsChargers(bool draws) { m_context.m_appDrawsChargers = draws; }
  void SetHouseNumbers(std::shared_ptr<std::vector<FeatureID> const> houseNumbers);

  void StopNavigation();
  void Update(Sample const & sample);

  df::MapContext const & GetContext() const { return m_context; }

private:
  df::MapContext m_context;
  df::RoadContext GetWantedRoad(Sample const & sample) const;

  // Since when the vehicle asks for m_wantedRoad instead of the current one.
  std::optional<double> m_roadChangeSinceSec;
  df::RoadContext m_wantedRoad = df::RoadContext::City;
};
