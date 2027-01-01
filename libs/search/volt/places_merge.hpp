#pragma once

#include "search/result.hpp"
#include "search/volt/addresses.hpp"
#include "search/volt/national_index.hpp"
#include "search/volt/places.hpp"

#include "geometry/point2d.hpp"

#include <optional>
#include <string>
#include <vector>

namespace search
{
namespace volt
{
// Results of the Places packs merged into the native search results (VoltNav, docs/volt/PLACES_PACK_FORMAT.md):
// a place that duplicates a map feature result (close name, < 100 m) is dropped; the others are inserted
// before the first feature result that scores lower with the same text and distance score, so the
// order of the native results is kept.
size_t constexpr kMaxPlacesInResults = 10;
// "parking <town>" asks for that town's list: its named places may fill more rows.
size_t constexpr kMaxPlacesInNamedTown = 30;

Result MakeResult(ScoredPlace const & place);

// Score of a native result with the Places scoring (text match of name and address, distance penalty). One found by
// its type alone scores typeOnlyFactor before distance.
double ScoreNativeResult(Result const & result, std::vector<std::string> const & queryTokens,
                         std::optional<m2::PointD> const & pivot, std::optional<TownReading> const & town = {},
                         std::vector<uint32_t> const & categoryTypes = {}, double typeOnlyFactor = 1.0);

// Towns whose whole name is the query go first, in the engine's order, when the query is a commune of the national
// index: "Eu" is the town, not « European Netherlands », and "Ham" the Somme town before Hamburg. A name only
// starting with the query keeps its place. From |pivot|, a hamlet (no commune of that name) more than 20 km away
// is not promoted, and comes after the near places named with every word typed (at most fourth).
// The query without its postcode when the rest names a commune of that postcode's département ("le havre 76600"),
// else the query itself.
std::string WithoutPostcodeOfTown(std::string const & query);

void PromoteTownsNamedAsTyped(std::string const & query, Results & results,
                              std::optional<m2::PointD> const & pivot = {});

// Communes of the national index that the whole query names or begins ("ami" → Amiens), as results of their own
// until the engine finds them in a map: the list has a town from the first keystrokes, before any map is read, and
// one even when its map is not downloaded. A whole name goes first; a beginning (3 letters at least) after the first
// three results. At most kMaxTypedCommunes; one the engine already returned (same name within 20 km) is skipped.
size_t constexpr kMaxTypedCommunes = 2;
void AddTypedCommunes(std::string const & query, std::optional<m2::PointD> const & pivot, Results & results);

// category: the query names a category ("wc lillers"), whose map results match by their type, not their name;
// categoryTypes: the types of that category, whose map results the category's words then name.
// A town farther than NationalIndex::kNearTownKm and of fewer than 50 000 people, among the first rows, after the
// near rows named with every word typed that follow it, once the packs are merged.
void KeepFarCommunesAfterNearNames(std::string const & query, std::optional<m2::PointD> const & pivot,
                                   Results & results);

void MergePlaces(std::string const & query, std::vector<ScoredPlace> const & places,
                 std::optional<m2::PointD> const & pivot, Results & results, bool category = false,
                 std::vector<uint32_t> const & categoryTypes = {});
// Address pack results (docs/volt/ADDRESS_PACK_FORMAT.md): only a found house number whose street and commune
// explain the query is merged, first, unless a native result already sits on that address. A street match without
// its number is left to the native search, which knows the streets.
size_t constexpr kMaxAddressesInResults = 2;
double constexpr kMinAddressCoverage = 0.8;
double constexpr kSameAddressDistanceM = 25.0;
// An address scoring this much below the best match is another street: never shown.
double constexpr kMaxAddressScoreGap = 0.5;

Result MakeResult(AddressMatch const & address);
void MergeAddresses(std::vector<AddressMatch> const & addresses, Results & results);
}  // namespace volt
}  // namespace search
