#include "testing/testing.hpp"

#include "search/result.hpp"
#include "search/volt/addresses.hpp"
#include "search/volt/places.hpp"
#include "search/volt/places_merge.hpp"

#include "platform/platform.hpp"

#include "coding/internal/file_data.hpp"

#include "geometry/distance_on_sphere.hpp"
#include "geometry/mercator.hpp"

#include "base/file_name_utils.hpp"
#include "base/string_utils.hpp"

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <string>
#include <vector>

#include <sqlite3.h>

namespace volt_addresses_tests
{
using namespace search;
using namespace search::volt;

void ExecSql(sqlite3 * db, std::string const & sql)
{
  char * err = nullptr;
  TEST_EQUAL(sqlite3_exec(db, sql.c_str(), nullptr, nullptr, &err), SQLITE_OK, (err ? err : ""));
}

void PutLE(std::string & out, uint64_t v, size_t bytes)
{
  for (size_t i = 0; i < bytes; ++i)
    out += static_cast<char>((v >> (8 * i)) & 0xFF);
}

struct Num
{
  uint32_t m_number;
  uint16_t m_rep;
  uint8_t m_pos;
  double m_lat, m_lon;
};

std::string Blob(std::vector<Num> const & nums)
{
  std::string b;
  for (auto const & n : nums)
  {
    PutLE(b, n.m_number, 4);
    PutLE(b, n.m_rep, 2);
    PutLE(b, n.m_pos, 1);
    PutLE(b, static_cast<uint32_t>(static_cast<int32_t>(std::lround(n.m_lat * 1e6))), 4);
    PutLE(b, static_cast<uint32_t>(static_cast<int32_t>(std::lround(n.m_lon * 1e6))), 4);
  }
  return b;
}

// A pack with the schema written by tools/volt/addresses/build_ban_pack.py.
std::string MakeAddressPack()
{
  std::string const path = base::JoinPath(GetPlatform().TmpDir(), "volt_addresses_test.sqlite");
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  ExecSql(db, R"(
    CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID;
    CREATE TABLE street(id INTEGER PRIMARY KEY, voie TEXT, name TEXT, lieu_dit TEXT, city TEXT, old_city TEXT,
                        insee TEXT, postcode TEXT, lat INTEGER, lon INTEGER, numbers INTEGER, nums BLOB);
    CREATE TABLE rep(id INTEGER PRIMARY KEY, rep TEXT);
    CREATE VIRTUAL TABLE fts USING fts5(names, city, content='', prefix='2 3',
                                        tokenize='unicode61 remove_diacritics 2');
    INSERT INTO meta VALUES ('schema', '1'), ('kind', '"addresses"'), ('region', '"FR-80"'),
                            ('generated', '"2026-12-20T14:00:00+00:00"'), ('attribution', '"Base Adresse Nationale"'),
                            ('label', '"Adresse"'), ('addresses', '8');
    INSERT INTO rep VALUES (1, 'bis');
    INSERT INTO fts(rowid, names, city) VALUES (1, 'chaussee saint pierre', 'amiens 80000'),
      (2, 'rue de la mairie', 'pende 80230'), (3, 'rue de la mare', 'pende 80230'),
      (4, 'avenue du general leclerc', 'abbeville 80100'), (5, 'rue de vers', 'bacouel sur selle 80480'),
      (6, 'rue de plachy', 'bacouel sur selle 80480'), (7, 'route de clairmarais', 'saint omer 62500'),
      (8, 'route de saint omer', 'clairmarais 62500');
  )");
  sqlite3_stmt * st = nullptr;
  TEST_EQUAL(sqlite3_prepare_v2(db, "INSERT INTO street VALUES (?1, ?2, ?3, NULL, ?4, NULL, ?5, ?6, 0, 0, ?7, ?8)", -1,
                                &st, nullptr),
             SQLITE_OK, ());
  auto const add = [&](int id, char const * voie, char const * name, char const * city, char const * cp,
                       std::vector<Num> const & nums)
  {
    auto const blob = Blob(nums);
    sqlite3_bind_int(st, 1, id);
    sqlite3_bind_text(st, 2, voie, -1, SQLITE_TRANSIENT);
    sqlite3_bind_text(st, 3, name, -1, SQLITE_TRANSIENT);
    sqlite3_bind_text(st, 4, city, -1, SQLITE_TRANSIENT);
    sqlite3_bind_text(st, 5, "80000", -1, SQLITE_TRANSIENT);
    sqlite3_bind_text(st, 6, cp, -1, SQLITE_TRANSIENT);
    sqlite3_bind_int(st, 7, static_cast<int>(nums.size()));
    sqlite3_bind_blob(st, 8, blob.data(), static_cast<int>(blob.size()), SQLITE_TRANSIENT);
    TEST_EQUAL(sqlite3_step(st), SQLITE_DONE, ());
    sqlite3_reset(st);
  };
  add(1, "80021_1234", "Chaussée Saint-Pierre", "Amiens", "80000",
      {{56, 0, 5, 49.8990, 2.3050}, {56, 1, 1, 49.8992, 2.3052}, {58, 0, 1, 49.8994, 2.3054}});
  add(2, "80613_0010", "Rue de la Mairie", "Pendé", "80230", {{1, 0, 1, 50.1600, 1.5900}});
  add(3, "80613_0020", "Rue de la Mare", "Pendé", "80230", {{1, 0, 1, 50.1650, 1.5950}});
  add(4, "80001_0100", "Avenue du Général Leclerc", "Abbeville", "80100", {{12, 0, 1, 50.1050, 1.8350}});
  // "Rue de Vers" shares the number and the long town name with "Rue de Plachy": 4 of 5 words.
  add(5, "80048_0100", "Rue de Vers", "Bacouel-sur-Selle", "80480", {{9, 0, 1, 49.8336, 2.2233}});
  add(6, "80048_0200", "Rue de Plachy", "Bacouel-sur-Selle", "80480", {{9, 0, 1, 49.8296, 2.2209}});
  // Each street is named after the other town: only the words after the comma say which town is meant.
  add(7, "62765_0100", "Route de Clairmarais", "Saint-Omer", "62500", {{51, 0, 1, 50.7600, 2.2750}});
  add(8, "62227_0100", "Route de Saint-Omer", "Clairmarais", "62500", {{51, 0, 1, 50.7700, 2.3000}});
  sqlite3_finalize(st);
  sqlite3_close(db);
  return path;
}

struct AddressFixture
{
  AddressFixture() : m_path(MakeAddressPack())
  {
    AddressIndex::Instance().Clear();
    TEST(AddressIndex::Instance().AddPack(m_path), ());
  }
  ~AddressFixture()
  {
    AddressIndex::Instance().Clear();
    std::remove(m_path.c_str());
  }
  std::string m_path;
};

UNIT_TEST(VoltAddresses_ParseNumberRepPostcode)
{
  auto q = ParseAddressQuery("12 bis av. du Gal Leclerc 80100");
  TEST_EQUAL(q.m_number, 12u, ());
  TEST_EQUAL(q.m_rep, "bis", ());
  TEST_EQUAL(q.m_postcode, "80100", ());
  TEST_EQUAL(q.m_words, std::vector<std::string>({"avenue", "du", "general", "leclerc"}), ());

  q = ParseAddressQuery("Rue de la Mairie 3b, Pendé");
  TEST_EQUAL(q.m_number, 3u, ());
  TEST_EQUAL(q.m_rep, "b", ());
  TEST_EQUAL(q.m_words, std::vector<std::string>({"rue", "de", "la", "mairie", "pende"}), ());
}

UNIT_CLASS_TEST(AddressFixture, VoltAddresses_NumberRepAndEntrance)
{
  auto res = AddressIndex::Instance().Search("56 Chaussée Saint-Pierre, Amiens", std::nullopt, 5);
  TEST(!res.empty(), ());
  TEST(res[0].m_numberFound, ());
  TEST_EQUAL(res[0].m_numberText, "56", ());
  // The plain 56 (a dwelling), not 56 bis.
  TEST_ALMOST_EQUAL_ABS(res[0].m_latLon.m_lat, 49.8990, 1e-6, ());
  TEST_EQUAL(res[0].m_banId, "80021_1234_00056", ());

  res = AddressIndex::Instance().Search("56 bis chaussee st pierre amiens", std::nullopt, 5);
  TEST_EQUAL(res[0].m_numberText, "56 bis", ());
  TEST_EQUAL(res[0].m_positionType, 1, ());
  TEST_EQUAL(res[0].m_banId, "80021_1234_00056_bis", ());
}

UNIT_CLASS_TEST(AddressFixture, VoltAddresses_TypoAbbreviationPostcodeNumberAfter)
{
  auto res = AddressIndex::Instance().Search("1 Rue de la Mairei, Pendé", std::nullopt, 5);
  TEST_EQUAL(res[0].m_street, "Rue de la Mairie", ());
  res = AddressIndex::Instance().Search("12 av gal leclerc 80100", std::nullopt, 5);
  TEST_EQUAL(res[0].m_street, "Avenue du Général Leclerc", ());
  TEST(res[0].m_numberFound, ());
  res = AddressIndex::Instance().Search("Chaussée Saint-Pierre 58 Amiens", std::nullopt, 5);
  TEST_EQUAL(res[0].m_numberText, "58", ());
}

UNIT_CLASS_TEST(AddressFixture, VoltAddresses_UnknownNumberIsNeverTheAddress)
{
  auto const res = AddressIndex::Instance().Search("999 Chaussée Saint-Pierre Amiens", std::nullopt, 5);
  TEST_EQUAL(res[0].m_street, "Chaussée Saint-Pierre", ());
  TEST(!res[0].m_numberFound, ());
  TEST(res[0].m_numberText.empty(), ());

  // A street without its number is not merged: the native search shows the street itself.
  Results results;
  MergeAddresses(res, results);
  TEST_EQUAL(results.GetCount(), 0, ());
}

UNIT_CLASS_TEST(AddressFixture, VoltAddresses_MergedFirstUnlessTheMapHasIt)
{
  auto const res = AddressIndex::Instance().Search("56 Chaussée Saint-Pierre Amiens", std::nullopt, 5);
  Results results;
  results.AddResult(Result(mercator::FromLatLon(49.95, 2.35), "Chaussée Saint-Pierre"));
  MergeAddresses(res, results);
  TEST_GREATER_OR_EQUAL(results.GetCount(), 2, ());
  TEST_EQUAL(results[0].GetString(), "56 Chaussée Saint-Pierre", ());
  TEST_EQUAL(results[0].GetResultType(), Result::Type::VoltPlace, ());
  TEST_EQUAL(results[0].GetAddress(), "80000 Amiens", ());

  // The map already has this house number: no second copy.
  Results withHouse;
  withHouse.AddResult(Result(mercator::FromLatLon(49.89901, 2.30501), "Chaussée Saint-Pierre, 56"));
  MergeAddresses(res, withHouse);
  TEST_EQUAL(withHouse[0].GetString(), "Chaussée Saint-Pierre, 56", ());

  // The map has it below the town: brought to the top, not copied.
  Results belowTown;
  belowTown.AddResult(Result(mercator::FromLatLon(49.894, 2.296), "Amiens"));
  belowTown.AddResult(Result(mercator::FromLatLon(49.89901, 2.30501), "56, Chaussée Saint-Pierre"));
  MergeAddresses(res, belowTown);
  TEST_EQUAL(belowTown.GetCount(), 2, ());
  TEST_EQUAL(belowTown[0].GetString(), "56, Chaussée Saint-Pierre", ());
  TEST_EQUAL(belowTown[0].GetPositionInResults(), 0, ());
  TEST_EQUAL(belowTown[1].GetPositionInResults(), 1, ());

  // A street next to the address is not the address.
  Results street;
  street.AddResult(Result(mercator::FromLatLon(49.89901, 2.30501), "Chaussée Saint-Pierre"));
  MergeAddresses(res, street);
  TEST_EQUAL(street[0].GetResultType(), Result::Type::VoltPlace, ());
}

// The plain 56 of the map is not the 56 bis asked for; the map's own 56 bis is.
UNIT_CLASS_TEST(AddressFixture, VoltAddresses_TheSuffixMakesTheAddress)
{
  auto const res = AddressIndex::Instance().Search("56 bis chaussee st pierre amiens", std::nullopt, 5);
  TEST_EQUAL(res[0].m_numberText, "56 bis", ());
  Results plain;
  plain.AddResult(Result(mercator::FromLatLon(49.89921, 2.30521), "56, Chaussée Saint-Pierre"));
  MergeAddresses(res, plain);
  TEST_EQUAL(plain[0].GetString(), "56 bis Chaussée Saint-Pierre", ());
  TEST_EQUAL(plain[0].GetResultType(), Result::Type::VoltPlace, ());
  Results same;
  same.AddResult(Result(mercator::FromLatLon(49.95, 2.35), "Chaussée Saint-Pierre"));
  same.AddResult(Result(mercator::FromLatLon(49.89921, 2.30521), "56B, Chaussée Saint-Pierre"));
  MergeAddresses(res, same);
  TEST_EQUAL(same.GetCount(), 2, ());
  TEST_EQUAL(same[0].GetString(), "56B, Chaussée Saint-Pierre", ());
}

// Another street of the town that shares the number and the town is never shown, even when the map already
// has the address asked for.
UNIT_CLASS_TEST(AddressFixture, VoltAddresses_OtherStreetsOfTheTownAreNotMerged)
{
  auto const res = AddressIndex::Instance().Search("9 Rue de Plachy, Bacouel-sur-Selle", std::nullopt, 5);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_street, "Rue de Plachy", ());
  Results results;
  results.AddResult(Result(mercator::FromLatLon(49.8296, 2.2209), "Rue de Plachy, 9"));
  MergeAddresses(res, results);
  TEST_EQUAL(results.GetCount(), 1, ());
  Results empty;
  MergeAddresses(res, empty);
  TEST_EQUAL(empty.GetCount(), 1, ());
  TEST_EQUAL(empty[0].GetString(), "9 Rue de Plachy", ());
}

