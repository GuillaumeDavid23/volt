#pragma once

#include "drape_frontend/route_shape.hpp"

#include <cstdint>
#include <string>
#include <vector>

namespace volt
{
// Experimental energy coloring of the active car route (off by default). Classes and bands come from
// fr.hexoria.volt.ev.trip.EnergyColoring (android/libs/ev): the engine only draws them.
enum class EnergyBandClass : uint8_t
{
  Comfortable = 0,
  NearReserve = 1,
  BelowReserve = 2,
};

// A stretch of the route in metres from its beginning (router distances).
struct EnergyBand
{
  double m_startM = 0.0;
  double m_endM = 0.0;
  EnergyBandClass m_class = EnergyBandClass::Comfortable;

  bool operator==(EnergyBand const & b) const = default;
};

extern std::string const kRouteEnergyNearReserveColor;
extern std::string const kRouteEnergyBelowReserveColor;

// Bands from the flat [startM, endM, class, ...] form the apps pass; empty when the form is not well formed.
std::vector<EnergyBand> EnergyBandsFromFlat(std::vector<double> const & flat);

// Gives |subroute| one style per run of segments of the same class (the transit mechanism: SubrouteStyle indices on
// the polyline). |segmentEndM| holds the distance from the route beginning to the end of each polyline segment, so
// segment i joins polyline points i and i + 1. A segment takes the class of the band containing its end; segments
// outside every band keep the normal route color. Returns false and leaves |subroute| unchanged without bands.
bool ApplyEnergyStyles(std::vector<double> const & segmentEndM, std::vector<EnergyBand> const & bands,
                       df::Subroute & subroute);
}  // namespace volt
