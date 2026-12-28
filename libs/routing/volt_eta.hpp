#pragma once

#include <ctime>
#include <optional>
#include <vector>

namespace routing
{
class RouteSegment;

namespace volt
{
// Mean free-flow speed of cars measured on French motorways for a posted limit, in km/h, or none when not
// measured. Source: ONISR, Observatoire des vitesses, résultats 2024, cars ("véhicules de tourisme"), day and
// night together: 114.3 km/h on 130 km/h motorways, 99.2 km/h on 110 km/h motorways (docs/volt/ETA.md).
std::optional<double> MeasuredMotorwaySpeedKmPH(double limitKmPH);

// ETA only: a motorway segment is not driven faster than the measured mean speed for its limit. The model
// (limit x 0.93, car_model_coefs.hpp) gives 121 km/h on a 130 road where cars drive 114 on average. Route
// weights, hence the route choice, are not changed. Each segment keeps the seconds added up to it
// (RouteSegment::GetVoltEtaExtraSec) so that the energy profile still sees the model's cruise speed.
// |time| (> 0) picks conditional limits, as GetSpeedLimit.
void ApplyMeasuredMotorwaySpeeds(std::vector<RouteSegment> & segments, time_t time);
}  // namespace volt
}  // namespace routing
