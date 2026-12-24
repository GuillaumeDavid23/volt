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
DEFINE_bool(paste, false, "--keystroke_ms: the whole query arrives in one keystroke (paste, voice, history)");
DEFINE_string(scenarios, "", "TSV file with the queries");
DEFINE_string(locale, "fr", "Locale of the queries");
DEFINE_int32(top, 5, "Number of results printed for every query");
DEFINE_bool(ranking, false, "Print the ranking info of the printed results");
DEFINE_double(viewport_km, 10.0, "Half side of the square viewport around the user, km");
DEFINE_double(map_shift_km, 0.0,
              "The map shows another place than the user: viewport centre this many km east of the user (the app keeps "
              "the map where it was left), position unchanged");
DEFINE_bool(suggests, false, "Ask for suggestions as the app's search bar does.");
DEFINE_bool(details, false, "Print each top result on its own line: kind, type and distance from the user");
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

private:
  std::weak_ptr<ProcessorHandle> m_handle;
};

int64_t DebounceMs(std::string const & text)
{
  // SearchRefine.debounceMs: 400 ms after a one-letter last word of a query of two words or more, 200 otherwise.
  std::vector<std::string> words;
  strings::Tokenize(text, " ", [&words](std::string_view w) { words.emplace_back(w); });
  bool const shortLast = words.size() >= 2 && strings::MakeUniString(words.back()).size() == 1 && text.back() != ' ';
  return shortLast ? 400 : 200;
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

struct KeystrokeOutcome
{
  std::unique_ptr<KeystrokeRequest> m_final;
  int64_t m_finalStartMs = 0;  // Since the last keystroke.
  size_t m_started = 0;
  size_t m_cancelled = 0;
  // Batches of an older search delivered after it was cancelled, or after a newer search delivered its own: the
  // list the app would show for a text the user has already changed (both must stay 0).
  size_t m_lateAfterCancel = 0;
  size_t m_outOfOrder = 0;
};

template <typename MakeParams>
KeystrokeOutcome TypeInRealTime(TestSearchEngine & engine, std::vector<std::string> const & texts, int64_t keystrokeMs,
                                MakeParams const & makeParams)
{
  constexpr int64_t kMinLifeMs = 800;  // SearchThrottle.DEFAULT_MIN_LIFE_MS.
  using Clock = std::chrono::steady_clock;
  auto const t0 = Clock::now();
  auto const now = [&t0] { return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - t0).count(); };
  std::vector<std::unique_ptr<KeystrokeRequest>> old;
  std::vector<std::pair<int64_t, int64_t>> oldTimes;  // Start and cancel (-1: not cancelled) of every old request.
  std::unique_ptr<KeystrokeRequest> running;
  int64_t runningCancelledAt = -1;
  int64_t runningStart = 0, pendingAt = -1;
  std::string runningText, text;
  size_t next = 0;
  KeystrokeOutcome out;
  int64_t const lastKeystroke = keystrokeMs * static_cast<int64_t>(texts.size() - 1);
  while (true)
  {
    int64_t const t = now();
    if (next < texts.size() && t >= keystrokeMs * static_cast<int64_t>(next))
    {
      text = texts[next++];
      pendingAt = t + DebounceMs(text);
      if (SignificantChars(text) < 2)
      {
        pendingAt = -1;
        if (running && !running->Done())
        {
          running->Cancel();
          runningCancelledAt = t;
          ++out.m_cancelled;
        }
      }
    }
    if (pendingAt >= 0 && t >= pendingAt)
    {
      if (running && !running->Done() && t - runningStart < kMinLifeMs)
      {
        pendingAt = runningStart + kMinLifeMs;
      }
      else
      {
        if (running && !running->Done())
        {
          running->Cancel();
          runningCancelledAt = t;
          ++out.m_cancelled;
        }
        if (running)
        {
          old.push_back(std::move(running));
          oldTimes.emplace_back(runningStart, runningCancelledAt);
        }
        runningCancelledAt = -1;
        running = std::make_unique<KeystrokeRequest>(engine, makeParams(text));
        running->StartKeepingHandle();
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
    r->Wait();
  auto const toMs = [](auto d) { return std::chrono::duration_cast<std::chrono::milliseconds>(d).count(); };
  auto const firstBatchAt = [&](KeystrokeRequest const & r, int64_t start)
  { return r.Batches().empty() ? -1 : start + toMs(r.Batches().front().m_time); };
  for (size_t i = 0; i < old.size(); ++i)
  {
    auto const [start, cancelledAt] = oldTimes[i];
    // The first batch of the next request, whichever it is (the next old one, or the final one).
    int64_t const nextFirst = i + 1 < old.size() ? firstBatchAt(*old[i + 1], oldTimes[i + 1].first)
                                                 : (running ? firstBatchAt(*running, runningStart) : -1);
    for (auto const & b : old[i]->Batches())
    {
      int64_t const at = start + toMs(b.m_time);
      if (cancelledAt >= 0 && at > cancelledAt)
      {
        ++out.m_lateAfterCancel;
        break;
      }
      if (nextFirst >= 0 && at > nextFirst)
      {
        ++out.m_outOfOrder;
        break;
      }
    }
  }
  out.m_finalStartMs = runningStart - lastKeystroke;
  out.m_final = std::move(running);
  return out;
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
    auto const mapCenter =
        FLAGS_map_shift_km == 0
            ? user
            : mercator::FromLatLon(s.m_userLat,
                                   s.m_userLon + FLAGS_map_shift_km / (111.32 * std::cos(s.m_userLat * M_PI / 180.0)));
    params.m_viewport = mercator::RectByCenterXYAndSizeInMeters(mapCenter, FLAGS_viewport_km * 1000);
    params.m_mode = FLAGS_viewport_mode ? Mode::Viewport : Mode::Everywhere;
    params.m_maxNumResults =
        FLAGS_viewport_mode ? SearchParams::kDefaultNumResultsInViewport : SearchParams::kDefaultNumResultsEverywhere;
    params.m_suggestsEnabled = FLAGS_suggests;  // The app's search bar asks for them.
    params.m_needAddress = true;  // As the app does (SearchAPI::SearchEverywhere): the merge compares towns too.
    return params;
  };

  if (FLAGS_typing && FLAGS_keystroke_ms > 0)
  {
    std::vector<double> first, relevant, stable, end;
    size_t started = 0, cancelled = 0, keystrokes = 0, lateAfterCancel = 0, outOfOrder = 0;
    auto const ms = [](auto d) { return std::chrono::duration<double, std::milli>(d).count(); };
    auto const top5 = [](std::vector<Result> const & rs)
    {
      std::string k;
      for (size_t i = 0; i < rs.size() && i < 5; ++i)
        k += ResultName(rs[i]) + "|";
      return k;
    };
    std::cout << "id\tquery\tfinal\tstart_ms\tfirst_ms\trelevant_ms\tstable_ms\tend_ms\trank\ttop\n";
    for (auto const & s : scenarios)
    {
      auto const u = strings::MakeUniString(s.m_query);
      std::vector<std::string> texts;
      if (FLAGS_paste)
        texts.push_back(s.m_query);
      else
        for (size_t n = 1; n <= u.size(); ++n)
          texts.push_back(strings::ToUtf8(strings::UniString(u.begin(), u.begin() + n)));
      for (int i = 1; i <= FLAGS_backspace && static_cast<size_t>(i) < u.size(); ++i)
        texts.push_back(strings::ToUtf8(strings::UniString(u.begin(), u.end() - i)));
      keystrokes += texts.size();
      auto const out =
          TypeInRealTime(*engine, texts, FLAGS_keystroke_ms, [&](std::string const & q) { return makeParams(s, q); });
      started += out.m_started;
      cancelled += out.m_cancelled;
      lateAfterCancel += out.m_lateAfterCancel;
      outOfOrder += out.m_outOfOrder;
      auto const & req = *out.m_final;
      auto const & results = req.Results();
      double const start = out.m_finalStartMs;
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
      std::cout << s.m_id << '\t' << s.m_query << '\t' << texts.back() << '\t' << std::lround(start) << '\t'
                << std::lround(f) << '\t' << std::lround(r) << '\t' << std::lround(st) << '\t' << std::lround(e) << '\t'
                << (rank ? std::to_string(rank) : "-") << '\t' << (results.empty() ? "" : ResultName(results[0]))
                << '\n';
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
              << " cancelled\nAFTER_LAST_KEYSTROKE ms";
    line("first", first);
    line("relevant_top5", relevant);
    line("stable", stable);
    line("end", end);
    rusage usage{};
    getrusage(RUSAGE_SELF, &usage);
    std::cout << "\nSTALE late_after_cancel " << lateAfterCancel << " out_of_order " << outOfOrder;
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
                  << '\t' << (rank ? std::to_string(rank) : "-") << '\t' << top << '\n';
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
    if (FLAGS_details)
    {
      auto const user = mercator::FromLatLon(s.m_userLat, s.m_userLon);
      for (size_t i = 0; i < results.size() && i < static_cast<size_t>(FLAGS_top); ++i)
      {
        auto const & r = results[i];
        std::string kind = r.IsSuggest() ? "suggest" : "?";
        std::string type;
        if (r.GetResultType() == Result::Type::Feature)
        {
          kind = "map";
          type = classif().GetReadableObjectName(r.GetFeatureType());
        }
        else if (r.GetResultType() == Result::Type::VoltPlace)
        {
          kind = "pack";
          type = r.GetLocalizedFeatureType();
        }
        std::cout << "    " << i + 1 << ". [" << kind << "] " << ResultName(r) << " {" << type << "}";
        if (r.HasPoint())
          std::cout << " " << std::setprecision(1) << std::fixed
                    << mercator::DistanceOnEarth(user, r.GetFeatureCenter()) / 1000.0 << " km";
        std::cout << '\n';
      }
    }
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
