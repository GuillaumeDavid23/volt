#pragma once

// VoltNav address packs: Base Adresse Nationale streets and house numbers, one SQLite FTS5 file per zone,
// built by tools/volt/addresses/build_ban_pack.py. Format and search steps: docs/volt/ADDRESS_PACK_FORMAT.md
// (the reference search is tools/volt/addresses/search_ban_pack.py). No Android or iOS dependency.

#include "geometry/latlon.hpp"

#include <cstdint>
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
// Folded query tokens with French street type abbreviations expanded ("av" -> "avenue", "bd" -> "boulevard").
std::vector<std::string> AddressTokens(std::string_view query);

struct AddressQuery
{
  std::optional<uint32_t> m_number;
  std::string m_rep;       // "bis", "ter", "quater" or one letter, folded; empty if none.
  std::string m_postcode;  // 5 digits, empty if none.
  std::vector<std::string> m_words;
  // Index in m_words of the first word after the last comma ("12 rue X, Town"): those words name the town first.
  // m_words.size() when the query has no such comma.
  size_t m_townFrom = 0;
};

AddressQuery ParseAddressQuery(std::string_view query);

struct AddressMatch
{
  std::string m_street;  // As written in the BAN.
  std::string m_lieuDit;
  std::string m_city;
  std::string m_postcode;    // Postcodes of the street, space separated.
  std::string m_banId;       // Street (FANTOIR) id, or the address id when the number is found; may be empty.
  std::string m_numberText;  // "12 bis" when the number is found, else empty.
  ms::LatLon m_latLon;
  bool m_numberFound = false;  // False: the point is the street's, never the requested address.
  uint8_t m_positionType = 0;  // BAN position type (1 entrance ... 9 other), 0 for a street.
  double m_score = 0.0;
  double m_coverage = 0.0;  // 0..1, how much of the query (stop words aside) the street and commune explain.
  double m_distanceM = -1.0;
  std::string m_label;  // Pack text for the result type ("Adresse") and provenance.
};

class AddressPack
{
public:
  static int constexpr kSchemaVersion = 1;

  // Opens a pack read-only. Returns nullptr if the file is not an address pack of a supported schema.
  static std::unique_ptr<AddressPack> Open(std::string const & path);
  ~AddressPack();

  std::string const & GetPath() const { return m_path; }
  std::string const & GetRegion() const { return m_region; }
  std::string const & GetGenerated() const { return m_generated; }
  std::string const & GetSourceDate() const { return m_sourceDate; }
  std::string const & GetAttribution() const { return m_attribution; }
  std::string const & GetLabel() const { return m_label; }
  size_t GetAddressesCount() const { return m_addresses; }

  std::vector<AddressMatch> Search(AddressQuery const & query, std::optional<ms::LatLon> const & pivot,
                                   size_t maxResults) const;

private:
  AddressPack() = default;
  bool Load(std::string const & path);
  void CollectIds(std::string const & match, std::vector<int64_t> & ids) const;

  sqlite3 * m_db = nullptr;
  mutable std::mutex m_mutex;
  std::string m_path;
  std::string m_region;
  std::string m_generated;   // Build date of the pack.
  std::string m_sourceDate;  // Date of the source batch, never a field-verification date.
  std::string m_attribution;
  std::string m_label;
  size_t m_addresses = 0;
  std::vector<std::string> m_reps;  // Index -> folded repetition index; [0] is empty.
};

// Loaded address packs, shared by every search. Thread-safe.
class AddressIndex
{
public:
  static AddressIndex & Instance();

  // Loads a pack; a pack already loaded for the same region is replaced. Returns false if unreadable.
  bool AddPack(std::string const & path);
  // Loads the address packs among the *.sqlite files of a directory, the other packs are skipped.
  size_t LoadDirectory(std::string const & dir);
  void Clear();
  bool IsEmpty() const;
  std::vector<std::shared_ptr<AddressPack const>> GetPacks() const;

  std::vector<AddressMatch> Search(std::string_view query, std::optional<ms::LatLon> const & pivot,
                                   size_t maxResults) const;

private:
  mutable std::mutex m_mutex;
  std::vector<std::shared_ptr<AddressPack>> m_packs;
};
}  // namespace volt
}  // namespace search
