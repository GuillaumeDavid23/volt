#pragma once

// VoltNav Places packs: regional SQLite FTS5 files of shops and points of interest built from
// non-OSM open data (Overture Maps Places, SIRENE) by tools/volt/places/build_pack.py.
// Schema and licences: docs/volt/PLACES_PACK_FORMAT.md. No Android or iOS dependency.

#include "geometry/latlon.hpp"

#include <cstdint>
#include <list>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

struct sqlite3;

namespace search
{
namespace volt
{
// Distance at which a place's score is halved.
double constexpr kDistanceHalfScoreKm = 25.0;

// Search folding, identical to fold() in tools/volt/places/build_pack.py: lower case, no diacritics,
// punctuation and symbols to spaces, single spaces, and "st"/"ste" expanded to "saint"/"sainte".
std::string FoldForSearch(std::string_view s);
std::vector<std::string> SplitTokens(std::string const & folded);

double JaroWinkler(std::string_view a, std::string_view b);

// Mean, over the query tokens, of the best similarity with a text token: 1 when equal, 0.9 when the
// text token starts with the query token, Jaro-Winkler (>= 0.84) for query tokens of 4+ characters and a text token
// at most one letter longer or shorter.
double TokenScore(std::vector<std::string> const & queryTokens, std::vector<std::string> const & textTokens);

// Text score of a place for the search and the merge with the map's results, the same on both sides:
// 0.6 × all its words (name, town, category or type, address) + 0.4 × its name and category alone, the name part
// measured without the query words that name its town. "carrefour fruges" then needs "carrefour" in the name:
// « Fruges Carrosserie » no longer passes for it because the town is in its name.
double PlaceTextScore(std::vector<std::string> const & queryTokens, std::vector<std::string> const & nameTokens,
                      std::vector<std::string> const & townTokens, std::vector<std::string> const & otherTokens);

// Factor for a place whose town the query names only as a neighbour: "banque hesdin" names Hesdin-la-Forêt (the word
// leads the town's name) but not Auchy-lès-Hesdin or a "Rue d'Hesdin" elsewhere (the word comes later). 1 when the
// query names none of its towns. Each part is one comma-separated piece of an address, folded and split.
double constexpr kNeighbourTownFactor = 0.8;
// Factor for a place outside the town that ends the query, known by the national index ("carrefour roye" typed: the
// Carrefour of Amiens comes after those of Roye). 1 without an index or when the query names no town at its end.
double constexpr kOtherTownFactor = 0.7;
double OtherTownFit(std::vector<std::string> const & queryTokens, std::vector<std::string> const & placeTokens);
double TownFit(std::vector<std::string> const & queryTokens, std::vector<std::vector<std::string>> const & townParts);

// True if two folded names designate the same place (equal, close spelling, inclusion or shared words).
bool NamesMatch(std::string const & foldedA, std::string const & foldedB);

/// The app's language, two letters ("en"), for the texts shown with pack results.
std::string AppLanguage();

enum class UiText
{
  Unverified,  // "to be checked"
  Commune,
  Address,
};
/// |id| in |lang|; empty when not translated (the pack's own text is shown then).
std::string_view Translate(UiText id, std::string const & lang);

struct Place
{
  int64_t m_id = 0;
  std::string m_stableId;  // "ov:<Overture GERS id>" or "sirene:<SIRET>".
  std::string m_name;
  std::string m_group;         // Navigation group (restauration, alimentation...).
  std::string m_label;         // Category, in the pack language: matched by the query.
  std::string m_displayLabel;  // The category shown: in the app's language when the pack has it, else m_label.
  std::string m_address;
  std::string m_city;
  std::string m_sources;  // Provider names, e.g. "Overture (meta) + SIRENE".
  std::vector<std::string> m_otherNames;
  ms::LatLon m_latLon;
  double m_confidence = -1.0;  // Overture confidence, -1 if none.
  uint32_t m_flags = 0;        // See kFlag* below.
  int64_t m_updated = 0;       // Unix time of the most recent source update.
};

uint32_t constexpr kFlagConfirmedBySirene = 2;
uint32_t constexpr kFlagLowConfidence = 4;
uint32_t constexpr kFlagSireneOnly = 8;

// A commune named in the query ("carrefour roye"): its places within kTownReadingRadiusKm, at half score at
// kTownReadingHalfScoreKm from its centre (see PlacesIndex::Search, ScoreNativeResult).
double constexpr kTownReadingHalfScoreKm = 4.0;
double constexpr kTownReadingRadiusKm = 8.0;
// Places found around the user only, out of the commune a query names (see PlacesIndex::Search).
double constexpr kOutOfNamedTownFactor = 0.5;
// Text score from which a place answers what is asked (merge, town reading).
double constexpr kMinPlaceTextScore = 0.75;

struct ScoredPlace
{
  Place m_place;
  double m_textScore = 0.0;  // 0..1, how well the query matches the names.
  double m_score = 0.0;      // Text score with the distance penalty.
  double m_distanceM = -1.0;
  std::string m_region;
  std::string m_unverifiedLabel;  // Pack text ("to be checked") for a place SIRENE does not confirm, else empty.
  std::string m_packLanguage;     // Language of the pack's texts ("fr").
  std::string m_openingHours;     // OSM opening_hours of the place (places-osm layer), empty when unknown.
  // How well the name supports the category the place was found by (CategoryNameFactor), 1 if fully.
  double m_categoryFactor = 1.0;
  // Unconfirmed place whose name names another commune, far from where the source puts it: likely misplaced.
  bool m_doubtfulPosition = false;
  // Found in the town the query names ("parking <town>"), the thing asked being there.
  bool m_inNamedTown = false;
  bool m_categoryAsked = false;   // Of the category asked for in a town, and nothing else ("parking lyon").
  bool m_ofCategoryWord = false;  // Found as a place of the category the query names, in a town or not.
};

// Score factors of a weak category answer and of a doubtful position: still found, below the sound ones.
double constexpr kWeakCategoryFactor = 0.35;
// A service named after the category but not the place itself ("Day Hospital Psychiatrie", "Unité de soins").
double constexpr kSecondaryCategoryFactor = 0.6;
double constexpr kDoubtfulPositionFactor = 0.2;
double constexpr kDoubtfulPositionKm = 5.0;
// In a typed town, a place named only by its kind (« Parking ») is ordered as if this much farther: a named one
// within about 1 km goes before such a place 100 m away (scores at kTownReadingHalfScoreKm).
double constexpr kNamedOnlyByCategoryInTownFactor = 0.8;

// Whether the folded words of a place's own names support its pack category. Only categories that sources fill
// too broadly are checked (a hospital category holding care homes, surgeries and insurers); others always are.
// « Parking » and nothing else: one of many the list cannot tell apart.
bool NamedOnlyByItsCategory(Place const & p);

// 1 when the main name starts with the category ("Centre Hospitalier…", "Clinique…"), kSecondaryCategoryFactor when
// it only contains it, kWeakCategoryFactor when only another name (the legal entity of a service) or none does.
double CategoryNameFactor(std::string const & category, std::vector<std::string> const & mainTokens,
                          std::vector<std::string> const & allTokens);

// A commune of a pack (schema 2), to read "parking Houdain" as a category around a town.
struct Commune
{
  std::string m_folded;
  ms::LatLon m_center;
  int64_t m_population = 0;
};

// Text score of a place found by its category ("aire de jeux", "se garer"): as good as its name typed.
double constexpr kCategoryMatchScore = 0.95;
double constexpr kGenericRadiusM = 8000.0;
double constexpr kGenericFarRadiusM = 40000.0;

class Pack
{
public:
  static int constexpr kSchemaVersion = 2;
  /// Schema 2 only adds tables and columns to schema 1 (docs/volt/places/INTEGRATION.md): both are read.
  static int constexpr kMinSchemaVersion = 1;