UNIT_TEST(VoltAddresses_WordsAfterTheLastCommaNameTheTown)
{
  TEST_EQUAL(ParseAddressQuery("51 Route de Clairmarais, Saint-Omer").m_townFrom, 3, ());
  TEST_EQUAL(ParseAddressQuery("51 Route de Clairmarais Saint-Omer").m_townFrom, 5, ());
  TEST_EQUAL(ParseAddressQuery("Rue de la Mairie 3b, Pendé").m_townFrom, 4, ());
  // A comma with nothing after it, or nothing before it, says nothing.
  TEST_EQUAL(ParseAddressQuery("12 rue X,").m_townFrom, 2, ());
}

UNIT_CLASS_TEST(AddressFixture, VoltAddresses_TheTownAfterTheCommaWins)
{
  auto res = AddressIndex::Instance().Search("51 Route de Clairmarais, Saint-Omer", std::nullopt, 5);
  TEST_EQUAL(res[0].m_street, "Route de Clairmarais", ());
  TEST_EQUAL(res[0].m_city, "Saint-Omer", ());
  res = AddressIndex::Instance().Search("51 Route de Saint-Omer, Clairmarais", std::nullopt, 5);
  TEST_EQUAL(res[0].m_street, "Route de Saint-Omer", ());
}

