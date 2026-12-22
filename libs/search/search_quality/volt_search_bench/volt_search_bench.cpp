// VoltNav search benchmark: runs real-life queries from a fixed user position, the way the Android app does
// (map viewport around the user, query typed without a trailing space), and reports where the expected place
// ranks. See tools/volt/search_bench/README.md.

#include "search/search_quality/helpers.hpp"

#include "search/search_tests_support/test_search_engine.hpp"
#include "search/search_tests_support/test_search_request.hpp"

#include "search/result.hpp"
#include "search/search_params.hpp"
#include "search/volt/addresses.hpp"
#include "search/volt/national_index.hpp"
#include "search/volt/places.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/data_source.hpp"
#include "indexer/search_string_utils.hpp"

#include "geometry/mercator.hpp"

#include "platform/platform_tests_support/helpers.hpp"

#include "base/assert.hpp"
#include "base/logging.hpp"
#include "base/string_utils.hpp"
#include "base/timer.hpp"

#include <sys/resource.h>

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <map>
#include <memory>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#include <gflags/gflags.h>

DEFINE_string(data_path, "", "Path to data directory (resources dir)");
DEFINE_string(mwm_path, "", "Path to mwm files (writable dir)");
DEFINE_string(mwm_list_path, "", "File with the mwm names to load, one per line");
DEFINE_bool(typing, false,
            "Search every prefix of each query as typed (2 characters and more): latency percentiles of the first "
            "and the final results, and how often the first result changes once the query is complete enough.");
DEFINE_bool(viewport_mode, false, "Search the viewport only, as the app does for the map marks before its list");
DEFINE_bool(warm, false, "--typing: run every prefix once before measuring (warm caches); cold otherwise");
DEFINE_int32(keystroke_ms, 0,
             "--typing in real time: one character every N ms, with the app's debounce (200 ms, 400 after a "
             "one-letter word), its 800 ms minimum life of a running search and the cancellation of the previous "
             "one; latencies counted from the last keystroke. 0: every prefix run to its end, one after the other");
DEFINE_int32(backspace, 0, "--keystroke_ms: then delete this many characters, one per keystroke");
DEFINE_int32(debounce_ms, 200, "--keystroke_ms: wait after a keystroke (SearchRefine.DEBOUNCE_MS)");
DEFINE_int32(short_debounce_ms, 400, "--keystroke_ms: wait after a one-letter last word (SHORT_LAST_WORD_DEBOUNCE_MS)");
DEFINE_int32(min_life_ms, 800, "--keystroke_ms: a running search is kept at least this long (SearchThrottle)");
DEFINE_bool(cancel_on_keystroke, false,
            "--keystroke_ms: a keystroke cancels the running search at once (its text is obsolete), before the wait");
DEFINE_bool(cancel_after_first_batch, false,
            "--keystroke_ms: the minimum life only holds until the running search has shown results (Alpha 5.1 study)");
DEFINE_bool(keep_if_blank, false,
            "--keystroke_ms: the minimum life only holds while no list fitting the text is on screen (Alpha 5.1 study)");
DEFINE_bool(explain_top, false,
            "--typing without --keystroke_ms: for every prefix, who leads and where the expected place is (stability "
            "study: identity, source, type, distances)");
DEFINE_int32(max_wait_ms, -1,
             "--keystroke_ms: a search starts at the latest this long after the first keystroke still waiting, even "
             "if typing goes on (-1: the wait restarts at every keystroke, as the app does)");
DEFINE_int32(delete_debounce_ms, -1, "--keystroke_ms: wait after a deletion (-1: as any keystroke)");
DEFINE_int32(paste_debounce_ms, -1, "--keystroke_ms: wait after several characters at once (-1: as any keystroke)");
DEFINE_bool(paste, false, "--keystroke_ms: the whole query arrives in one keystroke (paste, voice, history)");
DEFINE_string(scenarios, "", "TSV file with the queries");
DEFINE_string(locale, "fr", "Locale of the queries");
DEFINE_int32(top, 5, "Number of results printed for every query");
DEFINE_bool(ranking, false, "Print the ranking info of the printed results");
DEFINE_double(viewport_km, 10.0, "Half side of the square viewport around the user, km");
DEFINE_string(taxonomy_dir, "",
              "VoltNav Places taxonomy (map_osm.tsv, categories.tsv): a categorie query then needs a result of the "
              "expected category, as voltplaces corpus.hit() does");
DEFINE_bool(category_only, false,
            "With --taxonomy_dir, a categorie or autour query is right with any place of the expected category near "
            "the target, whatever its name, exactly as corpus.hit() (the name is required otherwise)");
DEFINE_string(packs_dir, "", "Directory of VoltNav Places and address packs merged into the results (none if empty)");

using namespace search;
using namespace search::search_quality;
using namespace search::tests_support;

