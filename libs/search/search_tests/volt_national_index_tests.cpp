#include "testing/testing.hpp"

#include "search/volt/national_index.hpp"

#include "platform/platform.hpp"

#include "base/file_name_utils.hpp"
#include "base/scope_guard.hpp"

#include <string>

#include <sqlite3.h>

namespace volt_national_index_tests
{
using namespace search::volt;

void Exec(sqlite3 * db, std::string const & sql)
{
  char * err = nullptr;
  TEST_EQUAL(sqlite3_exec(db, sql.c_str(), nullptr, nullptr, &err), SQLITE_OK, (err ? err : ""));
}

// The tables of places-index-FR.sqlite that the engine reads (Places, NATIONAL_INDEX.md); meta in plain text.
std::string MakeIndex(std::string const & name)
{
  auto const path = base::JoinPath(GetPlatform().TmpDir(), name);
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  Exec(db,
       "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);"
       "INSERT INTO meta VALUES ('kind','places-index'),('schema','1'),('country','FR'),"
       "('generated','2026-12-20'),('attribution','IGN ADMIN EXPRESS');"
       "CREATE TABLE area(code TEXT PRIMARY KEY, level TEXT, name TEXT, dep TEXT, lat REAL, lon REAL, "
       "population INTEGER);"
       "CREATE TABLE area_name(code TEXT, folded TEXT);"
       "INSERT INTO area VALUES ('17306','commune','Royan','17',45.62,-1.03,18000),"
       "('80685','commune','Roye','80',49.70,2.79,6000),('76255','commune','Eu','76',50.05,1.42,4600),"
       "('62447','commune','Hesdin-la-Forêt','62',50.37,2.03,2000),"
       "('FR-R32','region','Hauts-de-France',NULL,50,2.8,6e6);"
       "INSERT INTO area_name VALUES ('17306','royan'),('80685','roye'),('76255','eu'),"
       "('62447','hesdin la foret'),('FR-R32','hauts de france');");
  sqlite3_close(db);
  return path;
}

UNIT_TEST(VoltNationalIndex_InspectAndMatch)
{
  auto const path = MakeIndex("volt_national_index_test.sqlite");
  SCOPE_GUARD(removeFile, [&path] { std::remove(path.c_str()); });

  auto const info = NationalIndex::Inspect(path);
  TEST(info, ());
  TEST_EQUAL(info->m_country, "FR", ());
  TEST_EQUAL(info->m_generated, "2026-12-20", ());
  TEST_EQUAL(info->m_names, 5, ());

  NationalIndex index;
  TEST(index.Add(path), ());
  TEST(index.IsAreaName("roye"), ());
  TEST(!index.IsAreaName("roy"), ());
  // Regions are too wide to choose maps.
  TEST(!index.IsAreaName("hauts de france"), ());

  // The word being typed matches as a prefix from 3 letters, the most populated first.
  auto const roy = index.MatchAreas({"carrefour", "roy"}, true /* lastIsPrefix */, 8);
  TEST_EQUAL(roy.size(), 2, ());
  TEST_ALMOST_EQUAL_ABS(roy[0].m_lat, 45.62, 1e-6, ());
  // Below 3 letters, only a whole name: "eu" is Eu, not every town starting with "eu".
  TEST_EQUAL(index.MatchAreas({"eu"}, true, 8).size(), 1, ());
  // A name beginning, at a word boundary: "hesdin" is Hesdin-la-Forêt.
  TEST_EQUAL(index.MatchAreas({"lidl", "hesdin"}, false, 8).size(), 1, ());
  // Small words alone name nothing.
  TEST(index.MatchAreas({"de", "la"}, false, 8).empty(), ());

  // The town a finished query asks for, with its display name and département, to offer its map.
  auto const asked = index.AreasEndingQuery({"lidl", "hesdin", "la", "foret"}, 3);
  TEST_EQUAL(asked.size(), 1, ());
  TEST_EQUAL(asked[0].m_name, "Hesdin-la-Forêt", ());
  TEST_EQUAL(asked[0].m_dep, "62", ());
  // Only a whole name ending the query: "roy" is being typed, "royan" is not at the end.
  TEST(index.AreasEndingQuery({"carrefour", "roy"}, 3).empty(), ());
  TEST(index.AreasEndingQuery({"royan", "carrefour"}, 3).empty(), ());
}

UNIT_TEST(VoltNationalIndex_OtherFilesAreNotIndexes)
{
  auto const path = base::JoinPath(GetPlatform().TmpDir(), "volt_not_an_index.sqlite");
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  Exec(db, "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT); INSERT INTO meta VALUES ('kind','\"places\"');");
  sqlite3_close(db);
  SCOPE_GUARD(removeFile, [&path] { std::remove(path.c_str()); });
  TEST(!NationalIndex::Inspect(path), ());
  NationalIndex index;
  TEST(!index.Add(path), ());
}
}  // namespace volt_national_index_tests