// The meta table is ordered by key like the generator's: "kind" is read before "schema".
UNIT_TEST(VoltAddresses_AnAddressPackIsNotAPlacesPack)
{
  auto const path = MakeAddressPack();
  TEST(!PlacesIndex::Instance().AddPack(path), ());
  TEST(!Pack::Open(path), ());
  TEST(AddressPack::Open(path), ());
  std::remove(path.c_str());
}

UNIT_TEST(VoltAddresses_APackWithoutItsStreetTableIsRefused)
{
  auto const path = MakeAddressPack();
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  ExecSql(db, "DROP TABLE street;");
  sqlite3_close(db);
  TEST(!AddressPack::Open(path), ());
  std::remove(path.c_str());
}

// A pack of the 6.1 format, written by its real builder (tools/volt/packs/pack_contract_test.py): phones keep it for
// months, so the engine always reads it.
UNIT_TEST(VoltAddresses_APackOf61IsStillRead)
{
  auto & index = AddressIndex::Instance();
  index.Clear();
  TEST(index.AddPack(GetPlatform().ReadPathForFile("test_data/volt/addresses-6.1.sqlite")), ());
  auto res = index.Search("1 bis rue de l'eglise, Essai-sur-Mer", std::nullopt, 5);
  TEST(!res.empty(), ());
  TEST_EQUAL(res[0].m_street, "Rue de l'Église", ());
  TEST_EQUAL(res[0].m_numberText, "1 bis", ());
  TEST_ALMOST_EQUAL_ABS(res[0].m_latLon.m_lat, 50.1002, 1e-6, ());
  TEST_ALMOST_EQUAL_ABS(res[0].m_latLon.m_lon, 1.5002, 1e-6, ());
  for (auto const * query : {"3 Hauptstraße, Ste-Preuve", "3 hauptstrasse sainte preuve"})
  {
    res = index.Search(query, std::nullopt, 5);
    TEST(!res.empty(), (query));
    TEST(res[0].m_numberFound, (query));
    TEST_ALMOST_EQUAL_ABS(res[0].m_latLon.m_lat, 50.2, 1e-6, (query));
  }
  index.Clear();
}