namespace
{
struct Scenario
{
  std::string m_id;
  std::string m_kind;
  std::string m_query;
  double m_userLat = 0;
  double m_userLon = 0;
  std::string m_expectedName;  // Normalized substring of the expected result's name.
  double m_expectedLat = 0;
  double m_expectedLon = 0;
  double m_radiusM = 0;
  std::string m_expectedCat;  // Column 11: Places category or osm:key=value, "-" for none.
  std::string m_note;
  /// Other right answers, from "alt:lat,lon|lat,lon" in the note (another shop of the brand in the named town).
  std::vector<m2::PointD> m_alternatives;
};

std::string Normalize(std::string const & s)
{
  return strings::ToUtf8(NormalizeAndSimplifyString(s));
}

bool ReadScenarios(std::string const & path, std::vector<Scenario> & out)
{
  std::ifstream in(path);
  if (!in)
    return false;
  std::string line;
  while (std::getline(in, line))
  {
    if (line.empty() || line[0] == '#')
      continue;
    std::vector<std::string> f;
    strings::Tokenize(line, "\t", [&f](std::string_view t) { f.emplace_back(t); });
    // Tokenize skips empty fields, so the file uses "-" for "no expected name".
    if (f.size() < 9)
    {
      LOG(LERROR, ("Bad line", line));
      continue;
    }
    Scenario s;
    s.m_id = f[0];
    s.m_kind = f[1];
    s.m_query = f[2];
    s.m_expectedName = f[5] == "-" ? "" : Normalize(f[5]);
    if (!strings::to_double(f[3], s.m_userLat) || !strings::to_double(f[4], s.m_userLon) ||
        !strings::to_double(f[6], s.m_expectedLat) || !strings::to_double(f[7], s.m_expectedLon) ||
        !strings::to_double(f[8], s.m_radiusM))
    {
      LOG(LERROR, ("Bad coordinates", line));
      continue;
    }
    if (f.size() > 9)
      s.m_note = f[9];
    if (f.size() > 10 && f[10] != "-")
      s.m_expectedCat = f[10];
    if (auto const at = s.m_note.find("alt:"); at != std::string::npos)
    {
      auto const end = s.m_note.find_first_of(" \t", at);
      for (auto const & pt : strings::Tokenize<std::string>(s.m_note.substr(at + 4, end - at - 4), "|"))
      {
        double lat = 0, lon = 0;
        auto const ll = strings::Tokenize<std::string>(pt, ",");
        if (ll.size() == 2 && strings::to_double(ll[0], lat) && strings::to_double(ll[1], lon))
          s.m_alternatives.push_back(mercator::FromLatLon(lat, lon));
      }
    }
    out.push_back(std::move(s));
  }
  return true;
}

std::string ResultName(Result const & r)
{
  std::string s = r.GetString();
  if (!r.GetAddress().empty())
    s += ", " + r.GetAddress();
  return s;
}

/// Identity of a destination, stable from one list to the next: two shops of the same name stay apart. A map feature
/// by its feature id; a Places pack place by its name and position (~1 m; packs give no id to the engine's results).
std::string ResultKey(Result const & r)
{
  switch (r.GetResultType())
  {
  case Result::Type::Feature: return "f:" + DebugPrint(r.GetFeatureID());
  case Result::Type::PureSuggest:
  case Result::Type::SuggestFromFeature: return "s:" + r.GetSuggestionString();
  default: break;
  }
  std::string k = (r.GetResultType() == Result::Type::VoltPlace ? "p:" : "o:") + r.GetString();
  if (r.HasPoint())
  {
    auto const ll = mercator::ToLatLon(r.GetFeatureCenter());
    k += "@" + std::to_string(std::lround(ll.m_lat * 1e5)) + "," + std::to_string(std::lround(ll.m_lon * 1e5));
  }
  return k;
}

std::string TopKeys(std::vector<Result> const & rs, size_t n)
{
  std::string k;
  for (size_t i = 0; i < rs.size() && i < n; ++i)
    k += ResultKey(rs[i]) + "|";
  return k;
}

// Places taxonomy, to judge a categorie query as voltplaces corpus.hit() does.
struct Taxonomy
{
  std::vector<std::pair<std::string, std::string>> m_osm;  // "amenity=bank" -> "services.bank", in order.
  std::map<std::string, std::string> m_byLabel;            // French label -> category id.

  bool Load(std::string const & dir)
  {
    auto const rows = [](std::string const & path, auto && fn)
    {
      std::ifstream in(path);
      std::string line;
      bool any = false;
      while (std::getline(in, line))
      {
        if (line.empty() || line[0] == '#')
          continue;
        std::vector<std::string> f;
        std::stringstream ss(line);
        for (std::string c; std::getline(ss, c, '\t');)
          f.push_back(c);
        fn(f);
        any = true;
      }
      return any;
    };
    bool const a = rows(dir + "/map_osm.tsv", [&](auto const & f)
    {
      if (f.size() >= 2)
        m_osm.emplace_back(f[0], f[1]);
    });
    bool const b = rows(dir + "/categories.tsv", [&](auto const & f)
    {
      if (f.size() >= 3 && f[0] != "id")
        m_byLabel[f[2]] = f[0];
    });
    return a && b;
  }

  std::string FromOsm(std::string const & kv) const
  {
    for (auto const & [k, c] : m_osm)
      if (k == kv)
        return c;
    return {};
  }

  // A map feature by its types ("amenity-parking-underground" tries amenity=parking_underground, then
  // amenity=parking); a pack place by its category label.
  std::string Of(Result const & r) const
  {
    if (r.GetResultType() == Result::Type::VoltPlace)
    {
      auto const it = m_byLabel.find(r.GetLocalizedFeatureType());
      return it == m_byLabel.end() ? std::string() : it->second;
    }
    if (r.GetResultType() != Result::Type::Feature)
      return {};
    auto const parts = strings::Tokenize<std::string>(classif().GetReadableObjectName(r.GetFeatureType()), "-");
    if (parts.size() < 2)
      return {};
    for (size_t n = parts.size(); n >= 2; --n)
    {
      std::string v = parts[1];
      for (size_t i = 2; i < n; ++i)
        v += "_" + parts[i];
      if (auto c = FromOsm(parts[0] + "=" + v); !c.empty())
        return c;
    }
    return {};
  }
};

Taxonomy g_taxonomy;
bool g_useTaxonomy = false;

// Returns the 1-based rank of the expected place, 0 if absent.
size_t FindExpected(Scenario const & s, std::vector<Result> const & results)
{
  std::string expectedCat;
  if (g_useTaxonomy && (s.m_kind == "categorie" || s.m_kind == "autour") && !s.m_expectedCat.empty())
    expectedCat = s.m_expectedCat.starts_with("osm:") ? g_taxonomy.FromOsm(s.m_expectedCat.substr(4)) : s.m_expectedCat;
  auto const expected = mercator::FromLatLon(s.m_expectedLat, s.m_expectedLon);
  auto const near = [&](m2::PointD const & p)
  {
    if (mercator::DistanceOnEarth(p, expected) <= s.m_radiusM)
      return true;
    for (auto const & alt : s.m_alternatives)
      if (mercator::DistanceOnEarth(p, alt) <= s.m_radiusM)
        return true;
    return false;
  };
  for (size_t i = 0; i < results.size(); ++i)
  {
    auto const & r = results[i];
    if (!r.HasPoint() || !near(r.GetFeatureCenter()))
      continue;
    if (!expectedCat.empty() && g_taxonomy.Of(r) != expectedCat)
      continue;
    if ((FLAGS_category_only && !expectedCat.empty()) || s.m_expectedName.empty() ||
        Normalize(r.GetString()).find(s.m_expectedName) != std::string::npos)
      return i + 1;
  }
  return 0;
}

/// The app's search launching (SearchFragment.runSearchDebounced/runSearch, SearchRefine.debounceMs,
/// SearchThrottle): what a person typing at a steady pace actually waits for.
class KeystrokeRequest : public TestSearchRequest
{
public:
  using TestSearchRequest::TestSearchRequest;

