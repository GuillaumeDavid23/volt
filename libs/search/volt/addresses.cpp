#include "search/volt/addresses.hpp"

#include "search/volt/places.hpp"

#include "platform/platform.hpp"

#include "geometry/distance_on_sphere.hpp"

#include "base/file_name_utils.hpp"
#include "base/logging.hpp"
#include "base/string_utils.hpp"

#include <algorithm>
#include <cstring>
#include <map>
#include <set>
#include <tuple>

#include <sqlite3.h>

namespace search
{
namespace volt
{
// Names differ from places.cpp: libs/search is built as a unity build.
namespace
{
int constexpr kAddressFtsLimit = 400;
size_t constexpr kAddressMinCandidates = 5;
size_t constexpr kNumberRecordSize = 15;  // uint32 number, uint16 rep, uint8 position type, int32 lat, int32 lon.

std::map<std::string, std::string> const kStreetAbbreviations = {
    {"r", "rue"},        {"av", "avenue"},    {"ave", "avenue"},     {"bd", "boulevard"},    {"bld", "boulevard"},
    {"pl", "place"},     {"ch", "chemin"},    {"che", "chemin"},     {"chem", "chemin"},     {"imp", "impasse"},
    {"rte", "route"},    {"all", "allee"},    {"fg", "faubourg"},    {"fbg", "faubourg"},    {"sq", "square"},
    {"crs", "cours"},    {"qu", "quai"},      {"res", "residence"},  {"lot", "lotissement"}, {"ham", "hameau"},
    {"sent", "sentier"}, {"pass", "passage"}, {"prom", "promenade"}, {"mal", "marechal"},    {"gal", "general"},
    {"pdt", "president"}};

std::set<std::string> const kAddressStopWords = {"de", "du", "des", "la",  "le", "les", "l",
                                                 "d",  "a",  "au",  "aux", "et", "en"};

bool IsDigits(std::string const & s, size_t minLen, size_t maxLen)
{
  return s.size() >= minLen && s.size() <= maxLen &&
         std::all_of(s.begin(), s.end(), [](char c) { return strings::IsASCIIDigit(c); });
}

bool IsRepWord(std::string const & s)
{
  return s == "bis" || s == "ter" || s == "quater" || (s.size() == 1 && s[0] >= 'a' && s[0] <= 'h');
}

bool EditDistanceAtMostOne(std::string const & a, std::string const & b)
{
  if (a.size() == b.size())
  {
    std::vector<size_t> diff;
    for (size_t i = 0; i < a.size() && diff.size() <= 2; ++i)
      if (a[i] != b[i])
        diff.push_back(i);
    if (diff.size() <= 1)
      return true;
    // One transposition of neighbours.
    return diff.size() == 2 && diff[1] == diff[0] + 1 && a[diff[0]] == b[diff[1]] && a[diff[1]] == b[diff[0]];
  }
  auto const & s = a.size() < b.size() ? a : b;
  auto const & l = a.size() < b.size() ? b : a;
  if (l.size() != s.size() + 1)
    return false;
  for (size_t i = 0; i < l.size(); ++i)
    if (l.compare(0, i, s, 0, i) == 0 && l.compare(i + 1, std::string::npos, s, i, std::string::npos) == 0)
      return true;
  return false;
}

// 1 equal (or prefix for the last word being typed), 0.8 one edit for words of 5+ letters, else 0.
double WordMatch(std::string const & q, std::vector<std::string> const & words, bool last)
{
  for (auto const & w : words)
    if (w == q || (last && q.size() >= 2 && w.starts_with(q)))
      return 1.0;
  if (q.size() >= 5)
    for (auto const & w : words)
      if (w.size() >= 4 && EditDistanceAtMostOne(q, w))
        return 0.8;
  return 0.0;
}

std::string AddressColumnText(sqlite3_stmt * stmt, int col)
{
  auto const * text = sqlite3_column_text(stmt, col);
  return text ? reinterpret_cast<char const *>(text) : std::string();
}

class AddressStatement
{
public:
  AddressStatement(sqlite3 * db, char const * sql)
  {
    if (sqlite3_prepare_v2(db, sql, -1, &m_stmt, nullptr) != SQLITE_OK)
    {
      LOG(LWARNING, ("Address pack query failed:", sqlite3_errmsg(db), sql));
      m_stmt = nullptr;
    }
  }
  ~AddressStatement() { sqlite3_finalize(m_stmt); }
  AddressStatement(AddressStatement const &) = delete;
  AddressStatement & operator=(AddressStatement const &) = delete;

