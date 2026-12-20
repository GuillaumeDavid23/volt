// VoltNav search benchmark: runs real-life queries from a fixed user position, the way the Android app does
// (map viewport around the user, query typed without a trailing space), and reports where the expected place
// ranks. See tools/volt/search_bench/README.md.

#include "search/search_quality/helpers.hpp"

#include "search/search_tests_support/test_search_engine.hpp"
#include "search/search_tests_support/test_search_request.hpp"

#include "search/result.hpp"
#include "search/search_params.hpp"
#include "search/volt/addresses.hpp"
#include "search/volt/places.hpp"

#include "indexer/classificator_loader.hpp"
#include "indexer/data_source.hpp"
#include "indexer/search_string_utils.hpp"

#include "geometry/mercator.hpp"

#include "platform/platform_tests_support/helpers.hpp"

#include "base/logging.hpp"
#include "base/string_utils.hpp"

#include <fstream>
#include <iomanip>
#include <iostream>
#include <sstream>
#include <string>
#include <vector>

#include <gflags/gflags.h>

DEFINE_string(data_path, "", "Path to data directory (resources dir)");
DEFINE_string(mwm_path, "", "Path to mwm files (writable dir)");
DEFINE_string(mwm_list_path, "", "File with the mwm names to load, one per line");
DEFINE_string(scenarios, "", "TSV file with the queries");
DEFINE_string(locale, "fr", "Locale of the queries");
DEFINE_int32(top, 5, "Number of results printed for every query");
DEFINE_bool(ranking, false, "Print the ranking info of the printed results");
DEFINE_double(viewport_km, 10.0, "Half side of the square viewport around the user, km");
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

// Returns the 1-based rank of the expected place, 0 if absent.
size_t FindExpected(Scenario const & s, std::vector<Result> const & results)
{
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
    if (s.m_expectedName.empty() || Normalize(r.GetString()).find(s.m_expectedName) != std::string::npos)
      return i + 1;
  }
  return 0;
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

  FrozenDataSource dataSource;
  InitDataSource(dataSource, FLAGS_mwm_list_path);

  auto engine = InitSearchEngine(dataSource, FLAGS_locale, 1 /* numThreads */);
  engine->InitAffiliations();
  if (!FLAGS_packs_dir.empty())
  {
    auto const places = search::volt::PlacesIndex::Instance().LoadDirectory(FLAGS_packs_dir);
    auto const addresses = search::volt::AddressIndex::Instance().LoadDirectory(FLAGS_packs_dir);
    LOG(LINFO, ("Packs loaded: places", places, "addresses", addresses));
  }

  std::vector<Scenario> scenarios;
  if (!ReadScenarios(FLAGS_scenarios, scenarios))
  {
    LOG(LERROR, ("Can't read", FLAGS_scenarios));
    return 1;
  }

  size_t top1 = 0, top5 = 0, found = 0;
  std::cout << "id\tkind\tquery\trank\tms\ttop results\n";
  for (auto const & s : scenarios)
  {
    auto const user = mercator::FromLatLon(s.m_userLat, s.m_userLon);
    SearchParams params;
    params.m_query = s.m_query;
    params.m_inputLocale = FLAGS_locale;
    params.m_position = user;
    params.m_viewport = mercator::RectByCenterXYAndSizeInMeters(user, FLAGS_viewport_km * 1000);
    params.m_mode = Mode::Everywhere;
    params.m_maxNumResults = SearchParams::kDefaultNumResultsEverywhere;
    params.m_needAddress = true;  // As the app does (SearchAPI::SearchEverywhere): the merge compares towns too.

    TestSearchRequest request(*engine, params);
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