  void StartKeepingHandle() { m_handle = m_engine.Search(m_params); }
  void Cancel()
  {
    if (auto h = m_handle.lock())
      h->Cancel();
  }
  bool Done() const
  {
    std::lock_guard<std::mutex> lock(m_mu);
    return m_done;
  }
  bool WaitFor(std::chrono::milliseconds timeout)
  {
    std::unique_lock<std::mutex> lock(m_mu);
    return m_cv.wait_for(lock, timeout, [this] { return m_done; });
  }
  size_t NumBatches() const
  {
    std::lock_guard<std::mutex> lock(m_mu);
    return m_batches.size();
  }
  std::string const & Query() const { return m_params.m_query; }
  // Since the submission (the engine runs one search at a time: a search may wait for the previous one).
  double StartedAfterMs() const
  {
    std::lock_guard<std::mutex> lock(m_mu);
    return std::chrono::duration<double, std::milli>(m_startTime).count();
  }
  double EndedAfterMs() const
  {
    std::lock_guard<std::mutex> lock(m_mu);
    return std::chrono::duration<double, std::milli>(m_endTime).count();
  }

  bool HasShown() const
  {
    std::lock_guard<std::mutex> lock(m_mu);
    return m_firstResultsTime != TimeDurationT{};
  }

  int64_t m_submitMs = 0;  // Session time of the submission.

private:
  std::weak_ptr<ProcessorHandle> m_handle;
};

int64_t DebounceMs(std::string const & text)
{
  // SearchRefine.debounceMs: 400 ms after a one-letter last word of a query of two words or more, 200 otherwise.
  std::vector<std::string> words;
  strings::Tokenize(text, " ", [&words](std::string_view w) { words.emplace_back(w); });
  bool const shortLast = words.size() >= 2 && strings::MakeUniString(words.back()).size() == 1 && text.back() != ' ';
  return shortLast ? FLAGS_short_debounce_ms : FLAGS_debounce_ms;
}

/// SearchRefine.significantChars: letters and digits; below 2 the app does not search (and stops the running one).
size_t SignificantChars(std::string const & text)
{
  size_t n = 0;
  for (auto const c : strings::MakeUniString(text))
    if (c > 127 || std::isalnum(static_cast<int>(c)))
      ++n;
  return n;
}

/// SearchThrottle.resultsFit: results of |searched| may stay while the field holds |current| typed further.
bool ResultsFit(std::string const & searched, std::string const & current)
{
  auto const norm = [](std::string const & q)
  {
    std::string out;
    bool space = false;
    for (auto const c : strings::MakeUniString(q))
    {
      if (c == ' ' || c == '\t')
      {
        space = !out.empty();
        continue;
      }
      if (space)
        out += ' ';
      space = false;
      out += strings::ToUtf8(strings::MakeLowerCase(strings::UniString(1, c)));
    }
    return out;
  };
  auto const s = norm(searched);
  return !s.empty() && norm(current).starts_with(s);
}

struct KeystrokeOutcome
{
  std::unique_ptr<KeystrokeRequest> m_final;
  int64_t m_finalStartMs = 0;  // Since the last keystroke.
  size_t m_started = 0;
  size_t m_cancelled = 0;
  size_t m_shownBefore = 0;                                 // Earlier searches that showed a list before the final one.
  size_t m_neverEnded = 0;                                  // Searches that sent no end marker within 20 s.
  std::vector<std::unique_ptr<KeystrokeRequest>> m_leaked;  // Kept alive: the engine may still call them.
  // Replay of the screen (ReplayScreen): keystrokes and searches started, in session time.
  std::vector<std::pair<int64_t, std::string>> m_keys;
  struct Start
  {
    int64_t m_ms;
    std::string m_text;
    KeystrokeRequest const * m_req;  // Null for a search that never ended (its results are not read).
  };
  std::vector<Start> m_starts;
  std::vector<std::unique_ptr<KeystrokeRequest>> m_ended;  // Earlier searches, kept for the replay.
};

template <typename MakeParams>
KeystrokeOutcome TypeInRealTime(TestSearchEngine & engine, std::vector<std::string> const & texts, int64_t keystrokeMs,
                                MakeParams const & makeParams)
{
  int64_t const kMinLifeMs = FLAGS_min_life_ms;  // SearchThrottle.DEFAULT_MIN_LIFE_MS.
  using Clock = std::chrono::steady_clock;
  auto const t0 = Clock::now();
  auto const now = [&t0] { return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - t0).count(); };
  std::vector<std::unique_ptr<KeystrokeRequest>> old;
  std::unique_ptr<KeystrokeRequest> running;
  int64_t runningStart = 0, pendingAt = -1, pendingSince = -1;
  std::string runningText, text;
  std::string shownText;  // Text whose results are on screen (SearchFragment.mShownQuery), empty if none.
  size_t next = 0;
  KeystrokeOutcome out;
  int64_t const lastKeystroke = keystrokeMs * static_cast<int64_t>(texts.size() - 1);
  while (true)
  {
    int64_t const t = now();
    if (next < texts.size() && t >= keystrokeMs * static_cast<int64_t>(next))
    {
      auto const before = strings::MakeUniString(text).size();
      text = texts[next++];
      out.m_keys.emplace_back(t, text);
      auto const after = strings::MakeUniString(text).size();
      int64_t wait = DebounceMs(text);
      if (after < before && FLAGS_delete_debounce_ms >= 0)
        wait = FLAGS_delete_debounce_ms;
      else if (after > before + 1 && FLAGS_paste_debounce_ms >= 0)
        wait = FLAGS_paste_debounce_ms;
      if (FLAGS_max_wait_ms >= 0)
      {
        if (pendingSince < 0)
          pendingSince = t;
        pendingAt = std::min(t + wait, pendingSince + FLAGS_max_wait_ms);
      }
      else
        pendingAt = t + wait;
      if (!shownText.empty() && !ResultsFit(shownText, text))
        shownText.clear();
      if (FLAGS_cancel_on_keystroke && running && !running->Done())
      {
        running->Cancel();
        ++out.m_cancelled;
      }
      if (SignificantChars(text) < 2)
      {
        pendingAt = pendingSince = -1;
        if (running && !running->Done())
        {
          running->Cancel();
          ++out.m_cancelled;
        }
      }
    }
    if (running && !runningText.empty() && runningText != shownText && ResultsFit(runningText, text) &&
        running->HasShown())
      shownText = runningText;
    if (pendingAt >= 0 && t >= pendingAt)
    {
      bool hold = running && !running->Done() && t - runningStart < kMinLifeMs;
      if (hold && FLAGS_cancel_after_first_batch && running->HasShown())
        hold = false;
      if (hold && FLAGS_keep_if_blank && !shownText.empty())
        hold = false;
      if (hold)
      {
        pendingAt = runningStart + kMinLifeMs;
      }
      else
      {
        if (running && !running->Done())
        {
          running->Cancel();
          ++out.m_cancelled;
        }
        if (running)
          old.push_back(std::move(running));
        running = std::make_unique<KeystrokeRequest>(engine, makeParams(text));
        running->m_submitMs = t;
        pendingSince = -1;
        running->StartKeepingHandle();
        out.m_starts.push_back({t, text, running.get()});
        runningStart = t;
        runningText = text;
        pendingAt = -1;
        ++out.m_started;
      }
    }
    if (next == texts.size() && pendingAt < 0 && running && runningText == texts.back() && running->Done())
      break;
    std::this_thread::sleep_for(std::chrono::milliseconds(1));
  }
  for (auto & r : old)
  {
    // A search that never sends its end marker, even cancelled, is a bug of the engine: reported, not waited for.
    if (!r->WaitFor(std::chrono::seconds(20)))
    {
      ++out.m_neverEnded;
      LOG(LWARNING, ("Search never ended:", r->Query(), "batches", r->NumBatches()));
      std::cerr << "NEVER_ENDED\t" << r->Query() << "\tbatches " << r->NumBatches() << "\n";
      for (auto & st : out.m_starts)
        if (st.m_req == r.get())
          st.m_req = nullptr;
      out.m_leaked.push_back(std::move(r));
      continue;
    }
    for (auto const & b : r->Batches())
      if (!b.m_results.empty())
      {
        ++out.m_shownBefore;
        break;
      }
    out.m_ended.push_back(std::move(r));
  }
  out.m_finalStartMs = runningStart - lastKeystroke;
  out.m_final = std::move(running);
  return out;
}