  sqlite3_stmt * Get() const { return m_stmt; }
  bool Step() const { return m_stmt && sqlite3_step(m_stmt) == SQLITE_ROW; }

private:
  sqlite3_stmt * m_stmt = nullptr;
};

template <typename T>
T ReadLE(unsigned char const * p)
{
  std::make_unsigned_t<T> v = 0;
  for (size_t i = 0; i < sizeof(T); ++i)
    v |= static_cast<std::make_unsigned_t<T>>(p[i]) << (8 * i);
  return static_cast<T>(v);
}
}  // namespace

std::vector<std::string> AddressTokens(std::string_view query)
{
  auto tokens = SplitTokens(FoldForSearch(query));
  for (auto & t : tokens)
    if (auto const it = kStreetAbbreviations.find(t); it != kStreetAbbreviations.end())
      t = it->second;
  return tokens;
}

AddressQuery ParseAddressQuery(std::string_view query)
{
  AddressQuery q;
  auto const tokens = AddressTokens(query);
  for (size_t i = 0; i < tokens.size(); ++i)
  {
    auto const & t = tokens[i];
    if (q.m_postcode.empty() && IsDigits(t, 5, 5))
    {
      q.m_postcode = t;
    }
    else if (!q.m_number && IsDigits(t, 1, 5))
    {
      uint32_t n = 0;
      if (strings::to_uint(t, n))
        q.m_number = n;
      if (i + 1 < tokens.size() && IsRepWord(tokens[i + 1]))
        q.m_rep = tokens[++i];
    }
    else if (!q.m_number && t.size() >= 2 && strings::IsASCIIDigit(t[0]))
    {
      // "12bis", "3b".
      size_t k = 0;
      while (k < t.size() && strings::IsASCIIDigit(t[k]))
        ++k;
      uint32_t n = 0;
      if (k <= 5 && IsRepWord(t.substr(k)) && strings::to_uint(t.substr(0, k), n))
      {
        q.m_number = n;
        q.m_rep = t.substr(k);
      }
      else
      {
        q.m_words.push_back(t);
      }
    }
    else
    {
      q.m_words.push_back(t);
    }
  }
  q.m_townFrom = q.m_words.size();
  if (auto const comma = query.rfind(','); comma != std::string_view::npos)
  {
    auto const before = ParseAddressQuery(query.substr(0, comma)).m_words.size();
    if (before > 0 && before < q.m_words.size())
      q.m_townFrom = before;
  }
  return q;
}

std::unique_ptr<AddressPack> AddressPack::Open(std::string const & path)
{
  std::unique_ptr<AddressPack> pack(new AddressPack());
  if (!pack->Load(path))
    return nullptr;
  return pack;
}

AddressPack::~AddressPack()
{
  sqlite3_close(m_db);
}

bool AddressPack::Load(std::string const & path)
{
  m_path = path;
  if (sqlite3_open_v2(path.c_str(), &m_db, SQLITE_OPEN_READONLY | SQLITE_OPEN_NOMUTEX, nullptr) != SQLITE_OK)
  {
    LOG(LWARNING, ("Cannot open address pack", path));
    return false;
  }
  // A connection per pack, a hundred for France: SQLite's default 2 MB page cache each held 200 MB of native memory.
  // The file's pages stay in the system's cache.
  sqlite3_exec(m_db, "PRAGMA cache_size = -256", nullptr, nullptr, nullptr);
  int schema = 0;
  std::string kind;
  {
    AddressStatement st(m_db, "SELECT key, value FROM meta");
    if (!st.Get())
      return false;
    while (st.Step())
    {
      auto const key = AddressColumnText(st.Get(), 0);
      auto value = AddressColumnText(st.Get(), 1);
      if (value.size() >= 2 && value.front() == '"' && value.back() == '"')
        value = value.substr(1, value.size() - 2);
      if (key == "schema")
        strings::to_int(value, schema);
      else if (key == "kind")
        kind = value;
      else if (key == "region")
        m_region = value;
      else if (key == "generated")
        m_generated = value;
      else if (key == "source_date")
        m_sourceDate = value;
      else if (key == "attribution")
        m_attribution = value;
      else if (key == "label")
        m_label = value;
      else if (key == "addresses")
        strings::to_size_t(value, m_addresses);
    }
  }
  if (schema != kSchemaVersion || kind != "addresses" || m_region.empty())
  {
    // Places packs share the directory: not an error.
    LOG(kind == "addresses" ? LWARNING : LDEBUG, ("Unsupported address pack", path, "schema", schema, "kind", kind));
    return false;
  }
  // A pack without one of the tables that queries read would be accepted and then fail every search in silence
  // (campaign of 22/12, a pack without its street table): refuse it at opening, as the import does.
  for (char const * sql : {"SELECT id, rep FROM rep LIMIT 0", "SELECT rowid FROM fts LIMIT 0",
                           "SELECT name, lieu_dit, city, old_city, postcode, lat, lon, nums, voie FROM street LIMIT 0"})
  {
    if (!AddressStatement(m_db, sql).Get())
    {
      LOG(LWARNING, ("Incomplete address pack", path, sql));
      return false;
    }
  }
  m_reps.assign(1, std::string());
  AddressStatement st(m_db, "SELECT id, rep FROM rep ORDER BY id");
  while (st.Step())
  {
    auto const id = static_cast<size_t>(sqlite3_column_int64(st.Get(), 0));
    if (m_reps.size() <= id)
      m_reps.resize(id + 1);
    m_reps[id] = FoldForSearch(AddressColumnText(st.Get(), 1));
  }
  LOG(LINFO, ("Address pack", m_region, m_addresses, "addresses, BAN batch", m_sourceDate, "built", m_generated));
  return true;
}

void AddressPack::CollectIds(std::string const & match, std::vector<int64_t> & ids) const
{
  AddressStatement st(m_db, "SELECT rowid FROM fts WHERE fts MATCH ?1 ORDER BY rank LIMIT ?2");
  if (!st.Get())
    return;
  sqlite3_bind_text(st.Get(), 1, match.c_str(), -1, SQLITE_TRANSIENT);
  sqlite3_bind_int(st.Get(), 2, kAddressFtsLimit);
  while (st.Step())
  {
    auto const id = sqlite3_column_int64(st.Get(), 0);
    if (std::find(ids.begin(), ids.end(), id) == ids.end())
      ids.push_back(id);
  }
}

std::vector<AddressMatch> AddressPack::Search(AddressQuery const & query, std::optional<ms::LatLon> const & pivot,
                                              size_t maxResults) const
{
  std::vector<AddressMatch> out;
  if (query.m_words.empty())
    return out;
  std::vector<std::string> terms;
  for (auto const & w : query.m_words)
    if (!kAddressStopWords.count(w))
      terms.push_back(w);
  if (terms.empty())
    terms = query.m_words;
  auto const expr = [&terms](char const * op)
  {
    std::string e;
    for (auto const & t : terms)
    {
      if (t.find('"') != std::string::npos)
        continue;
      e += (e.empty() ? "\"" : std::string(" ") + op + " \"") + t + "\"*";
    }
    return e;
  };

  std::lock_guard lock(m_mutex);
  std::vector<int64_t> ids;
  CollectIds(expr("AND"), ids);
  if (ids.size() < kAddressMinCandidates)
    CollectIds(expr("OR"), ids);

  AddressStatement st(
      m_db, "SELECT name, lieu_dit, city, old_city, postcode, lat, lon, nums, voie FROM street WHERE id = ?1");
  if (!st.Get())
    return out;
  for (auto const id : ids)
  {
    sqlite3_reset(st.Get());
    sqlite3_bind_int64(st.Get(), 1, id);
    if (!st.Step())
      continue;
    AddressMatch m;
    m.m_street = AddressColumnText(st.Get(), 0);
    m.m_lieuDit = AddressColumnText(st.Get(), 1);
    m.m_city = AddressColumnText(st.Get(), 2);
    auto const oldCity = AddressColumnText(st.Get(), 3);
    m.m_postcode = AddressColumnText(st.Get(), 4);
    m.m_latLon = ms::LatLon(sqlite3_column_int64(st.Get(), 5) / 1e6, sqlite3_column_int64(st.Get(), 6) / 1e6);
    m.m_banId = AddressColumnText(st.Get(), 8);

    auto const streetWords = AddressTokens(m.m_street);
    auto nameWords = streetWords;
    for (auto & w : AddressTokens(m.m_lieuDit))
      nameWords.push_back(std::move(w));
    auto cityWords = AddressTokens(m.m_city);
    for (auto & w : AddressTokens(oldCity))
      cityWords.push_back(std::move(w));

    double score = 0.0;
    double explained = 0.0;
    size_t words = 0;
    for (size_t i = 0; i < query.m_words.size(); ++i)
    {
      auto const & q = query.m_words[i];
      bool const last = i + 1 == query.m_words.size();
      double const inName = WordMatch(q, nameWords, last);
      double const inCity = WordMatch(q, cityWords, last);
      if (kAddressStopWords.count(q))
      {
        score += 0.2 * std::max(inName, inCity);
        continue;
      }
      // After the last comma the driver names the town: « 51 route de Clairmarais, Saint-Omer » is not the route
      // de Saint-Omer in Clairmarais.
      double const best = i >= query.m_townFrom ? std::max(0.9 * inName, inCity) : std::max(inName, 0.9 * inCity);
      score += best;
      explained += std::max(inName, inCity);
      ++words;
    }
    m.m_coverage = words ? explained / words : 0.0;
    // The pack's label is French (BAN); ours in another app language. The source keeps its own name.
    std::string label = m_label;
    if (auto const shown = Translate(UiText::Address, AppLanguage()); !label.empty() && !shown.empty())
      label = shown;
    m.m_label = label.empty() ? m_attribution : label + " • " + m_attribution;
    // Street words the query does not mention cost a little; lieu-dit names are never required.
    for (auto const & w : streetWords)
    {
      if (kAddressStopWords.count(w))
        continue;
      bool const mentioned = std::any_of(query.m_words.begin(), query.m_words.end(),
                                         [&w](std::string const & q) { return w.starts_with(q); });
      if (!mentioned)
        score -= 0.15;
    }
    if (!query.m_postcode.empty())
    {
      auto const codes = strings::Tokenize(m.m_postcode, " ");
      if (std::find(codes.begin(), codes.end(), query.m_postcode) != codes.end())
        score += 1.0;
    }
    if (query.m_number)
    {
      auto const * blob = static_cast<unsigned char const *>(sqlite3_column_blob(st.Get(), 7));
      size_t const size = static_cast<size_t>(sqlite3_column_bytes(st.Get(), 7));
      std::optional<std::tuple<int, uint8_t, int32_t, int32_t, uint16_t>> best;
      for (size_t k = 0; blob && k + kNumberRecordSize <= size; k += kNumberRecordSize)
      {
        auto const * p = blob + k;
        if (ReadLE<uint32_t>(p) != *query.m_number)
          continue;
        auto const rep = ReadLE<uint16_t>(p + 4);
        uint8_t const pos = p[6];
        bool const sameRep = (rep < m_reps.size() ? m_reps[rep] : std::string()) == query.m_rep;
        std::tuple<int, uint8_t, int32_t, int32_t, uint16_t> const cand{sameRep ? 0 : 1, pos, ReadLE<int32_t>(p + 7),
                                                                        ReadLE<int32_t>(p + 11), rep};
        if (!best || std::tie(std::get<0>(cand), std::get<1>(cand)) < std::tie(std::get<0>(*best), std::get<1>(*best)))
          best = cand;
      }
      if (best)
      {
        auto const [rank, pos, lat, lon, rep] = *best;
        m.m_numberFound = true;
        m.m_positionType = pos;
        m.m_latLon = ms::LatLon(lat / 1e6, lon / 1e6);
        auto const & repText = rep < m_reps.size() ? m_reps[rep] : std::string();
        m.m_numberText = strings::to_string(*query.m_number) + (repText.empty() ? "" : " " + repText);
        if (!m.m_banId.empty())
        {
          char buf[8];
          std::snprintf(buf, sizeof(buf), "%05u", *query.m_number);
          m.m_banId += std::string("_") + buf + (repText.empty() ? "" : "_" + repText);
        }
        score += 0.5;
      }
    }
    m.m_score = score;
    if (pivot)
      m.m_distanceM = ms::DistanceOnEarth(*pivot, m.m_latLon);
    out.push_back(std::move(m));
  }
  std::sort(out.begin(), out.end(), [](AddressMatch const & a, AddressMatch const & b)
  {
    auto const sa = std::lround(a.m_score * 1000), sb = std::lround(b.m_score * 1000);
    if (sa != sb)
      return sa > sb;
    return a.m_distanceM < b.m_distanceM;
  });
  if (out.size() > maxResults)
    out.resize(maxResults);
  return out;
}

AddressIndex & AddressIndex::Instance()
{
  static AddressIndex instance;
  return instance;
}

bool AddressIndex::AddPack(std::string const & path)
{
  std::shared_ptr<AddressPack> pack = AddressPack::Open(path);
  if (!pack)
    return false;
  std::lock_guard lock(m_mutex);
  std::erase_if(m_packs, [&pack](auto const & p) { return p->GetRegion() == pack->GetRegion(); });
  m_packs.push_back(std::move(pack));
  return true;
}

size_t AddressIndex::LoadDirectory(std::string const & dir)
{
  Platform::FilesList files;
  Platform::GetFilesByExt(dir, ".sqlite", files);
  size_t loaded = 0;
  for (auto const & f : files)
    loaded += AddPack(base::JoinPath(dir, f)) ? 1 : 0;
  return loaded;
}

void AddressIndex::Clear()
{
  std::lock_guard lock(m_mutex);
  m_packs.clear();
}

bool AddressIndex::IsEmpty() const
{
  std::lock_guard lock(m_mutex);
  return m_packs.empty();
}

std::vector<std::shared_ptr<AddressPack const>> AddressIndex::GetPacks() const
{
  std::lock_guard lock(m_mutex);
  return {m_packs.begin(), m_packs.end()};
}

std::vector<AddressMatch> AddressIndex::Search(std::string_view query, std::optional<ms::LatLon> const & pivot,
                                               size_t maxResults) const
{
  auto const parsed = ParseAddressQuery(query);
  std::vector<AddressMatch> all;
  for (auto const & pack : GetPacks())
  {
    auto found = pack->Search(parsed, pivot, maxResults);
    std::move(found.begin(), found.end(), std::back_inserter(all));
  }
  std::stable_sort(all.begin(), all.end(), [](AddressMatch const & a, AddressMatch const & b)
  {
    auto const sa = std::lround(a.m_score * 1000), sb = std::lround(b.m_score * 1000);
    if (sa != sb)
      return sa > sb;
    return a.m_distanceM < b.m_distanceM;
  });
  if (all.size() > maxResults)
    all.resize(maxResults);
  return all;
}
}  // namespace volt
}  // namespace search
