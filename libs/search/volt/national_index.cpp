#include "search/volt/national_index.hpp"

#include "platform/platform.hpp"

#include "base/file_name_utils.hpp"
#include "base/logging.hpp"

#include <algorithm>
#include <set>

#include <sqlite3.h>

namespace search
{
namespace volt
{
namespace
{
std::set<std::string> const kSmallWords = {"le",   "la", "les", "l",  "de",  "du", "des", "d",  "sur",
                                           "sous", "en", "et",  "au", "aux", "a",  "lez", "les"};

std::string Text(sqlite3_stmt * st, int col)
{
  auto const * t = sqlite3_column_text(st, col);
  return t ? reinterpret_cast<char const *>(t) : std::string();
}

// A meta value, plain text or a JSON string.
std::string MetaValue(sqlite3 * db, char const * key)
{
  sqlite3_stmt * st = nullptr;
  std::string v;
  if (sqlite3_prepare_v2(db, "SELECT value FROM meta WHERE key = ?1", -1, &st, nullptr) == SQLITE_OK)
  {
    sqlite3_bind_text(st, 1, key, -1, SQLITE_STATIC);
    if (sqlite3_step(st) == SQLITE_ROW)
      v = Text(st, 0);
  }
  sqlite3_finalize(st);
  if (v.size() >= 2 && v.front() == '"' && v.back() == '"')
    v = v.substr(1, v.size() - 2);
  return v;
}

sqlite3 * OpenReadOnly(std::string const & path)
{
  sqlite3 * db = nullptr;
  if (sqlite3_open_v2(path.c_str(), &db, SQLITE_OPEN_READONLY | SQLITE_OPEN_NOMUTEX, nullptr) != SQLITE_OK)
  {
    sqlite3_close(db);
    return nullptr;
  }
  return db;
}
}  // namespace

std::optional<NationalIndexInfo> NationalIndex::Inspect(std::string const & path)
{
  sqlite3 * db = OpenReadOnly(path);
  if (!db)
    return {};
  std::optional<NationalIndexInfo> info;
  if (MetaValue(db, "kind") == "places-index")
  {
    info.emplace();
    info->m_country = MetaValue(db, "country");
    info->m_generated = MetaValue(db, "generated");
    info->m_attribution = MetaValue(db, "attribution");
    sqlite3_stmt * st = nullptr;
    if (sqlite3_prepare_v2(db, "SELECT COUNT(*) FROM area", -1, &st, nullptr) == SQLITE_OK &&
        sqlite3_step(st) == SQLITE_ROW)
      info->m_names = static_cast<size_t>(sqlite3_column_int64(st, 0));
    sqlite3_finalize(st);
  }
  sqlite3_close(db);
  return info;
}

NationalIndex & NationalIndex::Instance()
{
  static NationalIndex instance;
  return instance;
}

bool NationalIndex::Add(std::string const & path)
{
  sqlite3 * db = OpenReadOnly(path);
  if (!db)
    return false;
  std::vector<NamedArea> names;
  bool const ok = MetaValue(db, "kind") == "places-index";
  sqlite3_stmt * st = nullptr;
  // Communes (delegated ones carry their own centre) and départements; regions are too wide to choose maps.
  char const * const sql =
      "SELECT n.folded, a.name, a.dep, a.lat, a.lon, a.population FROM area_name n JOIN area a ON a.code = n.code "
      "WHERE a.level IN ('commune', 'commune_deleguee', 'commune_associee', 'arrondissement_municipal', 'departement') "
      "AND a.lat IS NOT NULL";
  if (ok && sqlite3_prepare_v2(db, sql, -1, &st, nullptr) == SQLITE_OK)
  {
    while (sqlite3_step(st) == SQLITE_ROW)
      names.push_back({Text(st, 0), Text(st, 1), Text(st, 2),
                       ms::LatLon(sqlite3_column_double(st, 3), sqlite3_column_double(st, 4)),
                       sqlite3_column_int64(st, 5)});
    sqlite3_finalize(st);
  }
  sqlite3_close(db);
  if (!ok || names.empty())
  {
    LOG(LDEBUG, ("Not a national index", path));
    return false;
  }
  std::lock_guard lock(m_mutex);
  m_names.insert(m_names.end(), names.begin(), names.end());
  std::sort(m_names.begin(), m_names.end(), [](auto const & a, auto const & b) { return a.m_folded < b.m_folded; });
  LOG(LINFO, ("National index", path, names.size(), "names"));
  return true;
}

size_t NationalIndex::LoadDirectory(std::string const & dir)
{
  Platform::FilesList files;
  Platform::GetFilesByExt(dir, ".sqlite", files);
  size_t loaded = 0;
  for (auto const & f : files)
    if (f.starts_with("places-index"))
      loaded += Add(base::JoinPath(dir, f)) ? 1 : 0;
  return loaded;
}

void NationalIndex::Clear()
{
  std::lock_guard lock(m_mutex);
  m_names.clear();
}

bool NationalIndex::IsEmpty() const
{
  std::lock_guard lock(m_mutex);
  return m_names.empty();
}

bool NationalIndex::IsAreaName(std::string const & folded) const
{
  std::lock_guard lock(m_mutex);
  auto const it = std::lower_bound(m_names.begin(), m_names.end(), folded,
                                   [](NamedArea const & a, std::string const & s) { return a.m_folded < s; });
  return it != m_names.end() && it->m_folded == folded;
}

std::vector<NamedArea> NationalIndex::AreasEndingQuery(std::vector<std::string> const & tokens, size_t max) const
{
  std::lock_guard lock(m_mutex);
  std::vector<NamedArea> res;
  for (size_t s = 0; s < tokens.size() && res.size() < max; ++s)
  {
    std::string phrase;
    bool meaningful = false;
    for (size_t e = s; e < tokens.size(); ++e)
    {
      phrase += (phrase.empty() ? "" : " ") + tokens[e];
      meaningful = meaningful || !kSmallWords.count(tokens[e]);
    }
    if (!meaningful)
      continue;
    auto [from, to] = std::equal_range(m_names.begin(), m_names.end(), NamedArea{phrase},
                                       [](auto const & a, auto const & b) { return a.m_folded < b.m_folded; });
    std::vector<NamedArea> found(from, to);
    std::sort(found.begin(), found.end(),
              [](auto const & a, auto const & b) { return a.m_population > b.m_population; });
    for (auto const & a : found)
      if (res.size() < max)
        res.push_back(a);
  }
  return res;
}

std::vector<ms::LatLon> NationalIndex::MatchAreas(std::vector<std::string> const & tokens, bool lastIsPrefix,
                                                  size_t maxPerPhrase) const
{
  std::lock_guard lock(m_mutex);
  std::vector<ms::LatLon> res;
  if (m_names.empty())
    return res;
  auto const byName = [](NamedArea const & a, std::string const & s) { return a.m_folded < s; };
  for (size_t s = 0; s < tokens.size(); ++s)
  {
    std::string phrase;
    bool meaningful = false;
    for (size_t e = s; e < tokens.size(); ++e)
    {
      phrase += (phrase.empty() ? "" : " ") + tokens[e];
      meaningful = meaningful || !kSmallWords.count(tokens[e]);
      if (!meaningful)
        continue;
      bool const typing = lastIsPrefix && e + 1 == tokens.size();
      // Whole name, or its beginning up to a word boundary; the word being typed also as a prefix (2 letters min).
      std::vector<NamedArea const *> found;
      auto const collect = [&](std::string const & key, bool wordBoundary)
      {
        for (auto it = std::lower_bound(m_names.begin(), m_names.end(), key, byName);
             it != m_names.end() && it->m_folded.starts_with(key); ++it)
        {
          if (wordBoundary && it->m_folded.size() > key.size() && it->m_folded[key.size()] != ' ')
            continue;
          found.push_back(&*it);
        }
      };
      if (typing && tokens[e].size() >= 3)
        collect(phrase, false);
      else
        collect(phrase, true);
      std::sort(found.begin(), found.end(),
                [](auto const * a, auto const * b) { return a->m_population > b->m_population; });
      for (size_t i = 0; i < found.size() && i < maxPerPhrase; ++i)
        res.push_back(found[i]->m_center);
    }
  }
  return res;
}
}  // namespace volt
}  // namespace search