std::vector<std::string> FoldedTokens(std::string const & s)
{
  std::vector<std::string> out;
  auto const u = NormalizeAndSimplifyString(s);
  strings::UniString cur;
  for (auto const c : u)
  {
    if (strings::IsASCIIDigit(c) || strings::IsASCIILatin(c) || c > 127)
      cur.push_back(c);
    else if (!cur.empty())
      out.push_back(strings::ToUtf8(cur)), cur.clear();
  }
  if (!cur.empty())
    out.push_back(strings::ToUtf8(cur));
  return out;
}

bool RowMatches(std::vector<std::string> const & words, Result const & r)
{
  std::vector<std::string> tw;
  for (auto const * t : {&r.GetString(), &r.GetAddress()})
    for (auto & w : FoldedTokens(*t))
      tw.push_back(std::move(w));
  if (r.IsSuggest())
    for (auto & w : FoldedTokens(r.GetSuggestionString()))
      tw.push_back(std::move(w));
  if (r.GetResultType() == Result::Type::Feature || r.GetResultType() == Result::Type::VoltPlace)
    for (auto & w : FoldedTokens(r.GetLocalizedFeatureType()))
      tw.push_back(std::move(w));
  return std::all_of(words.begin(), words.end(), [&](std::string const & w)
  { return std::any_of(tw.begin(), tw.end(), [&](std::string const & x) { return x.starts_with(w); }); });
}

/// SearchRefine.keep (SearchAdapter.narrowTo): the rows whose name, type or address still begin every word typed;
/// all of them when none would (the list never empties while the engine works).
std::vector<Result> NarrowTo(std::string const & query, std::vector<Result> const & rows)
{
  auto const words = FoldedTokens(query);
  if (words.empty())
    return rows;
  std::vector<Result> kept;
  for (auto const & r : rows)
    if (RowMatches(words, r))
      kept.push_back(r);
  return kept.empty() ? rows : kept;
}

/// Whether the name of |r| alone begins every word typed (a leader that answers the whole text).
bool NameCovers(std::vector<std::string> const & words, Result const & r)
{
  auto const tw = FoldedTokens(r.GetString());
  return !words.empty() && std::all_of(words.begin(), words.end(), [&](std::string const & w)
  { return std::any_of(tw.begin(), tw.end(), [&](std::string const & x) { return x.starts_with(w); }); });
}

/// Alpha 5.1 study: the first row shown stays first while still answering the text, unless the engine's new leader
/// is clearly better (its name answers every word and the kept one's does not) or it fell below the 3rd row.
void KeepLeader(std::string const & field, std::vector<Result> const & shown, std::vector<Result> & rows)
{
  if (shown.empty() || rows.empty())
    return;
  auto const key = ResultKey(shown[0]);
  if (ResultKey(rows[0]) == key)
    return;
  auto const words = FoldedTokens(field);
  for (size_t k = 1; k < rows.size() && k < 3; ++k)
  {
    if (ResultKey(rows[k]) != key)
      continue;
    if (!RowMatches(words, rows[k]) || (NameCovers(words, rows[0]) && !NameCovers(words, rows[k])))
      return;
    std::rotate(rows.begin(), rows.begin() + k, rows.begin() + k + 1);
    return;
  }
}

/// What the person sees, replayed from the keystrokes and the batches of every search as SearchFragment handles
/// them (onTextChanged: rows that no longer fit are dropped, the others narrowed; onResultsUpdate: only the latest
/// search, and only while its text still fits the field). Times since the last keystroke, -1 when never.
struct Screen
{
  double m_engineFirst = -1;    // First non-empty batch of the final search.
  double m_shownFirst = -1;     // First moment a list is on screen (0 if one already is at the last keystroke).
  double m_relevant = -1;       // Expected place in the top 5 shown.
  double m_durable = -1;        // ... and staying there until the end.
  double m_top1Settled = -1;    // Last change of the first row (0 if none since the last keystroke).
  double m_top5Settled = -1;    // Last change of the 5 first rows.
  double m_end = -1;            // End marker of the final search.
  double m_emptyAfterLast = 0;  // Blank list (2 characters and more typed) after the last keystroke.
  double m_emptyTotal = 0;      // ... over the whole typing.
  size_t m_finalRank = 0;
  size_t m_changes = 0;  // Changes of the 5 first rows over the whole typing.
  std::string m_top;
};

