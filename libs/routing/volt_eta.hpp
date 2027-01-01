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

// Time lost at a toll plaza that the speeds of the roads do not hold, in seconds: 30.5 s lost in median on 57
// public GPS traces through 10 plazas of the Somme, the Pas-de-Calais and the Nord against 5 s in the model on the
// same plazas (docs/volt/ETA.md, "Gares de péage").
double constexpr kTollPlazaS = 25.0;

// Indexes of the segments where the route passes a toll plaza: it enters or leaves the tolled roads. A gap of
// less than |kTollGapM| in the toll tag is not a plaza; nor are the start and the finish of the route.
double constexpr kTollGapM = 1000.0;
std::vector<size_t> TollPlazaPassages(std::vector<RouteSegment> const & segments);

// ETA only: a motorway segment is not driven faster than the measured mean speed for its limit. The model
// (limit x 0.93, car_model_coefs.hpp) gives 121 km/h on a 130 road where cars drive 114 on average. Route
// weights, hence the route choice, are not changed. Each segment keeps the seconds added up to it
// (RouteSegment::GetVoltEtaExtraSec) so that the energy profile still sees the model's cruise speed.
// |time| (> 0) picks conditional limits, as GetSpeedLimit. Each toll plaza passage adds kTollPlazaS too.
void ApplyMeasuredMotorwaySpeeds(std::vector<RouteSegment> & segments, time_t time);
}  // namespace volt
}  // namespace routing