  // Opens a pack read-only. Returns nullptr if the file is not a readable pack of a supported schema.
  static std::unique_ptr<Pack> Open(std::string const & path);
  ~Pack();

  std::string const & GetPath() const { return m_path; }
  std::string const & GetRegion() const { return m_region; }
  /// "places" (core) or "places-osm" (OpenStreetMap layer, ODbL: its own places and attributes of the core's).
  std::string const & GetKind() const { return m_kind; }
  std::vector<Commune> const & GetCommunes() const { return m_communes; }
  /// Category ids by folded word or phrase ("se garer" -> mobility.parking), from the pack's catword table.
  std::map<std::string, std::vector<std::string>> const & GetCategoryWords() const { return m_categoryWords; }
  /// The places of these categories within radiusM of center, nearest first.
  std::vector<ScoredPlace> SearchCategory(std::vector<std::string> const & categories, std::string const & phrase,
                                          ms::LatLon const & center, double radiusM, size_t maxResults) const;
  /// An attribute of a place by its stable id ("opening_hours"), empty when the pack has none.
  std::string GetAttribute(std::string const & stableId, std::string const & key) const;
  std::string const & GetGenerated() const { return m_generated; }
  /// What pairs a core with its OpenStreetMap layer: meta.build, else version and source date; none up to q3g.
  std::optional<std::string> GetIdentity() const;
  std::string const & GetAttribution() const { return m_attribution; }
  std::string const & GetUnverifiedLabel() const { return m_unverifiedLabel; }
  size_t GetPlacesCount() const { return m_placesCount; }
  std::map<std::string, std::string> const & GetSynonyms() const { return m_synonyms; }