Screen ReplayScreen(Scenario const & s, KeystrokeOutcome const & out, bool keepLeader = false)
{
  struct Event
  {
    double m_t;
    int m_kind;  // 0 keystroke, 1 search started, 2 batch.
    size_t m_i;
    std::vector<Result> const * m_results;
  };
  std::vector<Event> ev;
  for (size_t i = 0; i < out.m_keys.size(); ++i)
    ev.push_back({static_cast<double>(out.m_keys[i].first), 0, i, nullptr});
  for (size_t i = 0; i < out.m_starts.size(); ++i)
  {
    auto const & st = out.m_starts[i];
    ev.push_back({static_cast<double>(st.m_ms), 1, i, nullptr});
    if (!st.m_req)
      continue;
    double const base = st.m_ms + st.m_req->StartedAfterMs();
    for (auto const & b : st.m_req->Batches())
      ev.push_back({base + std::chrono::duration<double, std::milli>(b.m_time).count(), 2, i, &b.m_results});
  }
  std::stable_sort(ev.begin(), ev.end(), [](Event const & a, Event const & b) { return a.m_t < b.m_t; });

  Screen sc;
  double const last = static_cast<double>(out.m_keys.back().first);
  auto const & fin = *out.m_final;
  double const finBase = out.m_starts.back().m_ms + fin.StartedAfterMs();
  double const end = out.m_starts.back().m_ms + fin.EndedAfterMs();
  sc.m_end = end - last;
  for (auto const & b : fin.Batches())
    if (!b.m_results.empty())
    {
      sc.m_engineFirst = finBase + std::chrono::duration<double, std::milli>(b.m_time).count() - last;
      break;
    }

  std::string field, shownQuery, runningQuery;
  bool hasShown = false, hasRunning = false;
  long running = -1;
  std::vector<Result> engineRows, shown;
  // Screen states: time and rows; the state in force at the last keystroke is kept as the first one.
  std::vector<std::pair<double, std::vector<Result>>> states;
  double emptySince = -1;
  auto const setShown = [&](double t, std::vector<Result> rows)
  {
    bool const wasEmpty = shown.empty();
    if (TopKeys(rows, 5) != TopKeys(shown, 5))
      ++sc.m_changes;
    shown = std::move(rows);
    if (SignificantChars(field) >= 2)
    {
      if (!wasEmpty && shown.empty())
        emptySince = t;
      if (wasEmpty && !shown.empty() && emptySince >= 0)
      {
        sc.m_emptyTotal += t - emptySince;
        if (t > last)
          sc.m_emptyAfterLast += t - std::max(emptySince, last);
        emptySince = -1;
      }
    }
    if (t >= last)
      states.emplace_back(t, shown);
  };
  for (auto const & e : ev)
  {
    if (e.m_t > end)
      break;
    if (e.m_kind == 0)
    {
      bool const wasCounting = SignificantChars(field) >= 2;
      field = out.m_keys[e.m_i].second;
      bool const counting = SignificantChars(field) >= 2;
      if (!counting)
      {
        hasShown = hasRunning = false;
        running = -1;
        if (wasCounting && emptySince >= 0)
          sc.m_emptyTotal += e.m_t - emptySince;
        emptySince = -1;
        engineRows.clear();
        setShown(e.m_t, {});
      }
      else
      {
        if (!wasCounting && shown.empty())
          emptySince = e.m_t;
        if (hasShown && !ResultsFit(shownQuery, field))
        {
          hasShown = false;
          engineRows.clear();
          setShown(e.m_t, {});
        }
        else if (hasShown)
          setShown(e.m_t, NarrowTo(field, engineRows));
        else if (e.m_t >= last)
          setShown(e.m_t, shown);
      }
    }
    else if (e.m_kind == 1)
    {
      running = static_cast<long>(e.m_i);
      runningQuery = out.m_starts[e.m_i].m_text;
      hasRunning = true;
    }
    else if (hasRunning && static_cast<long>(e.m_i) == running && ResultsFit(runningQuery, field))
    {
      shownQuery = runningQuery;
      hasShown = true;
      engineRows = *e.m_results;
      if (keepLeader)
        KeepLeader(field, shown, engineRows);
      setShown(e.m_t, engineRows);  // refreshData: the engine's rows as they are, not narrowed.
    }
  }
  if (emptySince >= 0 && SignificantChars(field) >= 2)
  {
    sc.m_emptyTotal += end - emptySince;
    sc.m_emptyAfterLast += end - std::max(emptySince, last);
  }
  if (states.empty() || states.front().first > last)
    states.insert(states.begin(), {last, shown});  // Unreachable in practice: the last keystroke makes a state.

  sc.m_finalRank = FindExpected(s, shown);
  sc.m_top = shown.empty() ? "" : ResultName(shown[0]);
  for (auto const & [t, rows] : states)
    if (!rows.empty())
    {
      sc.m_shownFirst = t - last;
      break;
    }
  auto const inTop5 = [&s](std::vector<Result> const & rows)
  {
    size_t const r = FindExpected(s, rows);
    return r >= 1 && r <= 5;
  };
  for (auto const & [t, rows] : states)
    if (inTop5(rows))
    {
      sc.m_relevant = t - last;
      break;
    }
  if (inTop5(shown))
  {
    size_t i = states.size();
    while (i > 0 && inTop5(states[i - 1].second))
      --i;
    sc.m_durable = states[i].first - last;
  }
  sc.m_top1Settled = sc.m_top5Settled = 0;
  for (size_t i = 1; i < states.size(); ++i)
  {
    if (TopKeys(states[i].second, 1) != TopKeys(states[i - 1].second, 1))
      sc.m_top1Settled = states[i].first - last;
    if (TopKeys(states[i].second, 5) != TopKeys(states[i - 1].second, 5))
      sc.m_top5Settled = states[i].first - last;
  }
  return sc;
}
}  // namespace

