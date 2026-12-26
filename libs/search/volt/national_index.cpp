#include "search/volt/national_index.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/latlon.hpp"

#include "platform/platform.hpp"

#include "base/file_name_utils.hpp"
#include "base/logging.hpp"

#include <algorithm>
#include <optional>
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
  // Communes (delegated ones carry their own centre) and départements; regions are too wide to choose maps. A
  // département has no département of its own (NamedArea::m_dep): never taken for a commune (« Nord »).
  char const * const sql =
      "SELECT n.folded, a.name, CASE a.level WHEN 'departement' THEN '' ELSE a.dep END, a.lat, a.lon, a.population "
      "FROM area_name n JOIN area a ON a.code = n.code "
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

bool OneEdit(std::string_view a, std::string_view b)
{
  if (a == b || (a.size() > b.size() ? a.size() - b.size() : b.size() - a.size()) > 1)
    return false;
  if (a.size() == b.size())
  {
    std::vector<size_t> diff;
    for (size_t i = 0; i < a.size() && diff.size() <= 2; ++i)
      if (a[i] != b[i])
        diff.push_back(i);
    return diff.size() == 1 ||
           (diff.size() == 2 && diff[1] == diff[0] + 1 && a[diff[0]] == b[diff[1]] && a[diff[1]] == b[diff[0]]);
  }
  if (a.size() > b.size())
    std::swap(a, b);
  size_t i = 0;
  while (i < a.size() && a[i] == b[i])
    ++i;
  return a.substr(i) == b.substr(i + 1);
}

std::optional<TownReading> NationalIndex::ReadTown(std::vector<std::string> const & tokens,
                                                   std::optional<ms::LatLon> const & user,
                                                   std::vector<std::string> const & installedRegions) const
{
  std::lock_guard lock(m_mutex);
  if (m_names.empty() || tokens.size() < 2)
    return {};
  auto const near = [&](NamedArea const & a)
  { return !user || ms::DistanceOnEarth(*user, a.m_center) <= kNearTownKm * 1000; };
  auto const installed = [&](NamedArea const & a)
  {
    return installedRegions.empty() ||
           std::find(installedRegions.begin(), installedRegions.end(), "FR-" + a.m_dep) != installedRegions.end();
  };
  // installedOnly: the first words are the shop's name far more often than a far town ("marie blachere ...", "aire
  // de jeux" is not Aire, Ardennes): a commune there counts only in the installed packs' regions.
  auto const communes = [&](std::string const & folded, bool installedOnly = false)
  {
    std::vector<ms::LatLon> centers;
    auto [from, to] = std::equal_range(m_names.begin(), m_names.end(), NamedArea{folded},
                                       [](auto const & a, auto const & b) { return a.m_folded < b.m_folded; });
    for (auto it = from; it != to; ++it)
      if (!it->m_dep.empty() && (it->m_population >= kFarTownPopulation || near(*it)) &&
          (!installedOnly || installed(*it)))
        centers.push_back(it->m_center);
    return centers;
  };
  auto const isCommune = [&](std::string const & folded)
  {
    auto const it = std::lower_bound(m_names.begin(), m_names.end(), folded,
                                     [](NamedArea const & a, std::string const & s) { return a.m_folded < s; });
    return it != m_names.end() && it->m_folded == folded;
  };
  auto const join = [&](size_t from, size_t to)
  {
    std::string s;
    for (size_t i = from; i < to; ++i)
      s += (s.empty() ? "" : " ") + tokens[i];
    return s;
  };
  size_t const n = tokens.size();
  // "Le Crotoy" is the town, not "le" in Crotoy.
  if (isCommune(join(0, n)))
    return {};
  // What is asked in the town needs a word of its own: not "le" nor "de".
  auto const asks = [&](size_t from, size_t to)
  {
    for (size_t i = from; i < to; ++i)
      if (!kSmallWords.count(tokens[i]))
        return true;
    return false;
  };
  // The single big town near the user, of one word one edit away from word.
  auto const nearTypo = [&](std::string const & word) -> std::optional<std::string>
  {
    std::string hit;
    size_t hits = 0;
    for (auto const & a : m_names)
    {
      if (a.m_dep.empty() || a.m_population < 2000 || a.m_folded.find(' ') != std::string::npos ||
          !OneEdit(word, a.m_folded) || a.m_folded == hit || !near(a))
        continue;
      if (!installed(a))
        continue;
      hit = a.m_folded;
      ++hits;
    }
    if (hits != 1)
      return {};
    return hit;
  };
  auto const typoReading = [&](std::vector<std::string> rest, std::string const & hit, std::string const & word)
  {
    auto centers = communes(hit);
    std::erase_if(centers,
                  [&](ms::LatLon const & c) { return user && ms::DistanceOnEarth(*user, c) > kNearTownKm * 1000; });
    return TownReading{std::move(rest), hit, std::move(centers), word};
  };
  auto const allFar = [&](std::vector<ms::LatLon> const & centers)
  {
    return user && std::all_of(centers.begin(), centers.end(), [&](ms::LatLon const & c)
    { return ms::DistanceOnEarth(*user, c) > kNearTownKm * 1000; });
  };
  for (size_t k = std::min<size_t>(4, n - 1); k >= 1; --k)
  {
    if (auto const tail = join(n - k, n); !kSmallWords.count(tail) && asks(0, n - k))
      if (auto c = communes(tail); !c.empty())
      {
        // Only a big town far away has that name, and a big one near the user is one letter off: the near one is
        // meant ("subway calas" from Lyon is Calais, not the Calas of Cabriès 800 km away).
        if (k == 1 && tail.size() >= 5 && allFar(c))
          if (auto const hit = nearTypo(tail))
            return typoReading({tokens.begin(), tokens.end() - 1}, *hit, tail);
        return TownReading{{tokens.begin(), tokens.end() - k}, tail, std::move(c)};
      }
    if (auto const head = join(0, k); !kSmallWords.count(head) && asks(k, n))
      if (auto c = communes(head, true /* installedOnly */); !c.empty())
        return TownReading{{tokens.begin() + k, tokens.end()}, head, std::move(c)};
  }
  // One typing error in the town ("leclerc abeville"): a single big town of one word one edit away.
  for (bool const last : {true, false})
  {
    auto const & word = last ? tokens.back() : tokens.front();
    if (word.size() < 5 || isCommune(word))
      continue;
    if (auto const hit = nearTypo(word))
      return typoReading({tokens.begin() + (last ? 0 : 1), tokens.end() - (last ? 1 : 0)}, *hit, word);
  }
  return {};
}

std::vector<NamedArea> NationalIndex::CommunesStartingWith(std::string const & folded, size_t max) const
{
  std::lock_guard lock(m_mutex);
  std::vector<NamedArea const *> found;
  for (auto it = std::lower_bound(m_names.begin(), m_names.end(), folded,
                                  [](NamedArea const & a, std::string const & s) { return a.m_folded < s; });
       it != m_names.end() && it->m_folded.starts_with(folded); ++it)
  {
    if (!it->m_dep.empty())
      found.push_back(&*it);
  }
  // The whole name first: "y" is the village of Y, not only the start of a hundred bigger towns.
  std::sort(found.begin(), found.end(), [&](auto const * a, auto const * b)
  {
    bool const ea = a->m_folded == folded;
    bool const eb = b->m_folded == folded;
    return ea != eb ? ea : a->m_population > b->m_population;
  });
  std::vector<NamedArea> res;
  for (size_t i = 0; i < found.size() && i < max; ++i)
    res.push_back(*found[i]);
  return res;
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
