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

  /// Whether a folded phrase is the whole name of an area ("roye", "hesdin la foret").
  bool IsAreaName(std::string const & folded) const;

private:
  mutable std::mutex m_mutex;
  std::vector<NamedArea> m_names;  // Sorted by folded name.
};
}  // namespace volt
}  // namespace search