  // Candidates for the folded query variants, scored and sorted, at most |maxResults|.
  std::vector<ScoredPlace> Search(std::vector<std::string> const & foldedVariants,
                                  std::optional<ms::LatLon> const & pivot, size_t maxResults) const;

private:
  Pack() = default;
  bool Load(std::string const & path);
  std::vector<ScoredPlace> Score(std::vector<int64_t> const & ids, std::vector<std::string> const & variants,
                                 std::optional<ms::LatLon> const & pivot, size_t maxResults) const;
  void CollectIds(std::string const & table, std::string const & match, int limit, std::vector<int64_t> & ids) const;

  sqlite3 * m_db = nullptr;
  mutable std::mutex m_mutex;
  std::string m_path;
  std::string m_region;
  std::string m_kind;
  std::string m_build;
  std::string m_version;
  std::string m_sourceDate;
  bool m_hasAttributes = false;
  std::string m_language = "fr";  // meta.lang; packs up to q3g are French.
  // Category id -> language -> label (schema 2).
  std::map<std::string, std::map<std::string, std::string>> m_categoryLabels;
  std::string m_generated;
  std::string m_attribution;
  std::string m_unverifiedLabel;
  size_t m_placesCount = 0;
  std::vector<Commune> m_communes;
  std::map<std::string, std::vector<std::string>> m_categoryWords;
  std::map<std::string, std::string> m_synonyms;  // Folded variant -> folded brand name.
};

// Loaded packs, shared by every search. Thread-safe.
class PlacesIndex
{
public:
  static PlacesIndex & Instance();

  // Loads a pack; a pack already loaded for the same region and kind is replaced. Returns false if unreadable.
  bool AddPack(std::string const & path);
  // Loads every *.sqlite pack of |dir|; an OpenStreetMap layer only with the core of its region and build.
  // Returns the number of packs loaded.
  size_t LoadDirectory(std::string const & dir);
  void Clear();

  bool IsEmpty() const;
  std::vector<std::string> GetRegions() const;
  std::vector<std::shared_ptr<Pack const>> GetPacks() const;

  // Results are kept for the last kCacheSize searches (same query, pivot within a few hundred metres, same day),
  // until a pack is loaded or removed: a query typed again or a letter erased costs nothing.
  std::vector<ScoredPlace> Search(std::string const & query, std::optional<ms::LatLon> const & pivot,
                                  size_t maxResults) const;

  static size_t constexpr kCacheSize = 32;

private:
  std::vector<ScoredPlace> SearchUncached(std::string const & query, std::optional<ms::LatLon> const & pivot,
                                          size_t maxResults) const;
  // Replaces the pack of the same region and kind. Needs m_mutex.
  void Insert(std::shared_ptr<Pack> pack);

  mutable std::mutex m_mutex;
  std::vector<std::shared_ptr<Pack>> m_packs;
  mutable std::list<std::pair<std::string, std::vector<ScoredPlace>>> m_cache;  // Most recent first.
};
}  // namespace volt
}  // namespace search