int main(int argc, char * argv[])
{
  platform::tests_support::ChangeMaxNumberOfOpenFiles(kMaxOpenFiles);
  CheckLocale();

  gflags::SetUsageMessage("VoltNav search benchmark.");
  gflags::ParseCommandLineFlags(&argc, &argv, true);

  SetPlatformDirs(FLAGS_data_path, FLAGS_mwm_path);
  classificator::Load();
  if (!FLAGS_taxonomy_dir.empty())
  {
    g_useTaxonomy = g_taxonomy.Load(FLAGS_taxonomy_dir);
    CHECK(g_useTaxonomy, ("Cannot read the taxonomy in", FLAGS_taxonomy_dir));
  }

  FrozenDataSource dataSource;
  InitDataSource(dataSource, FLAGS_mwm_list_path);

  base::Timer loadTimer;
  auto engine = InitSearchEngine(dataSource, FLAGS_locale, 1 /* numThreads */);
  engine->InitAffiliations();
  double const engineMs = loadTimer.ElapsedMilliseconds();
  double placesMs = 0, addressesMs = 0, nationalMs = 0;
  if (!FLAGS_packs_dir.empty())
  {
    loadTimer.Reset();
    auto const places = search::volt::PlacesIndex::Instance().LoadDirectory(FLAGS_packs_dir);
    placesMs = loadTimer.ElapsedMilliseconds();
    loadTimer.Reset();
    auto const addresses = search::volt::AddressIndex::Instance().LoadDirectory(FLAGS_packs_dir);
    addressesMs = loadTimer.ElapsedMilliseconds();
    loadTimer.Reset();
    search::volt::NationalIndex::Instance().LoadDirectory(FLAGS_packs_dir);
    nationalMs = loadTimer.ElapsedMilliseconds();
    LOG(LINFO, ("Packs loaded: places", places, "addresses", addresses));
  }
  std::cout << "LOAD engine_ms " << engineMs << " places_ms " << placesMs << " addresses_ms " << addressesMs
            << " national_index_ms " << nationalMs << "\n";

  std::vector<Scenario> scenarios;
  if (!ReadScenarios(FLAGS_scenarios, scenarios))
  {
    LOG(LERROR, ("Can't read", FLAGS_scenarios));
    return 1;
  }

  auto const makeParams = [](Scenario const & s, std::string const & query)
  {
    auto const user = mercator::FromLatLon(s.m_userLat, s.m_userLon);
    SearchParams params;
    params.m_query = query;
    params.m_inputLocale = FLAGS_locale;
    params.m_position = user;
    params.m_viewport = mercator::RectByCenterXYAndSizeInMeters(user, FLAGS_viewport_km * 1000);
    params.m_mode = FLAGS_viewport_mode ? Mode::Viewport : Mode::Everywhere;
    params.m_maxNumResults =
        FLAGS_viewport_mode ? SearchParams::kDefaultNumResultsInViewport : SearchParams::kDefaultNumResultsEverywhere;
    params.m_needAddress = true;  // As the app does (SearchAPI::SearchEverywhere): the merge compares towns too.
    return params;
  };

  if (FLAGS_typing && FLAGS_keystroke_ms > 0)
  {
    std::vector<double> first, relevant, stable, end;
    std::vector<double> engineFirst, shownFirst, scrRelevant, durable, top1Settled, top5Settled, emptyAfter, emptyTotal;
    std::vector<double> durableAll, top1RightAll;  // Every query: -1 when never.
    std::vector<double> klDurable, klTop1, klDurableAll, klTop1RightAll;  // Same, the first row kept (KeepLeader).
    size_t klRight = 0, scRight = 0, klChanges = 0;
    size_t started = 0, cancelled = 0, keystrokes = 0, shownBefore = 0, neverEnded = 0, changes = 0;
    std::vector<std::unique_ptr<KeystrokeRequest>> leaked;
    auto const ms = [](auto d) { return std::chrono::duration<double, std::milli>(d).count(); };
    auto const top5 = [](std::vector<Result> const & rs)
    {
      std::string k;
      for (size_t i = 0; i < rs.size() && i < 5; ++i)
        k += ResultName(rs[i]) + "|";
      return k;
    };
    std::cout << "id\tquery\tfinal\tstart_ms\tfirst_ms\trelevant_ms\tstable_ms\tend_ms\trank\ttop"
                 "\tscreen_first\tscreen_relevant\tdurable\ttop1_settled\ttop5_settled\tempty_after\tempty_total"
                 "\tscreen_rank\tchanges\n";
    for (auto const & s : scenarios)
    {
      auto const u = strings::MakeUniString(s.m_query);
      std::vector<std::string> texts;
      if (FLAGS_paste)
        texts.push_back(s.m_query);
      else
        for (size_t n = 1; n <= u.size(); ++n)
          texts.push_back(strings::ToUtf8(strings::UniString(u.begin(), u.begin() + n)));
      // Deletions stop at 2 significant characters: below, the app searches nothing (its tabs come back).
      for (int i = 1; i <= FLAGS_backspace && static_cast<size_t>(i) < u.size(); ++i)
      {
        auto t = strings::ToUtf8(strings::UniString(u.begin(), u.end() - i));
        if (SignificantChars(t) < 2)
          break;
        texts.push_back(std::move(t));
      }
      keystrokes += texts.size();
      auto out =
          TypeInRealTime(*engine, texts, FLAGS_keystroke_ms, [&](std::string const & q) { return makeParams(s, q); });
      started += out.m_started;
      cancelled += out.m_cancelled;
      shownBefore += out.m_shownBefore;
      neverEnded += out.m_neverEnded;
      for (auto & r : out.m_leaked)
        leaked.push_back(std::move(r));
      auto const & req = *out.m_final;
      auto const & results = req.Results();
      // Since the submission: the final search may wait for the engine (one search at a time).
      double const start = out.m_finalStartMs + req.StartedAfterMs();
      double const f = results.empty() ? -1 : start + ms(req.FirstResultsTime());
      double const e = start + ms(req.ResponseTime());
      if (f >= 0)
        first.push_back(f);
      end.push_back(e);
      size_t const rank = FindExpected(s, results);
      double r = -1, st = -1;
      for (auto const & b : req.Batches())
      {
        if (r < 0 && rank >= 1 && rank <= 5)
        {
          size_t const br = FindExpected(s, b.m_results);
          if (br >= 1 && br <= 5)
            r = start + ms(b.m_time);
        }
        if (st < 0 && !results.empty() && top5(b.m_results) == top5(results))
          st = start + ms(b.m_time);
      }
      if (r >= 0)
        relevant.push_back(r);
      if (st >= 0)
        stable.push_back(st);
      auto const sc = ReplayScreen(s, out);
      auto const kl = ReplayScreen(s, out, true /* keepLeader */);
      if (kl.m_durable >= 0)
        klDurable.push_back(kl.m_durable);
      klTop1.push_back(kl.m_top1Settled);
      klDurableAll.push_back(kl.m_durable);
      klTop1RightAll.push_back(kl.m_finalRank == 1 ? kl.m_top1Settled : -1);
      klRight += kl.m_finalRank == 1;
      scRight += sc.m_finalRank == 1;
      klChanges += kl.m_changes;
      auto const add = [](std::vector<double> & v, double x)
      {
        if (x >= 0)
          v.push_back(x);
      };
      add(engineFirst, sc.m_engineFirst);
      add(shownFirst, sc.m_shownFirst);
      add(scrRelevant, sc.m_relevant);
      add(durable, sc.m_durable);
      add(top1Settled, sc.m_top1Settled);
      add(top5Settled, sc.m_top5Settled);
      emptyAfter.push_back(sc.m_emptyAfterLast);
      emptyTotal.push_back(sc.m_emptyTotal);
      durableAll.push_back(sc.m_durable);
      top1RightAll.push_back(sc.m_finalRank == 1 ? sc.m_top1Settled : -1);
      changes += sc.m_changes;
      std::cout << s.m_id << '\t' << s.m_query << '\t' << texts.back() << '\t' << std::lround(start) << '\t'
                << std::lround(f) << '\t' << std::lround(r) << '\t' << std::lround(st) << '\t' << std::lround(e) << '\t'
                << (rank ? std::to_string(rank) : "-") << '\t' << (results.empty() ? "" : ResultName(results[0]))
                << '\t' << std::lround(sc.m_shownFirst) << '\t' << std::lround(sc.m_relevant) << '\t'
                << std::lround(sc.m_durable) << '\t' << std::lround(sc.m_top1Settled) << '\t'
                << std::lround(sc.m_top5Settled) << '\t' << std::lround(sc.m_emptyAfterLast) << '\t'
                << std::lround(sc.m_emptyTotal) << '\t' << (sc.m_finalRank ? std::to_string(sc.m_finalRank) : "-")
                << '\t' << sc.m_changes << '\n';
    }
    auto const pct = [](std::vector<double> v, double p)
    {
      if (v.empty())
        return 0.0;
      std::sort(v.begin(), v.end());
      return v[std::min(v.size() - 1, static_cast<size_t>(p * v.size()))];
    };
    auto const line = [&pct](char const * name, std::vector<double> const & v)
    {
      std::cout << "  " << name << " n " << v.size() << " p50 " << pct(v, 0.5) << " p95 " << pct(v, 0.95) << " p99 "
                << pct(v, 0.99);
    };
    std::cout << std::fixed << std::setprecision(0) << "\nKEYSTROKES every " << FLAGS_keystroke_ms << " ms"
              << (FLAGS_paste ? " paste" : "") << " backspace " << FLAGS_backspace << ": " << scenarios.size()
              << " queries, " << keystrokes << " keystrokes, " << started << " searches started, " << cancelled
              << " cancelled, " << shownBefore << " lists shown before the final one, " << neverEnded
              << " never ended\nAFTER_LAST_KEYSTROKE ms";
    line("first", first);
    line("relevant_top5", relevant);
    line("stable", stable);
    line("end", end);
    std::cout << "\nSCREEN ms after the last keystroke (n = queries counted, out of " << scenarios.size() << ")\n";
    line("engine_first", engineFirst);
    std::cout << '\n';
    line("shown_first", shownFirst);
    std::cout << '\n';
    line("relevant_top5", scrRelevant);
    std::cout << '\n';
    line("relevant_durable", durable);
    std::cout << '\n';
    line("top1_settled", top1Settled);
    std::cout << '\n';
    line("top5_settled", top5Settled);
    std::cout << '\n';
    line("empty_after_last", emptyAfter);
    std::cout << '\n';
    line("empty_while_typing", emptyTotal);
    double sumEmpty = 0;
    for (auto const x : emptyTotal)
      sumEmpty += x;
    std::cout << "\n  empty_while_typing total_s " << sumEmpty / 1000 << ", changes of the 5 first rows " << changes;
    std::cout << "\nREACHED share of all " << scenarios.size() << " queries by:";
    auto const share = [&scenarios](std::vector<double> const & v, double t)
    {
      size_t n = 0;
      for (auto const x : v)
        n += x >= 0 && x <= t;
      return 100.0 * n / scenarios.size();
    };
    std::cout << std::setprecision(1);
    for (int const t : {100, 200, 300, 500, 700, 1000, 2000})
      std::cout << "\n  " << t << " ms  relevant_durable " << share(durableAll, t) << " %  top1_right_settled "
                << share(top1RightAll, t) << " %";
    std::cout << std::setprecision(0) << "\nKEEP_LEADER (first row kept while it answers the text)";
    line("relevant_durable", klDurable);
    std::cout << '\n';
    line("top1_settled", klTop1);
    std::cout << "\n  final first row right " << klRight << " (without: " << scRight << "), changes of the 5 first rows "
              << klChanges;
    std::cout << std::setprecision(1);
    for (int const t : {300, 700, 1000})
      std::cout << "\n  " << t << " ms  relevant_durable " << share(klDurableAll, t) << " %  top1_right_settled "
                << share(klTop1RightAll, t) << " %";
    std::cout << std::setprecision(0);
    rusage usage{};
    getrusage(RUSAGE_SELF, &usage);
    std::cout << "\nRESOURCES max_rss_mb " << usage.ru_maxrss / 1024 << " cpu_s "
              << usage.ru_utime.tv_sec + usage.ru_stime.tv_sec << "\n";
    return 0;
  }

  if (FLAGS_typing)
  {
    // As typed: the app searches again at every character (and cancels the previous search). Each prefix is run to
    // its end here, so the figures are the latency of one keystroke, not of a whole typing session.
    std::vector<double> first, full, relevant, stable;
    double coldFull = 0;
    bool firstKeystroke = true;
    size_t flips = 0, prefixes = 0;
    std::cout << "id\tquery\tprefix\tfirst_ms\tfull_ms\trank\ttop\n";
    // Warm: every prefix once before measuring (the engine's caches filled, as after a few searches in the app).
    if (FLAGS_warm)
    {
      for (auto const & s : scenarios)
      {
        auto const u = strings::MakeUniString(s.m_query);
        for (size_t n = 2; n <= u.size(); ++n)
        {
          TestSearchRequest request(*engine,
                                    makeParams(s, strings::ToUtf8(strings::UniString(u.begin(), u.begin() + n))));
          request.Run();
        }
      }
    }
    for (auto const & s : scenarios)
    {
      auto const u = strings::MakeUniString(s.m_query);
      std::string previousTop;
      for (size_t n = 2; n <= u.size(); ++n)
      {
        auto const prefix = strings::ToUtf8(strings::UniString(u.begin(), u.begin() + n));
        if (prefix.back() == ' ')
          continue;  // A space adds no character to search.
        TestSearchRequest request(*engine, makeParams(s, prefix));
        request.Run();
        auto const & results = request.Results();
        double const f = std::chrono::duration<double, std::milli>(request.FirstResultsTime()).count();
        double const t = std::chrono::duration<double, std::milli>(request.ResponseTime()).count();
        full.push_back(t);
        if (!results.empty())
          first.push_back(f);
        // Progressive results: when the expected place first shows in the top 5 (only for keystrokes whose final
        // list has it there), and when the top 5 first reaches its final order (results stabilised).
        auto const ms = [](auto d) { return std::chrono::duration<double, std::milli>(d).count(); };
        auto const top5 = [](std::vector<Result> const & rs)
        {
          std::string k;
          for (size_t i = 0; i < rs.size() && i < 5; ++i)
            k += ResultName(rs[i]) + "|";
          return k;
        };
        size_t const finalRank = FindExpected(s, results);
        auto const finalTop = top5(results);
        bool relevantSeen = false, stableSeen = false;
        for (auto const & b : request.Batches())
        {
          if (!relevantSeen && finalRank >= 1 && finalRank <= 5)
          {
            size_t const r = FindExpected(s, b.m_results);
            if (r >= 1 && r <= 5)
            {
              relevant.push_back(ms(b.m_time));
              relevantSeen = true;
            }
          }
          if (!stableSeen && !results.empty() && top5(b.m_results) == finalTop)
          {
            stable.push_back(ms(b.m_time));
            stableSeen = true;
          }
        }
        if (firstKeystroke)
        {
          coldFull = t;
          firstKeystroke = false;
        }
        std::string const top = results.empty() ? "" : ResultName(results[0]);
        // A flip: the first result changes between two prefixes of 4 characters or more, both with results.
        if (n >= 5 && !previousTop.empty() && !top.empty() && top != previousTop)
          ++flips;
        if (n >= 5 && !previousTop.empty() && !top.empty())
          ++prefixes;
        previousTop = top;
        size_t const rank = FindExpected(s, results);
        std::cout << s.m_id << '\t' << s.m_query << '\t' << prefix << '\t' << std::lround(f) << '\t' << std::lround(t)
                  << '\t' << (rank ? std::to_string(rank) : "-") << '\t' << top;
        if (FLAGS_explain_top)
        {
          // Leader and expected place: identity, kind (f map feature, p Places pack), type, km from the user, m from
          // the expected position, and the number of rows of the top 5 bearing the leader's name (duplicates).
          auto const user = mercator::FromLatLon(s.m_userLat, s.m_userLon);
          auto const expected = mercator::FromLatLon(s.m_expectedLat, s.m_expectedLon);
          auto const describe = [&](Result const & r)
          {
            std::ostringstream o;
            std::string type = r.GetResultType() == Result::Type::Feature
                                   ? classif().GetReadableObjectName(r.GetFeatureType())
                                   : r.GetLocalizedFeatureType();
            o << ResultKey(r) << '\t' << type << '\t';
            if (r.HasPoint())
              o << std::setprecision(1) << std::fixed
                << mercator::DistanceOnEarth(r.GetFeatureCenter(), user) / 1000 << '\t' << std::setprecision(0)
                << mercator::DistanceOnEarth(r.GetFeatureCenter(), expected);
            else
              o << "-\t-";
            return o.str();
          };
          size_t sameName = 0;
          if (!results.empty())
            for (size_t i = 0; i < results.size() && i < 5; ++i)
              sameName += Normalize(results[i].GetString()) == Normalize(results[0].GetString());
          std::cout << '\t' << (results.empty() ? "-\t-\t-\t-" : describe(results[0])) << '\t' << sameName << '\t'
                    << (rank ? describe(results[rank - 1]) : "-\t-\t-\t-");
        }
        std::cout << '\n';
      }
    }
    auto const pct = [](std::vector<double> v, double p)
    {
      if (v.empty())
        return 0.0;
      std::sort(v.begin(), v.end());
      return v[std::min(v.size() - 1, static_cast<size_t>(p * v.size()))];
    };
    std::cout << std::fixed << std::setprecision(0) << "\nTYPING " << full.size() << " keystrokes  first p50 "
              << pct(first, 0.5) << " p95 " << pct(first, 0.95) << " p99 " << pct(first, 0.99) << "  full p50 "
              << pct(full, 0.5) << " p95 " << pct(full, 0.95) << " p99 " << pct(full, 0.99) << " ms  top flips "
              << flips << "/" << prefixes << "\n";
    std::cout << "PROGRESSIVE relevant_top5 n " << relevant.size() << " p50 " << pct(relevant, 0.5) << " p95 "
              << pct(relevant, 0.95) << "  stable n " << stable.size() << " p50 " << pct(stable, 0.5) << " p95 "
              << pct(stable, 0.95) << " ms  first_keystroke_of_run " << coldFull << " ms\n";
    // Memory and CPU of the whole run (maps, packs and caches included).
    rusage usage{};
    getrusage(RUSAGE_SELF, &usage);
    std::cout << "RESOURCES max_rss_mb " << usage.ru_maxrss / 1024 << " cpu_s "
              << usage.ru_utime.tv_sec + usage.ru_stime.tv_sec << "\n";
    return 0;
  }

  size_t top1 = 0, top5 = 0, found = 0;
  std::cout << "id\tkind\tquery\trank\tms\ttop results\n";
  for (auto const & s : scenarios)
  {
    TestSearchRequest request(*engine, makeParams(s, s.m_query));
    request.Run();
    auto const & results = request.Results();
    auto const ms = std::chrono::duration_cast<std::chrono::milliseconds>(request.ResponseTime()).count();

    size_t const rank = FindExpected(s, results);
    if (rank == 1)
      ++top1;
    if (rank >= 1 && rank <= 5)
      ++top5;
    if (rank >= 1)
      ++found;

    std::cout << s.m_id << '\t' << s.m_kind << '\t' << s.m_query << '\t' << (rank ? std::to_string(rank) : "-") << '\t'
              << ms << '\t';
    for (size_t i = 0; i < results.size() && i < static_cast<size_t>(FLAGS_top); ++i)
      std::cout << (i ? " | " : "") << ResultName(results[i]);
    std::cout << '\n';
    if (FLAGS_ranking)
      for (size_t i = 0; i < results.size() && i < static_cast<size_t>(FLAGS_top); ++i)
        std::cout << "  " << ResultName(results[i]) << ": linear=" << results[i].GetRankingInfo().GetLinearModelRank()
                  << " " << DebugPrint(results[i].GetRankingInfo()) << '\n';
  }

  auto const n = scenarios.size();
  std::cout << std::fixed << std::setprecision(0) << "\nTOTAL " << n << "  top1 " << top1 << " ("
            << (n ? 100.0 * top1 / n : 0) << "%)  top5 " << top5 << " (" << (n ? 100.0 * top5 / n : 0) << "%)  found "
            << found << " (" << (n ? 100.0 * found / n : 0) << "%)\n";
  return 0;
}
