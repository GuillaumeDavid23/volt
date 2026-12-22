#pragma once

#include "indexer/feature_decl.hpp"

#include "geometry/point2d.hpp"

#include <string>
#include <string_view>
#include <vector>

class DataSource;

// Volt: house numbers come back on the map only along the street of a destination chosen by its exact address.
namespace destination_street
{
// "12 bis Rue de la Paix, 80000 Amiens" -> "Rue de la Paix". Empty when |text| has no part with a house number.
// A result may still be a wrong guess ("3 Brasseurs"), so it is to be matched with real streets.
std::string GetStreetOfAddress(std::string_view text);

// Sorted ids of the features with a house number on the street of |address| near |destination|.
// Empty when |address| has no house number or its street is not on the map there.
std::vector<FeatureID> FindHouseNumbers(DataSource const & dataSource, m2::PointD const & destination,
                                        std::string_view address);
}  // namespace destination_street
