#pragma once

// VoltNav national index (places-index-<country>.sqlite, built by the Places pipeline, NATIONAL_INDEX.md): every
// commune, delegated commune and département with its folded names, centre and population, independent of the
// detailed maps. The engine reads it before querying the maps: the towns a query names (in full or by the prefix being
// typed) tell which maps to search, so "carrefour roy" reaches Royan without reading every map of the country.
// Countries add rows (ISO 3166 codes), not columns. No Android or iOS dependency.

#include "geometry/latlon.hpp"

#include <cstdint>
#include <mutex>
#include <optional>
#include <string>
#include <vector>

namespace search
{
namespace volt
{
struct NamedArea
{
  std::string m_folded;  // "hesdin la foret"
  std::string m_name;    // "Hesdin-la-Forêt"
  std::string m_dep;     // "62", empty for a département itself
  ms::LatLon m_center;
  int64_t m_population = 0;
};

// Meta of an index file, for the data manager (version = generation date).
struct NationalIndexInfo
{
  std::string m_country;
  std::string m_generated;
  std::string m_attribution;
  size_t m_names = 0;
};

// A query read as "what" + "in which commune": "carrefour roye" → rest "carrefour", Roye. Every commune of that name
// (homonyms) is kept; the reading only adds a score near them, it never replaces the reading from the user.
struct TownReading
{
  std::vector<std::string> m_rest;
  std::string m_town;  // Folded, as found (the corrected spelling for a typing error).
  std::vector<ms::LatLon> m_centers;
  std::string m_typed;  // The word as typed when it was corrected, empty otherwise.
};

// One insertion, deletion, substitution or swap of two neighbours between a and b.
bool OneEdit(std::string_view a, std::string_view b);

class NationalIndex
{
public:
  /// Meta of an index file without loading it; nullopt for another kind of file.
  static std::optional<NationalIndexInfo> Inspect(std::string const & path);

  static NationalIndex & Instance();

  // Loads an index file (kind places-index); rows of another country are added. Returns false if unreadable.
  bool Add(std::string const & path);
  // Loads the index files among the *.sqlite files of a directory, the other packs are skipped.
  size_t LoadDirectory(std::string const & dir);
  void Clear();
  bool IsEmpty() const;

  /// Centres of the areas the folded query tokens name, the most populated first, at most maxPerPhrase for each run
  /// of words. A run names an area when it is its whole name or begins it ("hesdin" → Hesdin-la-Forêt); the last
  /// token, being typed, also matches as a prefix from 2 letters ("roy" → Royan, Roye), exactly below ("eu" → Eu).
  /// Runs of small words alone ("le", "de la") name nothing.
  std::vector<ms::LatLon> MatchAreas(std::vector<std::string> const & tokens, bool lastIsPrefix,
                                     size_t maxPerPhrase) const;

  /// Areas whose whole name ends the query ("carrefour royan" → Royan, "lidl hesdin la foret"), the longest name
  /// first, then the most populated: the town the user asks for, whose map can be offered when not downloaded.
  std::vector<NamedArea> AreasEndingQuery(std::vector<std::string> const & tokens, size_t max) const;

  /// Communes whose folded name begins with the folded phrase ("ami" → Amiens, Amy…), those of that whole name first,
  /// then the most populated.
  /// Départements are left out.
  std::vector<NamedArea> CommunesStartingWith(std::string const & folded, size_t max) const;

  /// The commune a query names by its last words, else its first words, the longest name first ("lidl hesdin la
  /// foret"); with no such name, one typing error in the last or first word of 6 letters or more when a single commune
  /// of 2 000 people or more, of one word, is one edit away ("leclerc abeville" → Abbeville). Nothing when the query
  /// is only the town, or names none.
  /// With the user's position, a commune of fewer than kFarTownPopulation people counts only within kNearTownKm, and
  /// so does a corrected one: "boulangerie basset" is no typo of Bassens (Gironde), "… (ruines)" not Ruines (Cantal).
  /// With the regions of the installed packs ("FR-80"), a typing error is corrected only towards their communes, as
  /// the reference engine of Places does ("houdin" is Houdain, 62, not Houdan, 78).
  std::optional<TownReading> ReadTown(std::vector<std::string> const & tokens,
                                      std::optional<ms::LatLon> const & user = {},
                                      std::vector<std::string> const & installedRegions = {}) const;

  static int64_t constexpr kFarTownPopulation = 10000;
  static double constexpr kNearTownKm = 150.0;

  /// Whether a folded phrase is the whole name of an area ("roye", "hesdin la foret").
  bool IsAreaName(std::string const & folded) const;

private:
  mutable std::mutex m_mutex;
  std::vector<NamedArea> m_names;  // Sorted by folded name.
};
}  // namespace volt
}  // namespace search
