#pragma once

#include <string>

namespace generator
{
// VoltNav: writes the "volt_tags" section (raw OSM tags of road features and road nodes, see indexer/volt_tags.hpp)
// into an existing mwm. Reads the OSM extract the mwm was built from (o5m) and its .osm2ft mapping, so it can be run
// on a finished mwm without rebuilding it.
bool BuildVoltTags(std::string const & mwmPath, std::string const & osmToFeaturePath, std::string const & o5mPath);

// VoltNav: writes the feature_to_osm section (feature id <-> OSM id of the element it comes from) for every feature of
// a country mwm, so external data can be attached by OSM id across map versions.
bool BuildVoltOsmIds(std::string const & mwmPath, std::string const & osmToFeaturePath);
}  // namespace generator
