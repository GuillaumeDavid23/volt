#include "search/volt/places.hpp"

#include "search/volt/national_index.hpp"

#include "indexer/search_string_utils.hpp"

#include "platform/localization.hpp"
#include "platform/platform.hpp"
#include "platform/preferred_languages.hpp"

#include "geometry/distance_on_sphere.hpp"

#include "base/file_name_utils.hpp"
#include "base/logging.hpp"
#include "base/string_utils.hpp"

#include <algorithm>
#include <array>
#include <cctype>
#include <cmath>
#include <ctime>
#include <limits>
#include <map>
#include <set>
#include <unordered_map>

#include <sqlite3.h>

namespace search
{
namespace volt
{
namespace
{
size_t constexpr kFtsLimit = 400;
size_t constexpr kTrigramLimit = 300;
double constexpr kMinTokenSimilarity = 0.84;

std::set<std::string> const kStopWords = {"le", "la", "les", "l",  "de", "du",  "des", "d",
                                          "a",  "au", "aux", "en", "et", "the", "chez"};

bool IsSeparator(strings::UniChar c)
{
  if (c < 0x80)
    return !((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'));
  // Latin-1 punctuation, general punctuation, symbols and arrows, CJK punctuation.
  return (c <= 0xBF) || (c >= 0x2000 && c <= 0x2BFF) || (c >= 0x3000 && c <= 0x303F);
}

std::vector<std::string> QueryTokens(std::string const & folded)
{
  std::vector<std::string> tokens;
  for (auto & t : SplitTokens(folded))
    if (!kStopWords.count(t))
      tokens.push_back(std::move(t));
  return tokens.empty() ? SplitTokens(folded) : tokens;
}

std::string Quote(std::string const & token)
{
  // Folded tokens hold no quote, but keep the FTS5 string syntax safe anyway.
  std::string res = "\"";
  for (char c : token)
    if (c != '"')
      res += c;
  return res + "\"";
}

std::string ColumnText(sqlite3_stmt * stmt, int col)
{
  auto const * text = sqlite3_column_text(stmt, col);
  return text ? reinterpret_cast<char const *>(text) : std::string();
}

class Statement
{
public:
  Statement(sqlite3 * db, std::string const & sql)
  {
    if (sqlite3_prepare_v2(db, sql.c_str(), -1, &m_stmt, nullptr) != SQLITE_OK)
    {
      LOG(LWARNING, ("Places pack query failed:", sqlite3_errmsg(db), sql));
      m_stmt = nullptr;
    }
  }
  ~Statement() { sqlite3_finalize(m_stmt); }
  Statement(Statement const &) = delete;
  Statement & operator=(Statement const &) = delete;

  sqlite3_stmt * Get() const { return m_stmt; }
  bool Step() const { return m_stmt && sqlite3_step(m_stmt) == SQLITE_ROW; }

private:
  sqlite3_stmt * m_stmt = nullptr;
};
}  // namespace

std::string AppLanguage()
{
  // The language of the app's texts, which Android lets the user choose apart from the system's: its strings name it.
  // A client without that string (desktop, bench) has the system's.
  static std::string const kKey = "volt_places_language";
  auto lang = platform::GetLocalizedString(kKey);
  if (lang.empty() || lang == kKey)
    lang = languages::GetCurrentNorm();
  if (auto const dash = lang.find_first_of("-_"); dash != std::string::npos)
    lang.resize(dash);
  return lang;
}

std::string_view Translate(UiText id, std::string const & lang)
{
  // The languages of the pack categories (schema 2); French is the packs' own text.
  static std::map<std::string, std::array<std::string_view, 3>, std::less<>> const kTexts = {
      {"fr", {"à vérifier", "Commune", "Adresse"}},        {"en", {"to be checked", "Municipality", "Address"}},
      {"de", {"zu prüfen", "Gemeinde", "Adresse"}},        {"nl", {"te controleren", "Gemeente", "Adres"}},
      {"es", {"por verificar", "Municipio", "Dirección"}}, {"it", {"da verificare", "Comune", "Indirizzo"}},
  };
  auto const it = kTexts.find(lang);
  if (it == kTexts.end())
    return {};
  return it->second[static_cast<size_t>(id)];
}

std::string FoldForSearch(std::string_view s)
{
  // Same normalisation as the map search engine (case, accents, ligatures), then our separators.
  strings::UniString const us = NormalizeAndSimplifyString(s);

  std::string out;
  strings::UniString token;
  auto const flush = [&]()
  {
    if (token.empty())
      return;
    std::string t = strings::ToUtf8(token);
    if (t == "st")
      t = "saint";
    else if (t == "ste")
      t = "sainte";
    if (!out.empty())
      out += ' ';
    out += t;
    token.clear();
  };
  for (auto c : us)
    if (IsSeparator(c))
      flush();
    else
      token.push_back(c);
  flush();
  return out;
}

std::vector<std::string> SplitTokens(std::string const & folded)
{
  std::vector<std::string> res;
  for (auto const & t : strings::Tokenize(folded, " "))
    res.emplace_back(t);
  return res;
}

double JaroWinkler(std::string_view a, std::string_view b)
{
  if (a == b)
    return 1.0;
  int const la = static_cast<int>(a.size());
  int const lb = static_cast<int>(b.size());
  if (la == 0 || lb == 0)
    return 0.0;
  int const range = std::max(0, std::max(la, lb) / 2 - 1);
  std::vector<bool> ma(la, false), mb(lb, false);
  int m = 0;
  for (int i = 0; i < la; ++i)
  {
    for (int j = std::max(0, i - range); j < std::min(lb, i + range + 1); ++j)
    {
      if (!mb[j] && a[i] == b[j])
      {
        ma[i] = mb[j] = true;
        ++m;
        break;
      }
    }
  }
  if (m == 0)
    return 0.0;
  int t = 0;
  for (int i = 0, k = 0; i < la; ++i)
  {
    if (!ma[i])
      continue;
    while (!mb[k])
      ++k;
    t += a[i] != b[k];
    ++k;
  }
  double const md = m;
  double const sim = (md / la + md / lb + (md - t / 2.0) / md) / 3.0;
  int p = 0;
  while (p < std::min({4, la, lb}) && a[p] == b[p])
    ++p;
  return sim + p * 0.1 * (1.0 - sim);
}

namespace
{
// "centre hospitalier de vienne": the name ends with « de », « d' » or « du » and a name of the national index, the
// only names whose town is worth reading (EndsWithOfTown). A lookup per ending: reading the town of every « Chemin
// de … » was most of the time of a search in the packs.
bool EndsWithOfAreaName(std::string const & foldedName)
{
  auto const & index = NationalIndex::Instance();
  for (std::string_view const of : {" de ", " d ", " du "})
    for (auto pos = foldedName.find(of); pos != std::string::npos; pos = foldedName.find(of, pos + 1))
      if (index.IsAreaName(foldedName.substr(pos + of.size())))
        return true;
  return false;
}

bool EndsWithOfTown(std::string const & foldedName, std::string const & town)
{
  for (std::string_view const of : {" de ", " d ", " du "})
    if (foldedName.ends_with(std::string(of) + town))
      return true;
  return false;
}

// The place's name begins with the first word typed: « TotalEnergies Relais … » for "totalenergies" is the brand
// asked, whatever category the packs also read in it; « Pharmacie de la Gare » does not begin with "gare".
bool NameStartsAsTyped(std::string const & folded, Place const & place)
{
  auto const q = SplitTokens(folded);
  auto const n = SplitTokens(FoldForSearch(place.m_name));
  return !q.empty() && !n.empty() && q.front() == n.front();
}

// « Parking EFFIA Amiens Hôtel de ville » in Amiens: its name already says its town, so « de ville » is no other
// commune (Ville, Oise) it would be put away from.
bool NamesItsOwnTown(Place const & p)
{
  auto const city = SplitTokens(FoldForSearch(p.m_city));
  auto const name = SplitTokens(FoldForSearch(p.m_name));
  return !city.empty() && std::search(name.begin(), name.end(), city.begin(), city.end()) != name.end();
}
}  // namespace

bool NamedOnlyByItsCategory(Place const & p)
{
  auto const label = SplitTokens(FoldForSearch(p.m_label));
  auto const name = SplitTokens(FoldForSearch(p.m_name));
  return !name.empty() && std::all_of(name.begin(), name.end(), [&](std::string const & t)
  { return std::find(label.begin(), label.end(), t) != label.end() || kStopWords.count(t); });
}

namespace
{
// Folded words that name the category itself in French and in the sources' English.
std::unordered_map<std::string, std::set<std::string>> const & CategoryEvidence()
{
  static std::unordered_map<std::string, std::set<std::string>> const kEvidence = {
      {"services.hospital",
       {"hopital", "hopitaux", "hospitalier", "hospitaliere", "hospital", "hospitalisation", "clinique", "polyclinique",
        "clinic", "polyclinic", "chu", "chr", "ch", "maternite"}},
      {"services.pharmacy", {"pharmacie", "pharmacies", "parapharmacie", "pharmacy", "pharma"}},
  };
  return kEvidence;
}
}  // namespace

double CategoryNameFactor(std::string const & category, std::vector<std::string> const & mainTokens,
                          std::vector<std::string> const & allTokens)
{
  auto const it = CategoryEvidence().find(category);
  if (it == CategoryEvidence().end())
    return 1.0;
  // Words that may come before the category in the place's own name: "Centre Hospitalier", "Groupe Hospitalier".
  static std::set<std::string> const kLead = {"centre", "center", "groupe", "groupement", "le", "la", "l", "les"};
  for (auto const & t : mainTokens)
  {
    if (it->second.count(t))
      return 1.0;
    if (!kLead.count(t))
      break;
  }
  auto const has = [&](std::vector<std::string> const & tokens)
  { return std::any_of(tokens.begin(), tokens.end(), [&](std::string const & t) { return it->second.count(t); }); };
  if (has(mainTokens))
    return kSecondaryCategoryFactor;
  return kWeakCategoryFactor;
}

double TokenScore(std::vector<std::string> const & queryTokens, std::vector<std::string> const & textTokens)
{
  if (queryTokens.empty() || textTokens.empty())
    return 0.0;
  double total = 0.0;
  for (auto const & q : queryTokens)
  {
    double best = 0.0;
    for (auto const & t : textTokens)
    {
      double s = 0.0;
      if (t == q)
        s = 1.0;
      else if (q.size() >= 2 && t.starts_with(q))
        s = 0.9;
      // A typing error changes a letter or two, it does not make another word: "gare" is no « garage ». A word of 5
      // letters or more may begin the other: "totalenergies" is the « Total » of before.
      else if (q.size() >= 4 && ((q.size() > t.size() ? q.size() - t.size() : t.size() - q.size()) <= 1 ||
                                 (std::min(q.size(), t.size()) >= 5 && (q.starts_with(t) || t.starts_with(q)))))
      {
        s = JaroWinkler(q, t);
        if (s < kMinTokenSimilarity)
          s = 0.0;
      }
      best = std::max(best, s);
    }
    total += best;
  }
  return total / queryTokens.size();
}

double PlaceTextScore(std::vector<std::string> const & queryTokens, std::vector<std::string> const & nameTokens,
                      std::vector<std::string> const & townTokens, std::vector<std::string> const & otherTokens)
{
  auto allTokens = nameTokens;
  allTokens.insert(allTokens.end(), townTokens.begin(), townTokens.end());
  allTokens.insert(allTokens.end(), otherTokens.begin(), otherTokens.end());
  std::vector<std::string> what;
  for (auto const & q : queryTokens)
    if (std::find(townTokens.begin(), townTokens.end(), q) == townTokens.end())
      what.push_back(q);
  // Only town words: the place is asked by its town ("Abbeville"), its name decides alone.
  auto const & named = what.empty() ? queryTokens : what;
  return 0.6 * TokenScore(queryTokens, allTokens) + 0.4 * TokenScore(named, nameTokens);
}

double TownFit(std::vector<std::string> const & queryTokens, std::vector<std::vector<std::string>> const & townParts)
{
  auto const isIn = [](std::string const & t, std::initializer_list<std::string_view> words)
  { return std::find(words.begin(), words.end(), t) != words.end(); };
  bool neighbour = false;
  for (auto const & part : townParts)
  {
    // The town's own word comes first, after a postcode or an article: "62140 Hesdin-la-Forêt", "Le Touquet".
    size_t lead = 0;
    while (lead + 1 < part.size() &&
           (std::isdigit(static_cast<unsigned char>(part[lead][0])) || isIn(part[lead], {"le", "la", "les", "l"})))
      ++lead;
    for (size_t i = lead; i < part.size(); ++i)
    {
      if (isIn(part[i], {"de", "du", "des", "d", "la", "le", "les", "l", "sur", "en", "au", "aux"}) ||
          std::find(queryTokens.begin(), queryTokens.end(), part[i]) == queryTokens.end())
        continue;
      if (i == lead)
        return 1.0;
      // "Auchy-lès-Hesdin", "Rue d'Hesdin": near or towards the town, not in it. "Saint-Martin-Boulogne" stays neutral.
      if (isIn(part[i - 1], {"les", "lez", "pres", "sous", "d", "de", "du", "des"}))
        neighbour = true;
    }
  }
  return neighbour ? kNeighbourTownFactor : 1.0;
}

double OtherTownFit(std::vector<std::string> const & queryTokens, std::vector<std::string> const & placeTokens)
{
  auto const & index = NationalIndex::Instance();
  if (index.IsEmpty() || queryTokens.size() < 2)
    return 1.0;
  auto const joined = [](std::vector<std::string> const & t, size_t from)
  {
    std::string s;
    for (size_t i = from; i < t.size(); ++i)
      s += (s.empty() ? "" : " ") + t[i];
    return s;
  };
  // The query ends with a town ("carrefour roye"): a place whose town and name do not hold it comes after. Saint-
  // Martin-Boulogne holds "boulogne", the « Carrefour Market Montreuil » of Écuires holds "montreuil".
  std::string const place = " " + joined(placeTokens, 0) + " ";
  for (size_t from = 1; from < queryTokens.size(); ++from)
  {
    auto const town = joined(queryTokens, from);
    if (!index.IsAreaName(town))
      continue;
    return place.find(" " + town + " ") != std::string::npos ? 1.0 : kOtherTownFactor;
  }
  return 1.0;
}

bool NamesMatch(std::string const & a, std::string const & b)
{
  if (a.empty() || b.empty())
    return false;
  if (a == b || JaroWinkler(a, b) >= 0.9)
    return true;
  if ((a.size() >= 5 && b.find(a) != std::string::npos) || (b.size() >= 5 && a.find(b) != std::string::npos))
    return true;
  auto const ta = QueryTokens(a);
  auto const tb = QueryTokens(b);
  size_t common = 0;
  for (auto const & x : ta)
    if (x.size() >= 3 && std::find(tb.begin(), tb.end(), x) != tb.end())
      ++common;
  return common >= 2 || (common == 1 && std::min(ta.size(), tb.size()) == 1);
}

// Pack -----------------------------------------------------------------------------------------------------------

std::unique_ptr<Pack> Pack::Open(std::string const & path)
{
  std::unique_ptr<Pack> pack(new Pack());
  if (!pack->Load(path))
    return nullptr;
  return pack;
}

Pack::~Pack()
{
  if (m_db)
    sqlite3_close(m_db);
}

bool Pack::Load(std::string const & path)
{
  m_path = path;
  if (sqlite3_open_v2(path.c_str(), &m_db, SQLITE_OPEN_READONLY | SQLITE_OPEN_NOMUTEX, nullptr) != SQLITE_OK)
  {
    LOG(LWARNING, ("Cannot open places pack", path));
    return false;
  }
  // A connection per pack, a hundred for France: SQLite's default 2 MB page cache each held 200 MB of native memory.
  // The file's pages stay in the system's cache.
  sqlite3_exec(m_db, "PRAGMA cache_size = -256", nullptr, nullptr, nullptr);
  int schema = 0;
  std::string kind = "places";  // Places packs predate the key.
  {
    Statement st(m_db, "SELECT key, value FROM meta");
    if (!st.Get())
      return false;
    while (st.Step())
    {
      auto const key = ColumnText(st.Get(), 0);
      auto value = ColumnText(st.Get(), 1);
      // Values are JSON scalars or strings: strip the quotes of plain strings.
      if (value.size() >= 2 && value.front() == '"' && value.back() == '"')
        value = value.substr(1, value.size() - 2);
      if (key == "schema")
        strings::to_int(value, schema);
      else if (key == "region")
        m_region = value;
      else if (key == "generated")
        m_generated = value;
      else if (key == "attribution")
        m_attribution = value;
      else if (key == "unverified_label")
        m_unverifiedLabel = value;
      else if (key == "lang")
        m_language = value;
      else if (key == "kind")
        kind = value;
      else if (key == "build")
        m_build = value;
      else if (key == "version")
        m_version = value;
      else if (key == "source_date")
        m_sourceDate = value;
    }
  }
  // An address pack (ADDRESS_PACK_FORMAT.md) shares the folder: skipped quietly. The OpenStreetMap layer has the
  // same tables: its places are searched with the core's, its attributes complete them.
  m_kind = kind;
  if (kind != "places" && kind != "places-osm")
  {
    LOG(LDEBUG, ("Not a places pack", path, "kind", kind));
    return false;
  }
  if (schema < kMinSchemaVersion || schema > kSchemaVersion || m_region.empty())
  {
    LOG(LWARNING, ("Unsupported places pack", path, "schema", schema, "region", m_region));
    return false;
  }
  {
    Statement st(m_db, "SELECT count(*) FROM place");
    if (st.Step())
      m_placesCount = static_cast<size_t>(sqlite3_column_int64(st.Get(), 0));
  }
  if (schema >= 2)
  {
    // Packs of schema 2 carry both tables; a test pack may not (a warning, nothing found).
    Statement communes(m_db, "SELECT folded, lat, lon, population FROM commune");
    while (communes.Step())
      m_communes.push_back(
          {ColumnText(communes.Get(), 0),
           ms::LatLon(sqlite3_column_double(communes.Get(), 1), sqlite3_column_double(communes.Get(), 2)),
           sqlite3_column_int64(communes.Get(), 3)});
    Statement words(m_db, "SELECT word, cat FROM catword");
    while (words.Step())
      m_categoryWords[ColumnText(words.Get(), 0)].push_back(ColumnText(words.Get(), 1));
  }
  {
    Statement st(m_db, "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'attr'");
    m_hasAttributes = st.Step();
  }
  {
    // labels: {"fr": "Boulangerie", "en": "Bakery", ...} (schema 2). All kept: the app's language can change.
    Statement exists(m_db, "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'category'");
    if (exists.Step())
    {
      Statement st(m_db, "SELECT c.id, j.key, j.value FROM category c, json_each(c.labels) j");
      while (st.Step())
        if (auto label = ColumnText(st.Get(), 2); !label.empty())
          m_categoryLabels[ColumnText(st.Get(), 0)][ColumnText(st.Get(), 1)] = std::move(label);
    }
  }
  {
    Statement st(m_db, "SELECT variant, canonical FROM synonym");
    while (st.Step())
      m_synonyms[ColumnText(st.Get(), 0)] = ColumnText(st.Get(), 1);
  }
  LOG(LINFO, ("Places pack", m_region, m_placesCount, "places, generated", m_generated));
  return true;
}

void Pack::CollectIds(std::string const & table, std::string const & match, int limit, std::vector<int64_t> & ids) const
{
  Statement st(m_db, "SELECT rowid FROM " + table + " WHERE " + table + " MATCH ?1 ORDER BY rank LIMIT ?2");
  if (!st.Get())
    return;
  sqlite3_bind_text(st.Get(), 1, match.c_str(), -1, SQLITE_TRANSIENT);
  sqlite3_bind_int(st.Get(), 2, limit);
  while (st.Step())
  {
    auto const id = sqlite3_column_int64(st.Get(), 0);
    if (std::find(ids.begin(), ids.end(), id) == ids.end())
      ids.push_back(id);
  }
}

std::vector<ScoredPlace> Pack::Search(std::vector<std::string> const & variants,
                                      std::optional<ms::LatLon> const & pivot, size_t maxResults) const
{
  std::lock_guard lock(m_mutex);
  std::vector<int64_t> ids;
  for (auto const & variant : variants)
  {
    auto const tokens = QueryTokens(variant);
    if (tokens.empty())
      continue;
    // 1. All tokens, the last one as a prefix; then any token.
    for (std::string const op : {" AND ", " OR "})
    {
      std::string expr;
      for (size_t i = 0; i < tokens.size(); ++i)
      {
        if (i)
          expr += op;
        expr += Quote(tokens[i]);
        if (i + 1 == tokens.size())
          expr += '*';
      }
      CollectIds("fts", expr, kFtsLimit, ids);
      if (ids.size() >= maxResults)
        break;
    }
    // 2. Typing errors: trigrams of the tokens of 4+ characters.
    if (ids.size() < maxResults)
    {
      std::set<std::string> trigrams;
      for (auto const & t : tokens)
      {
        strings::UniString const us = strings::MakeUniString(t);
        if (us.size() < 4)
          continue;
        for (size_t i = 0; i + 3 <= us.size(); ++i)
          trigrams.insert(strings::ToUtf8(strings::UniString(us.begin() + i, us.begin() + i + 3)));
      }
      std::string expr;
      for (auto const & g : trigrams)
        expr += (expr.empty() ? "" : " OR ") + Quote(g);
      if (!expr.empty())
        CollectIds("tri", expr, kTrigramLimit, ids);
    }
  }
  return Score(ids, variants, pivot, maxResults);
}

std::vector<ScoredPlace> Pack::Score(std::vector<int64_t> const & ids, std::vector<std::string> const & variants,
                                     std::optional<ms::LatLon> const & pivot, size_t maxResults) const
{
  if (ids.empty())
    return {};

  std::string in;
  for (auto id : ids)
    in += (in.empty() ? "" : ",") + std::to_string(id);
  Statement st(m_db,
               "SELECT p.id, p.sid, p.name, p.grp, p.label, p.address, p.city, p.sources, p.lat, p.lon, p.conf, "
               "p.flags, p.updated, (SELECT group_concat(n.name, '\x1f') FROM name n WHERE n.place = p.id), p.cat "
               "FROM place p WHERE p.id IN (" +
                   in + ")");
  auto const lang = AppLanguage();
  std::vector<ScoredPlace> res;
  while (st.Step())
  {
    ScoredPlace sp;
    auto & p = sp.m_place;
    auto * s = st.Get();
    p.m_id = sqlite3_column_int64(s, 0);
    p.m_stableId = ColumnText(s, 1);
    p.m_name = ColumnText(s, 2);
    p.m_group = ColumnText(s, 3);
    p.m_label = ColumnText(s, 4);
    p.m_address = ColumnText(s, 5);
    p.m_city = ColumnText(s, 6);
    p.m_sources = ColumnText(s, 7);
    p.m_latLon = ms::LatLon(sqlite3_column_double(s, 8), sqlite3_column_double(s, 9));
    p.m_confidence = sqlite3_column_type(s, 10) == SQLITE_NULL ? -1.0 : sqlite3_column_double(s, 10);
    p.m_flags = static_cast<uint32_t>(sqlite3_column_int(s, 11));
    p.m_updated = sqlite3_column_int64(s, 12);
    std::string const allNames = ColumnText(s, 13);
    for (auto const & n : strings::Tokenize(allNames, "\x1f"))
      if (n != p.m_name)
        p.m_otherNames.emplace_back(n);

    std::string names = FoldForSearch(p.m_name);
    for (auto const & n : p.m_otherNames)
      names += " " + FoldForSearch(n);
    auto const ownTokens = SplitTokens(names);
    auto const category = ColumnText(s, 14);
    p.m_displayLabel = p.m_label;
    if (lang != m_language)
    {
      if (auto const labels = m_categoryLabels.find(category); labels != m_categoryLabels.end())
        if (auto const shown = labels->second.find(lang); shown != labels->second.end())
          p.m_displayLabel = shown->second;
    }
    sp.m_categoryFactor = CategoryNameFactor(category, SplitTokens(FoldForSearch(p.m_name)), ownTokens);
    // "Centre Hospitalier de X" put by an unconfirmed source in another commune, km away from X (geocoded to a town
    // hall): a person sent there would not find it.
    // Only a name with « de », « d' » or « du » can end so: reading its town is most of the cost of a search.
    if ((p.m_flags & kFlagConfirmedBySirene) == 0 && EndsWithOfAreaName(FoldForSearch(p.m_name)))
    {
      if (auto const town = NationalIndex::Instance().ReadTown(SplitTokens(FoldForSearch(p.m_name)));
          town && town->m_town != FoldForSearch(p.m_city) && !town->m_centers.empty() &&
          EndsWithOfTown(FoldForSearch(p.m_name), town->m_town) && !NamesItsOwnTown(p))
      {
        sp.m_doubtfulPosition = std::none_of(town->m_centers.begin(), town->m_centers.end(), [&](ms::LatLon const & c)
        { return ms::DistanceOnEarth(c, p.m_latLon) <= kDoubtfulPositionKm * 1000; });
      }
    }
    // The category is part of the name: "boulangerie" names a bakery as the map's type does.
    auto const nameTokens = SplitTokens(names + " " + FoldForSearch(p.m_label));
    auto const townTokens = SplitTokens(FoldForSearch(p.m_city));

    for (auto const & variant : variants)
      sp.m_textScore = std::max(sp.m_textScore, PlaceTextScore(QueryTokens(variant), nameTokens, townTokens, {}));
    double townFit = 0.0;
    for (auto const & variant : variants)
    {
      auto placeTokens = townTokens;
      placeTokens.insert(placeTokens.end(), nameTokens.begin(), nameTokens.end());
      townFit = std::max(townFit, std::min(TownFit(QueryTokens(variant), {townTokens}),
                                           OtherTownFit(SplitTokens(variant), placeTokens)));
    }
    sp.m_score = sp.m_textScore * townFit;
    if (pivot)
    {
      sp.m_distanceM = ms::DistanceOnEarth(*pivot, p.m_latLon);
      sp.m_score /= 1.0 + sp.m_distanceM / 1000.0 / kDistanceHalfScoreKm;
    }
    sp.m_region = m_region;
    sp.m_packLanguage = m_language;
    if ((p.m_flags & kFlagConfirmedBySirene) == 0)
      sp.m_unverifiedLabel = m_unverifiedLabel;
    res.push_back(std::move(sp));
  }
  std::sort(res.begin(), res.end(), [](auto const & a, auto const & b) { return a.m_score > b.m_score; });
  if (res.size() > maxResults)
    res.resize(maxResults);
  return res;
}

std::vector<ScoredPlace> Pack::SearchCategory(std::vector<std::string> const & categories, std::string const & phrase,
                                              ms::LatLon const & center, double radiusM, size_t maxResults) const
{
  if (categories.empty())
    return {};
  std::lock_guard lock(m_mutex);
  // A box around the center, then the exact distance.
  double const dLat = radiusM / 111320.0;
  double const dLon = dLat / std::max(0.1, std::cos(center.m_lat * M_PI / 180.0));
  std::string in;
  for (auto const & c : categories)
    in += (in.empty() ? "" : ",") + Quote(c);
  for (auto & c : in)
    if (c == '"')
      c = '\'';
  // The app's SQLite has no R*Tree module: the category index, then the box on the columns.
  Statement st(m_db, "SELECT id, lat, lon FROM place WHERE cat IN (" + in +
                         ") AND lat BETWEEN ?1 AND ?2 AND lon BETWEEN ?3 AND ?4");
  if (!st.Get())
    return {};
  sqlite3_bind_double(st.Get(), 1, center.m_lat - dLat);
  sqlite3_bind_double(st.Get(), 2, center.m_lat + dLat);
  sqlite3_bind_double(st.Get(), 3, center.m_lon - dLon);
  sqlite3_bind_double(st.Get(), 4, center.m_lon + dLon);
  std::vector<std::pair<double, int64_t>> near;
  while (st.Step())
  {
    ms::LatLon const ll(sqlite3_column_double(st.Get(), 1), sqlite3_column_double(st.Get(), 2));
    double const d = ms::DistanceOnEarth(center, ll);
    if (d <= radiusM)
      near.emplace_back(d, sqlite3_column_int64(st.Get(), 0));
  }
  std::sort(near.begin(), near.end());
  if (near.size() > maxResults)
    near.resize(maxResults);
  std::vector<int64_t> ids;
  for (auto const & [d, id] : near)
    ids.push_back(id);
  // The category is what was asked: as good as a name match. The center (the town named, or the user) orders them.
  auto res = Score(ids, {phrase}, center, maxResults);
  for (auto & sp : res)
  {
    sp.m_textScore = std::max(sp.m_textScore, kCategoryMatchScore);
    sp.m_score = sp.m_textScore / (1.0 + sp.m_distanceM / 1000.0 / kDistanceHalfScoreKm);
  }
  return res;
}

std::string Pack::GetAttribute(std::string const & stableId, std::string const & key) const
{
  if (!m_hasAttributes || stableId.empty())
    return {};
  std::lock_guard lock(m_mutex);
  Statement st(m_db, "SELECT value FROM attr WHERE sid = ? AND key = ? LIMIT 1");
  if (!st.Get())
    return {};
  sqlite3_bind_text(st.Get(), 1, stableId.c_str(), -1, SQLITE_TRANSIENT);
  sqlite3_bind_text(st.Get(), 2, key.c_str(), -1, SQLITE_TRANSIENT);
  return st.Step() ? ColumnText(st.Get(), 0) : std::string();
}

namespace
{
std::string Today()
{
  time_t const now = time(nullptr);
  std::tm tm{};
  localtime_r(&now, &tm);
  char buf[16];
  std::strftime(buf, sizeof(buf), "%Y-%m-%d", &tm);
  return buf;
}

// The place's hours as they apply today (PACK_FORMAT.md §4): none past hours_valid_until, and a dated exception
// (« fermé le 25 décembre ») instead of the weekly hours on its day.
std::string HoursForToday(Pack const & pack, std::string const & stableId)
{
  auto hours = pack.GetAttribute(stableId, "opening_hours");
  if (hours.empty())
    return {};
  auto const today = Today();
  if (auto const until = pack.GetAttribute(stableId, "hours_valid_until"); !until.empty() && until < today)
    return {};
  auto const exceptions = pack.GetAttribute(stableId, "hours_exceptions");
  if (auto const at = exceptions.find("\"" + today + "\""); at != std::string::npos)
  {
    auto const key = exceptions.find("\"hours\"", at);
    auto const open = key == std::string::npos ? key : exceptions.find('"', exceptions.find(':', key));
    auto const close = open == std::string::npos ? open : exceptions.find('"', open + 1);
    if (close != std::string::npos)
      hours = exceptions.substr(open + 1, close - open - 1);
  }
  return hours;
}

// "parking Houdain", "aire de jeux Bayenghem-lès-Éperlecques", "se garer": a category, around the town named at the
// end of the query (words as typed, small words included), else around the user. Nothing when the rest of the query
// is not a category word of the packs: names are the full-text search's job.
std::vector<ScoredPlace> SearchGeneric(std::vector<std::shared_ptr<Pack>> const & packs, std::string const & folded,
                                       std::optional<ms::LatLon> const & pivot, size_t maxResults)
{
  auto const tokens = SplitTokens(folded);
  if (tokens.empty())
    return {};
  std::optional<ms::LatLon> center;
  size_t whatSize = tokens.size();
  // The longest town at the end, the most populated when two packs or two towns share the name.
  for (size_t k = tokens.size() - 1; k >= 1 && !center; --k)
  {
    std::string town;
    for (size_t i = tokens.size() - k; i < tokens.size(); ++i)
      town += (town.empty() ? "" : " ") + tokens[i];
    int64_t best = -1;
    for (auto const & p : packs)
    {
      for (auto const & c : p->GetCommunes())
      {
        if (c.m_folded == town && c.m_population > best)
        {
          best = c.m_population;
          center = c.m_center;
        }
      }
    }
    if (center)
      whatSize = tokens.size() - k;
  }
  // In the town typed, from the user rather than from its centre.
  if (!center || (pivot && ms::DistanceOnEarth(*center, *pivot) <= kTownReadingRadiusKm * 1000))
    center = pivot;
  if (!center)
    return {};
  std::string what;
  for (size_t i = 0; i < whatSize; ++i)
    what += (what.empty() ? "" : " ") + tokens[i];

  std::vector<std::string> categories;
  for (auto const & p : packs)
  {
    auto const & words = p->GetCategoryWords();
    if (auto const it = words.find(what); it != words.end())
      for (auto const & c : it->second)
        if (std::find(categories.begin(), categories.end(), c) == categories.end())
          categories.push_back(c);
  }
  if (categories.empty())
    return {};
  // Near the town first; once farther when nothing is there (a village without a pharmacy).
  for (double const radiusM : {kGenericRadiusM, kGenericFarRadiusM})
  {
    std::vector<ScoredPlace> res;
    for (auto const & p : packs)
      for (auto & sp : p->SearchCategory(categories, what, *center, radiusM, maxResults))
        res.push_back(std::move(sp));
    if (!res.empty())
      return res;
  }
  return {};
}
}  // namespace

// PlacesIndex ------------------------------------------------------------------------------------------------------

PlacesIndex & PlacesIndex::Instance()
{
  static PlacesIndex instance;
  return instance;
}

bool PlacesIndex::AddPack(std::string const & path)
{
  std::shared_ptr<Pack> pack = Pack::Open(path);
  if (!pack)
    return false;
  std::lock_guard lock(m_mutex);
  m_cache.clear();
  Insert(std::move(pack));
  return true;
}

void PlacesIndex::Insert(std::shared_ptr<Pack> pack)
{
  std::erase_if(m_packs,
                [&](auto const & p) { return p->GetRegion() == pack->GetRegion() && p->GetKind() == pack->GetKind(); });
  m_packs.push_back(std::move(pack));
}

std::optional<std::string> Pack::GetIdentity() const
{
  if (!m_build.empty())
    return m_build;
  if (m_version.empty() && m_sourceDate.empty())
    return {};
  return "version=" + m_version + ";source_date=" + m_sourceDate;
}

size_t PlacesIndex::LoadDirectory(std::string const & dir)
{
  Platform::FilesList files;
  Platform::GetFilesByExt(dir, ".sqlite", files);
  std::sort(files.begin(), files.end());
  std::vector<std::shared_ptr<Pack>> cores, layers;
  for (auto const & f : files)
    if (std::shared_ptr<Pack> pack = Pack::Open(base::JoinPath(dir, f)))
      (pack->GetKind() == "places-osm" ? layers : cores).push_back(std::move(pack));
  // PACK_FORMAT §6: an OpenStreetMap layer is only used beside the core of its zone and of the same build (or, for
  // packs without build up to q3g, the same version and source date). Same rule as PackLayers in android/libs/ev.
  std::erase_if(layers, [&](auto const & layer)
  {
    auto const core =
        std::find_if(cores.begin(), cores.end(), [&](auto const & c) { return c->GetRegion() == layer->GetRegion(); });
    if (core == cores.end())
    {
      LOG(LWARNING, ("OpenStreetMap layer without its core, ignored", layer->GetPath()));
      return true;
    }
    if ((*core)->GetIdentity() != layer->GetIdentity())
    {
      LOG(LWARNING, ("OpenStreetMap layer of another build than its core, ignored", layer->GetPath()));
      return true;
    }
    return false;
  });
  size_t const loaded = cores.size() + layers.size();
  std::lock_guard lock(m_mutex);
  m_cache.clear();
  for (auto & pack : cores)
    Insert(std::move(pack));
  for (auto & pack : layers)
    Insert(std::move(pack));
  return loaded;
}

void PlacesIndex::Clear()
{
  std::lock_guard lock(m_mutex);
  m_packs.clear();
  m_cache.clear();
}

bool PlacesIndex::IsEmpty() const
{
  std::lock_guard lock(m_mutex);
  return m_packs.empty();
}

std::vector<std::string> PlacesIndex::GetRegions() const
{
  std::lock_guard lock(m_mutex);
  std::vector<std::string> res;
  for (auto const & p : m_packs)
    if (std::find(res.begin(), res.end(), p->GetRegion()) == res.end())
      res.push_back(p->GetRegion());
  return res;
}

std::vector<std::shared_ptr<Pack const>> PlacesIndex::GetPacks() const
{
  std::lock_guard lock(m_mutex);
  return {m_packs.begin(), m_packs.end()};
}

std::vector<ScoredPlace> PlacesIndex::Search(std::string const & query, std::optional<ms::LatLon> const & pivot,
                                             size_t maxResults) const
{
  // Pivot to about 500 m, and the day: opening hours are read for today.
  std::string key = query + '\x1f' + std::to_string(maxResults) + '\x1f' + std::to_string(time(nullptr) / 86400);
  if (pivot)
    key += '\x1f' + std::to_string(std::lround(pivot->m_lat * 200)) + ',' +
           std::to_string(std::lround(pivot->m_lon * 200));
  {
    std::lock_guard lock(m_mutex);
    for (auto it = m_cache.begin(); it != m_cache.end(); ++it)
    {
      if (it->first != key)
        continue;
      auto res = it->second;
      if (it != m_cache.begin())
        m_cache.splice(m_cache.begin(), m_cache, it);
      return res;
    }
  }
  auto res = SearchUncached(query, pivot, maxResults);
  std::lock_guard lock(m_mutex);
  m_cache.emplace_front(std::move(key), res);
  if (m_cache.size() > kCacheSize)
    m_cache.pop_back();
  return res;
}

namespace
{
// A word typed for the place's own name ("cmp vienne"): neither its category word nor the start of its town.
bool NameAsked(std::string const & folded, Place const & p)
{
  std::string names = FoldForSearch(p.m_name);
  for (auto const & n : p.m_otherNames)
    names += " " + FoldForSearch(n);
  auto const own = SplitTokens(names);
  auto const label = SplitTokens(FoldForSearch(p.m_label));
  auto const town = SplitTokens(FoldForSearch(p.m_city));
  auto const begins = [](std::vector<std::string> const & words, std::string const & q)
  { return std::any_of(words.begin(), words.end(), [&](std::string const & w) { return w.starts_with(q); }); };
  for (auto const & q : QueryTokens(folded))
    if (q.size() >= 2 && begins(own, q) && !begins(label, q) && !begins(town, q))
      return true;
  return false;
}

// "hopital" finding "Mairie de L'Hôpital-Camfrout": every word typed matched only the town named in the place's name.
// "Parking Lyon Terreaux" and "Parking EFFIA Lyon Terreaux" a few metres apart: one place told by two sources, the
// longer name adding its operator. At least two words of its own, beyond the category, in the shorter name.
bool SameNamedWithOperator(Place const & a, Place const & b)
{
  if (a.m_label != b.m_label)
    return false;
  auto const label = SplitTokens(FoldForSearch(a.m_label));
  auto ta = SplitTokens(FoldForSearch(a.m_name));
  auto tb = SplitTokens(FoldForSearch(b.m_name));
  if (ta.size() > tb.size())
    std::swap(ta, tb);
  size_t own = 0;
  for (auto const & t : ta)
  {
    if (std::find(tb.begin(), tb.end(), t) == tb.end())
      return false;
    if (std::find(label.begin(), label.end(), t) == label.end() && !kStopWords.count(t))
      ++own;
  }
  return own >= 2 && ta.size() < tb.size();
}

bool OnlyTownMatched(std::string const & folded, Place const & p)
{
  auto const town = SplitTokens(FoldForSearch(p.m_city));
  auto const label = SplitTokens(FoldForSearch(p.m_label));
  std::string names = FoldForSearch(p.m_name);
  for (auto const & n : p.m_otherNames)
    names += " " + FoldForSearch(n);
  std::vector<std::string> own;
  std::vector<std::string> ownTown;
  for (auto const & t : SplitTokens(names))
    (std::find(town.begin(), town.end(), t) == town.end() ? own : ownTown).push_back(t);
  auto const begins = [](std::vector<std::string> const & words, std::string const & q)
  { return std::any_of(words.begin(), words.end(), [&](std::string const & w) { return w.starts_with(q); }); };
  bool matched = false;
  for (auto const & q : QueryTokens(folded))
  {
    if (q.size() < 2)
      continue;
    // A word found elsewhere, or nowhere (a typo the trigrams matched), keeps the place as it is.
    if (begins(label, q) || begins(own, q) || !begins(ownTown, q))
      return false;
    matched = true;
  }
  return matched;
}
}  // namespace

std::vector<ScoredPlace> PlacesIndex::SearchUncached(std::string const & query, std::optional<ms::LatLon> const & pivot,
                                                     size_t maxResults) const
{
  std::vector<std::shared_ptr<Pack>> packs;
  {
    std::lock_guard lock(m_mutex);
    packs = m_packs;
  }
  if (packs.empty())
    return {};

  std::string const folded = FoldForSearch(query);
  if (folded.empty())
    return {};

  // Brand nicknames ("macdo" -> "mcdonald s"), longest variant first.
  std::vector<std::string> variants = {folded};
  std::vector<std::pair<std::string, std::string>> synonyms;
  for (auto const & p : packs)
    for (auto const & kv : p->GetSynonyms())
      synonyms.emplace_back(kv);
  std::sort(synonyms.begin(), synonyms.end(),
            [](auto const & a, auto const & b) { return a.first.size() > b.first.size(); });
  std::string const padded = " " + folded + " ";
  for (auto const & [variant, canonical] : synonyms)
  {
    auto const pos = padded.find(" " + variant + " ");
    if (pos == std::string::npos)
      continue;
    std::string replaced = padded;
    replaced.replace(pos + 1, variant.size(), canonical);
    strings::Trim(replaced);
    variants.push_back(replaced);
    break;
  }

  std::vector<ScoredPlace> all;
  for (auto const & p : packs)
  {
    auto r = p->Search(variants, pivot, maxResults);
    std::move(r.begin(), r.end(), std::back_inserter(all));
  }
  // The places of the category asked for, by their category: « Parking de la mairie » is not a town hall.
  std::set<std::pair<std::string, std::string>> ofCategoryAsked;
  std::set<std::string> askedLabels;
  for (auto & sp : SearchGeneric(packs, folded, pivot, maxResults))
  {
    ofCategoryAsked.emplace(sp.m_region, sp.m_place.m_stableId);
    askedLabels.insert(sp.m_place.m_label);
    all.push_back(std::move(sp));
  }
  bool townNamed = false;

  // A query naming a commune ("carrefour roye") is also read as its rest around that commune, scored with a short
  // distance from it: the better of the two readings counts for each place. The reading from the user is never
  // dropped: "action abbeville" typed in Abbeville keeps its nearest store.
  std::vector<std::string> regions;
  for (auto const & p : packs)
    regions.push_back(p->GetRegion());
  if (auto const town = NationalIndex::Instance().ReadTown(SplitTokens(folded), pivot, regions);
      town && !town->m_rest.empty())
  {
    townNamed = true;
    std::string const rest = strings::JoinStrings(town->m_rest, " ");
    std::vector<std::string> restVariants = {rest};
    for (auto const & [variant, canonical] : synonyms)
    {
      std::string const p = " " + rest + " ";
      if (auto const pos = p.find(" " + variant + " "); pos != std::string::npos)
      {
        std::string replaced = p;
        replaced.replace(pos + 1, variant.size(), canonical);
        strings::Trim(replaced);
        restVariants.push_back(replaced);
        break;
      }
    }
    bool foundInTown = false;
    // In the town typed, its places are ordered from the user ("parking amiens" in Amiens: the one next to them).
    bool const userInTown =
        pivot && std::any_of(town->m_centers.begin(), town->m_centers.end(), [&](ms::LatLon const & c)
    { return ms::DistanceOnEarth(c, *pivot) <= kTownReadingRadiusKm * 1000; });
    for (auto const & center : town->m_centers)
    {
      for (auto const & p : packs)
      {
        for (auto & sp : p->Search(restVariants, center, maxResults))
        {
          double const d = ms::DistanceOnEarth(center, sp.m_place.m_latLon);
          if (d > kTownReadingRadiusKm * 1000)
            continue;
          sp.m_distanceM = pivot ? ms::DistanceOnEarth(*pivot, sp.m_place.m_latLon) : -1.0;
          sp.m_score = sp.m_textScore / (1.0 + (userInTown ? sp.m_distanceM : d) / 1000.0 / kTownReadingHalfScoreKm);
          foundInTown = foundInTown || sp.m_textScore >= kMinPlaceTextScore;
          auto const same = std::find_if(all.begin(), all.end(), [&](ScoredPlace const & a)
          { return a.m_place.m_stableId == sp.m_place.m_stableId && a.m_region == sp.m_region; });
          if (same == all.end())
            all.push_back(std::move(sp));
          else if (sp.m_score > same->m_score)
            same->m_score = sp.m_score;
        }
      }
    }
    // What is asked exists in that town: what was found from the user only, out of the town and not named after it,
    // answers another question ("carrefour market moreiul" typed in Amiens is not the store of Amiens). Kept, below.
    // Nothing there ("aire de jeux willencourt", a village): the nearest ones from the user stay as they are.
    if (foundInTown)
    {
      auto const townWords = SplitTokens(town->m_typed.empty() ? town->m_town : town->m_typed);
      auto const queryWords = SplitTokens(folded);
      for (auto & sp : all)
      {
        bool const inTown = std::any_of(town->m_centers.begin(), town->m_centers.end(), [&](ms::LatLon const & c)
        { return ms::DistanceOnEarth(c, sp.m_place.m_latLon) <= kTownReadingRadiusKm * 1000; });
        if (inTown)
        {
          sp.m_inNamedTown = true;
          continue;
        }
        auto const nameWords = SplitTokens(FoldForSearch(sp.m_place.m_name));
        // Named with every word typed, in order: the town is part of its name ("musee d orsay" from afar is
        // « Musée d'Orsay » in Paris, not a museum of Orsay), as near as the town's own places.
        if (!userInTown && town->m_typed.empty() &&
            std::search(nameWords.begin(), nameWords.end(), queryWords.begin(), queryWords.end()) != nameWords.end())
          sp.m_score = std::max(sp.m_score, sp.m_textScore);
        else if (std::search(nameWords.begin(), nameWords.end(), townWords.begin(), townWords.end()) == nameWords.end())
          sp.m_score *= kOutOfNamedTownFactor;
      }
      // "parking <town>": the town's named parkings take the places of its many named only « Parking », of the same
      // kind. Only their order changes: the scores they hold among the other results stay the same.
      std::map<std::string, std::vector<ScoredPlace *>> byKind;
      // Only the places of the commune itself (or of no known commune, near its centre): a named parking of the next
      // town is not closer to what was asked.
      for (auto & sp : all)
        if (sp.m_inNamedTown && (sp.m_place.m_city.empty() || FoldForSearch(sp.m_place.m_city) == town->m_town))
          byKind[sp.m_place.m_label].push_back(&sp);
      for (auto & [kind, group] : byKind)
      {
        // A named place goes before one named only « Parking » unless that one is much nearer, however many names
        // the town has: a village's only named car park 2 km away does not pass the one next to the user.
        std::vector<double> scores;
        for (auto const * sp : group)
          scores.push_back(sp->m_score);
        std::sort(scores.begin(), scores.end(), std::greater<>());
        // Ordered by the distance in the town, from the user there or else from its centre.
        auto const rank = [&](ScoredPlace const * sp)
        {
          double d = userInTown ? sp->m_distanceM : std::numeric_limits<double>::max();
          if (!userInTown)
            for (auto const & c : town->m_centers)
              d = std::min(d, ms::DistanceOnEarth(c, sp->m_place.m_latLon));
          double const factor = NamedOnlyByItsCategory(sp->m_place) ? kNamedOnlyByCategoryInTownFactor : 1.0;
          return sp->m_textScore * factor / (1.0 + d / 1000.0 / kTownReadingHalfScoreKm);
        };
        std::stable_sort(group.begin(), group.end(),
                         [&](ScoredPlace const * a, ScoredPlace const * b) { return rank(a) > rank(b); });
        for (size_t i = 0; i < group.size(); ++i)
          group[i]->m_score = scores[i];
      }
    }
  }
  for (auto & sp : all)
  {
    // A category answer the name does not support is kept for its name ("cmp vienne") but not as the category.
    if (!NameAsked(folded, sp.m_place))
      sp.m_score *= sp.m_categoryFactor;
    if (sp.m_doubtfulPosition)
      sp.m_score *= kDoubtfulPositionFactor;
    if (OnlyTownMatched(folded, sp.m_place))
      sp.m_score *= kWeakCategoryFactor;
    // Only a category asked ("gare vienne"): a place of another one is named after it, it is not one (« Pharmacie
    // de la Gare »).
    else if (!askedLabels.empty() && askedLabels.count(sp.m_place.m_label) == 0 &&
             !NameStartsAsTyped(folded, sp.m_place))
      sp.m_score *= kWeakCategoryFactor;
  }
  // Equal scores (the town's places of one kind share their scores out): the nearest first.
  std::sort(all.begin(), all.end(), [](auto const & a, auto const & b)
  { return a.m_score > b.m_score || (a.m_score == b.m_score && a.m_distanceM < b.m_distanceM); });

  // Packs of neighbouring regions may hold the same place near their border.
  std::vector<ScoredPlace> res;
  for (auto & sp : all)
  {
    if (res.size() >= maxResults)
      break;
    auto const name = FoldForSearch(sp.m_place.m_name);
    bool const dup = std::any_of(res.begin(), res.end(), [&](ScoredPlace const & r)
    {
      return ms::DistanceOnEarth(r.m_place.m_latLon, sp.m_place.m_latLon) <= 100.0 &&
             (NamesMatch(FoldForSearch(r.m_place.m_name), name) || SameNamedWithOperator(r.m_place, sp.m_place));
    });
    if (!dup)
      res.push_back(std::move(sp));
  }
  // Opening hours come from the OpenStreetMap layer of the place's region, for its own places and the core's.
  for (auto & sp : res)
  {
    sp.m_ofCategoryWord = ofCategoryAsked.count({sp.m_region, sp.m_place.m_stableId}) > 0;
    sp.m_categoryAsked = townNamed && sp.m_ofCategoryWord;
    for (auto const & p : packs)
    {
      if (p->GetRegion() != sp.m_region)
        continue;
      sp.m_openingHours = HoursForToday(*p, sp.m_place.m_stableId);
      if (!sp.m_openingHours.empty())
        break;
    }
  }
  return res;
}
}  // namespace volt
}  // namespace search