UNIT_TEST(VoltAddresses_LoadDirectoryKeepsOnlyAddressPacks)
{
  auto const dir = base::JoinPath(GetPlatform().TmpDir(), "volt_addresses_dir");
  TEST(Platform::MkDirChecked(dir), ());
  auto const path = MakeAddressPack();
  auto const inDir = base::JoinPath(dir, "addresses-FR-80.sqlite");
  TEST(base::RenameFileX(path, inDir), ());
  AddressIndex::Instance().Clear();
  TEST_EQUAL(AddressIndex::Instance().LoadDirectory(dir), 1, ());
  TEST_EQUAL(PlacesIndex::Instance().LoadDirectory(dir), 0, ());
  AddressIndex::Instance().Clear();
  Platform::RmDirRecursively(dir);
}

// Bench on a real pack: VOLT_ADDRESS_PACK=<pack.sqlite> VOLT_ADDRESS_SCENARIOS=<bench.tsv>.
UNIT_TEST(VoltAddresses_RealPackBench)
{
  char const * pack = std::getenv("VOLT_ADDRESS_PACK");
  char const * tsv = std::getenv("VOLT_ADDRESS_SCENARIOS");
  if (!pack || !tsv)
    return;
  auto & index = AddressIndex::Instance();
  index.Clear();
  TEST(index.AddPack(pack), ());
  std::ifstream in(tsv);
  std::string line;
  size_t n = 0, top1 = 0, top5 = 0;
  std::vector<double> ms;
  while (std::getline(in, line))
  {
    if (line.empty() || line[0] == '#')
      continue;
    auto const f = strings::Tokenize<std::string>(line, "\t");
    double ulat, ulon, elat, elon, radius;
    TEST(strings::to_double(f[3], ulat) && strings::to_double(f[4], ulon) && strings::to_double(f[6], elat) &&
             strings::to_double(f[7], elon) && strings::to_double(f[8], radius),
         (line));
    auto const t0 = std::chrono::steady_clock::now();
    auto const res = index.Search(f[2], ms::LatLon(ulat, ulon), 5);
    ms.push_back(std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count());
    std::optional<size_t> rank;
    for (size_t i = 0; i < res.size() && !rank; ++i)
      if (ms::DistanceOnEarth(res[i].m_latLon, ms::LatLon(elat, elon)) <= radius)
        rank = i + 1;
    ++n;
    top1 += rank == 1u;
    top5 += rank && *rank <= 5;
    if (rank != 1u)
      LOG(LINFO, ("MISS", f[0], f[2], res.empty() ? "-" : res[0].m_street + " " + res[0].m_city));
  }
  std::sort(ms.begin(), ms.end());
  LOG(LINFO, (n, "addresses, top1", top1, "top5", top5, "p50 ms", ms[ms.size() / 2], "p95 ms", ms[ms.size() * 95 / 100],
              "max ms", ms.back()));
  index.Clear();
}
}  // namespace volt_addresses_tests
