#include "testing/testing.hpp"

#include "search/result.hpp"
#include "search/volt/national_index.hpp"
#include "search/volt/places.hpp"
#include "search/volt/places_merge.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/mwm_set.hpp"

#include "platform/platform.hpp"

#include "geometry/mercator.hpp"

#include "coding/internal/file_data.hpp"

#include "base/file_name_utils.hpp"
#include "base/scope_guard.hpp"
#include "base/string_utils.hpp"

#include "geometry/distance_on_sphere.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <memory>
#include <string>

#include <sqlite3.h>

namespace volt_places_tests
{
using namespace search;
using namespace search::volt;

// Crécy-en-Ponthieu, Somme.
ms::LatLon const kCrecy(50.2516, 1.8828);

void Exec(sqlite3 * db, std::string const & sql)
{
  char * err = nullptr;
  TEST_EQUAL(sqlite3_exec(db, sql.c_str(), nullptr, nullptr, &err), SQLITE_OK, (err ? err : ""));
}

// A pack with the schema written by tools/volt/places/build_pack.py.
std::string MakePack(std::string const & name, std::string const & region, int schema = 1,
                     std::string const & kind = {})
{
  std::string const path = base::JoinPath(GetPlatform().TmpDir(), name);
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  Exec(db, R"(
    CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
    CREATE TABLE place(id INTEGER PRIMARY KEY, sid TEXT, name TEXT, grp TEXT, cat TEXT, label TEXT, lat REAL,
                       lon REAL, cell INTEGER, address TEXT, city TEXT, sources TEXT, conf REAL, flags INTEGER,
                       updated INTEGER);
    CREATE TABLE synonym(variant TEXT PRIMARY KEY, canonical TEXT);
    CREATE TABLE commune(code TEXT, name TEXT, folded TEXT, lat REAL, lon REAL, population INTEGER, kind TEXT);
    CREATE TABLE catword(word TEXT, cat TEXT);
    INSERT INTO commune VALUES ('80716', 'Saint-Riquier', 'saint riquier', 50.1330, 1.9470, 1200, 'commune');
    INSERT INTO catword VALUES ('du pain', '10.71C');
    CREATE TABLE name(place INTEGER, kind TEXT, name TEXT);
    CREATE VIRTUAL TABLE fts USING fts5(names, city, cat, content='', contentless_delete=1,
                                        tokenize='unicode61 remove_diacritics 2', prefix='2 3');
    CREATE VIRTUAL TABLE tri USING fts5(names, content='', contentless_delete=1, tokenize='trigram');
    INSERT INTO meta VALUES ('generated', '"2026-12-16T10:00:00Z"'),
                            ('unverified_label', '"à vérifier"'), ('attribution', '"test"');
    INSERT INTO synonym VALUES ('macdo', 'mcdonald s');
    INSERT INTO place VALUES
      (1, 'ov:a', 'My Kebab House', 'restauration', 'kebab', 'Kebab', 50.25163, 1.88291, 0,
       '30 Rue du Maréchal Leclerc', 'Crécy-en-Ponthieu', 'Overture + Sirene', 0.27, 6, 0),
      (2, 'ov:b', 'McDonald''s', 'restauration', 'fast_food', 'Restauration rapide', 50.1054, 1.8352, 0,
       '', 'Abbeville', 'Overture', 0.9, 0, 0),
      (3, 'sirene:c', 'Boulangerie Saint-Riquier', 'alimentation', '10.71C', 'Boulangerie', 50.1325, 1.9466, 0,
       '', 'Saint-Riquier', 'Sirene', NULL, 8, 0);
    INSERT INTO name VALUES (1, 'primary', 'My Kebab House'), (2, 'primary', 'McDonald''s'),
                            (3, 'primary', 'Boulangerie Saint-Riquier');
    INSERT INTO fts(rowid, names, city, cat) VALUES (1, 'my kebab house', 'crecy en ponthieu', 'kebab'),
      (2, 'mcdonald s', 'abbeville', 'fast food'), (3, 'boulangerie saint riquier', 'saint riquier', 'boulangerie');
    INSERT INTO tri(rowid, names) VALUES (1, 'my kebab house'), (2, 'mcdonald s'), (3, 'boulangerie saint riquier');
  )");
  Exec(db, "INSERT INTO meta VALUES ('region', '\"" + region + "\"'), ('schema', '" + std::to_string(schema) + "')");
  if (!kind.empty())
    Exec(db, "INSERT INTO meta VALUES ('kind', '\"" + kind + "\"')");
  sqlite3_close(db);
  return path;
}

struct PacksFixture
{
  PacksFixture() : m_path(MakePack("volt_places_test.sqlite", "FR-80"))
  {
    PlacesIndex::Instance().Clear();
    TEST(PlacesIndex::Instance().AddPack(m_path), ());
  }
  ~PacksFixture()
  {
    PlacesIndex::Instance().Clear();
    std::remove(m_path.c_str());
  }
  std::string m_path;
};

UNIT_TEST(VoltPlaces_Fold)
{
  TEST_EQUAL(FoldForSearch("Crécy-en-Ponthieu"), "crecy en ponthieu", ());
  TEST_EQUAL(FoldForSearch("St Riquier"), "saint riquier", ());
  TEST_EQUAL(FoldForSearch("  McDonald’s  "), "mcdonald s", ());
  TEST_EQUAL(FoldForSearch("Œuf & Cie"), "oeuf cie", ());
  // tools/volt/packs/pack_contract_test.py gives the same cases to the pack builders.
  TEST_EQUAL(FoldForSearch("Place de l'Église n°5"), "place de l eglise n 5", ());
  TEST_EQUAL(FoldForSearch("L’Haÿ-les-Roses"), "l hay les roses", ());
  TEST_EQUAL(FoldForSearch("Ste-Geneviève-des-Bois (91)"), "sainte genevieve des bois 91", ());
  TEST_EQUAL(FoldForSearch("RUE DU 8 MAI 1945"), "rue du 8 mai 1945", ());
  TEST_EQUAL(FoldForSearch("Café Læticia / Bar"), "cafe laeticia bar", ());
  TEST_EQUAL(FoldForSearch("Hauptstraße"), "hauptstrasse", ());
  TEST_EQUAL(FoldForSearch("Smørrebrød Łódź"), "smorrebrod lodz", ());
}

UNIT_TEST(VoltPlaces_Scores)
{
  TEST_ALMOST_EQUAL_ABS(TokenScore({"kebab"}, {"my", "kebab", "house"}), 1.0, 1e-9, ());
  TEST_ALMOST_EQUAL_ABS(TokenScore({"keb"}, {"kebab"}), 0.9, 1e-9, ());
  TEST_GREATER(TokenScore({"kebap"}, {"kebab"}), 0.84, ());
  TEST_ALMOST_EQUAL_ABS(TokenScore({"pizza"}, {"kebab"}), 0.0, 1e-9, ());
  // A typing error is not another word: "gare vienne" is no « Garage » of Vienne.
  TEST_ALMOST_EQUAL_ABS(TokenScore({"gare"}, {"garage"}), 0.0, 1e-9, ());
  TEST_ALMOST_EQUAL_ABS(TokenScore({"gare", "vienne"}, {"garage", "vienne"}), 0.5, 1e-9, ());
  TEST_GREATER(TokenScore({"garre"}, {"gare"}), 0.84, ());
  // A long word may begin the other: the « Total » of before for "totalenergies".
  TEST_GREATER(TokenScore({"totalenergies"}, {"total"}), 0.84, ());
  TEST(NamesMatch("le royal kebab", "royal kebab"), ());
  TEST(!NamesMatch("le royal kebab", "my kebab house"), ());
}

// The town asked for does not make a name: « Fruges Carrosserie » is not « carrefour fruges ».
UNIT_TEST(VoltPlaces_TownWordsDoNotMakeTheName)
{
  std::vector<std::string> const q = {"carrefour", "fruges"};
  double const store = PlaceTextScore(q, {"carrefour", "market", "supermarche"}, {"fruges"}, {});
  double const garage = PlaceTextScore(q, {"fruges", "carrosserie", "garage"}, {"fruges"}, {});
  TEST_ALMOST_EQUAL_ABS(store, 1.0, 1e-9, ());
  TEST_LESS(garage, store - 0.05, ());
  // Only town words: the name decides ("Abbeville" asked, « Auto Clean Abbeville » in Drucat).
  TEST_ALMOST_EQUAL_ABS(PlaceTextScore({"abbeville"}, {"abbeville"}, {"abbeville"}, {}), 1.0, 1e-9, ());
}

UNIT_TEST(VoltPlaces_SearchExactTypoSynonymAbbreviation)
{
  PacksFixture f;
  auto & index = PlacesIndex::Instance();
  TEST_EQUAL(index.GetRegions(), std::vector<std::string>{"FR-80"}, ());

  auto res = index.Search("my kebab house", kCrecy, 5);
  TEST(!res.empty(), ());
  TEST_EQUAL(res[0].m_place.m_name, "My Kebab House", ());
  TEST_LESS(res[0].m_distanceM, 100.0, ());
  // Confirmed by SIRENE: no "to be checked" label.
  TEST(res[0].m_unverifiedLabel.empty(), ());

  res = index.Search("my kebap hous", kCrecy, 5);
  TEST(!res.empty(), ());
  TEST_EQUAL(res[0].m_place.m_name, "My Kebab House", ());

  res = index.Search("macdo", kCrecy, 5);
  TEST(!res.empty(), ());
  TEST_EQUAL(res[0].m_place.m_name, "McDonald's", ());
  TEST_EQUAL(res[0].m_unverifiedLabel, "à vérifier", ());

  res = index.Search("boulangerie st riquier", kCrecy, 5);
  TEST(!res.empty(), ());
  TEST_EQUAL(res[0].m_place.m_name, "Boulangerie Saint-Riquier", ());

  TEST(index.Search("zzzz qqqq", kCrecy, 5).empty(), ());
}

// PACK_FORMAT §6 (22/12): an OpenStreetMap layer without its core, or of another build, is not searched.
UNIT_TEST(VoltPlaces_LoadDirectoryPairsEachLayerWithItsCore)
{
  PlacesIndex::Instance().Clear();
  std::string const dir = base::JoinPath(GetPlatform().TmpDir(), "volt_places_pairs");
  Platform::RmDirRecursively(dir);
  TEST_EQUAL(Platform::MkDir(dir), Platform::ERR_OK, ());
  SCOPE_GUARD(remove, [&]
  {
    PlacesIndex::Instance().Clear();
    Platform::RmDirRecursively(dir);
  });
  auto const make =
      [&](std::string const & name, std::string const & region, std::string const & kind, std::string const & meta)
  {
    auto const tmp = MakePack(name, region, 2, kind);
    sqlite3 * db = nullptr;
    TEST_EQUAL(sqlite3_open(tmp.c_str(), &db), SQLITE_OK, ());
    if (!meta.empty())
      Exec(db, "INSERT INTO meta VALUES " + meta);
    sqlite3_close(db);
    TEST(base::RenameFileX(tmp, base::JoinPath(dir, name)), ());
  };
  // Same build: kept. Packs up to q3g have no build: same version and source date pair them.
  make("places-FR-80.sqlite", "FR-80", "places", "('build', '\"b1\"')");
  make("places-osm-FR-80.sqlite", "FR-80", "places-osm", "('build', '\"b1\"')");
  make("places-FR-76.sqlite", "FR-76", "places", "('version', '\"2026-12-21\"'), ('source_date', '\"2026-12-16\"')");
  make("places-osm-FR-76.sqlite", "FR-76", "places-osm",
       "('version', '\"2026-12-21\"'), ('source_date', '\"2026-12-16\"')");
  // Another build than its core, an older version, and a layer alone: ignored.
  make("places-FR-59.sqlite", "FR-59", "places", "('build', '\"b2\"')");
  make("places-osm-FR-59.sqlite", "FR-59", "places-osm", "('build', '\"b3\"')");
  make("places-FR-60.sqlite", "FR-60", "places", "('version', '\"2026-12-21\"'), ('source_date', '\"2026-12-16\"')");
  make("places-osm-FR-60.sqlite", "FR-60", "places-osm",
       "('version', '\"2026-12-01\"'), ('source_date', '\"2026-11-20\"')");
  make("places-osm-FR-62.sqlite", "FR-62", "places-osm", "('build', '\"b1\"')");
  // Builds absent from both files are compatible; from one only, not.
  make("places-FR-02.sqlite", "FR-02", "places", "");
  make("places-osm-FR-02.sqlite", "FR-02", "places-osm", "");
  make("places-FR-27.sqlite", "FR-27", "places", "");
  make("places-osm-FR-27.sqlite", "FR-27", "places-osm", "('build', '\"b1\"')");

  TEST_EQUAL(PlacesIndex::Instance().LoadDirectory(dir), 9, ());
  std::vector<std::string> layers;
  for (auto const & p : PlacesIndex::Instance().GetPacks())
    if (p->GetKind() == "places-osm")
      layers.push_back(p->GetRegion());
  std::sort(layers.begin(), layers.end());
  TEST_EQUAL(layers, (std::vector<std::string>{"FR-02", "FR-76", "FR-80"}), ());
}

UNIT_TEST(VoltPlaces_ReplacePackOfSameRegion)
{
  PacksFixture f;
  auto const other = MakePack("volt_places_test2.sqlite", "FR-80");
  SCOPE_GUARD(removeOther, [&] { std::remove(other.c_str()); });
  TEST(PlacesIndex::Instance().AddPack(other), ());
  TEST_EQUAL(PlacesIndex::Instance().GetRegions().size(), 1, ());
}

// Schema 2 (Places 20/12) adds tables to schema 1; its ODbL companion file has the same region and a place table.
UNIT_TEST(VoltPlaces_Schema2AndTheOsmLayerAreRead)
{
  PlacesIndex::Instance().Clear();
  auto const v2 = MakePack("volt_places_v2.sqlite", "FR-62", 2, "places");
  auto const v3 = MakePack("volt_places_v3.sqlite", "FR-59", 3, "places");
  auto const osm = MakePack("volt_places_osm.sqlite", "FR-62", 2, "places-osm");
  SCOPE_GUARD(remove, [&]
  {
    PlacesIndex::Instance().Clear();
    for (auto const & p : {v2, v3, osm})
      std::remove(p.c_str());
  });
  {
    sqlite3 * db = nullptr;
    TEST_EQUAL(sqlite3_open(osm.c_str(), &db), SQLITE_OK, ());
    Exec(db, R"(
      CREATE TABLE attr(sid TEXT, key TEXT, value TEXT, src TEXT, updated INTEGER);
      INSERT INTO attr VALUES ('ov:a', 'opening_hours', '24/7', 'osm', NULL), ('ov:b', 'opening_hours', 'off', 'osm', NULL);
    )");
    sqlite3_close(db);
  }
  TEST(PlacesIndex::Instance().AddPack(v2), ());
  TEST(!PlacesIndex::Instance().AddPack(v3), ());
  // The OpenStreetMap layer sits beside the core pack of its region instead of replacing it.
  TEST(PlacesIndex::Instance().AddPack(osm), ());
  TEST_EQUAL(PlacesIndex::Instance().GetPacks().size(), 2, ());
  TEST_EQUAL(PlacesIndex::Instance().GetRegions(), std::vector<std::string>{"FR-62"}, ());

  // Its hours complete the core's place; real hours only, so the list can say open or closed.
  auto const kebab = PlacesIndex::Instance().Search("kebab", kCrecy, 5);
  TEST(!kebab.empty(), ());
  TEST_EQUAL(kebab[0].m_openingHours, "24/7", ());
  TEST(MakeResult(kebab[0]).IsOpenNow() == osm::Yes, ());
  // A category around the town typed: no word of the name, found by its category near Saint-Riquier.
  auto const bread = PlacesIndex::Instance().Search("du pain Saint-Riquier", kCrecy, 5);
  TEST(!bread.empty(), ());
  TEST_EQUAL(bread[0].m_place.m_name, "Boulangerie Saint-Riquier", ());
  TEST_GREATER_OR_EQUAL(bread[0].m_textScore, kCategoryMatchScore, ());
  auto const bakery = PlacesIndex::Instance().Search("boulangerie saint riquier", kCrecy, 5);
  TEST(!bakery.empty(), ());
  TEST(bakery[0].m_openingHours.empty(), ());
  TEST(MakeResult(bakery[0]).IsOpenNow() == osm::Unknown, ());
}

UNIT_TEST(VoltPlaces_ResultAddressNamesItsTownOnce)
{
  ScoredPlace sp;
  sp.m_place.m_address = "80 Route de Lyon, 38200 Vienne";
  sp.m_place.m_city = "Vienne";
  TEST_EQUAL(MakeResult(sp).GetAddress(), "80 Route de Lyon, 38200 Vienne", ());
  sp.m_place.m_address = "Le Bourg, Chasse-sur-Rhône";
  sp.m_place.m_city = "Chasse-sur-Rhône";
  TEST_EQUAL(MakeResult(sp).GetAddress(), "Le Bourg, Chasse-sur-Rhône", ());
  sp.m_place.m_address = "12 Place de l'Eglise";
  sp.m_place.m_city = "Givors";
  TEST_EQUAL(MakeResult(sp).GetAddress(), "12 Place de l'Eglise, Givors", ());
  sp.m_place.m_address.clear();
  TEST_EQUAL(MakeResult(sp).GetAddress(), "Givors", ());
}

UNIT_TEST(VoltPlaces_CategoryNameFactor)
{
  auto const f = [](std::string const & cat, std::string const & name, std::string const & other = {})
  {
    auto const main = SplitTokens(FoldForSearch(name));
    return CategoryNameFactor(cat, main, SplitTokens(FoldForSearch(name + " " + other)));
  };
  TEST_EQUAL(f("services.hospital", "Centre Hospitalier de Vienne"), 1.0, ());
  TEST_EQUAL(f("services.hospital", "Clinique du Parc"), 1.0, ());
  // A service of the hospital: named after it, but not the hospital itself.
  TEST_EQUAL(f("services.hospital", "Day Hospital Psychiatrie Adulte"), kSecondaryCategoryFactor, ());
  // Only the legal entity's name (another name of the record) says hospital.
  TEST_EQUAL(f("services.hospital", "Cmp Adultes Enfants", "Centre Hospitalier de Vienne"), kWeakCategoryFactor, ());
  TEST_EQUAL(f("services.hospital", "Ehpad les Tilleuls"), kWeakCategoryFactor, ());
  TEST_EQUAL(f("services.pharmacy", "Centre d'Audition"), kWeakCategoryFactor, ());
  // Categories without a list of words keep every place.
  TEST_EQUAL(f("mobility.parking", "Effia Gare"), 1.0, ());
}

// Around Lyon: a category word finds the places that are what it names first.
UNIT_TEST(VoltPlaces_CategoryAnswersThePlacesItNames)
{
  std::string const path = base::JoinPath(GetPlatform().TmpDir(), "volt_places_category_test.sqlite");
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  Exec(db, R"(
    CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
    CREATE TABLE place(id INTEGER PRIMARY KEY, sid TEXT, name TEXT, grp TEXT, cat TEXT, label TEXT, lat REAL,
                       lon REAL, cell INTEGER, address TEXT, city TEXT, sources TEXT, conf REAL, flags INTEGER,
                       updated INTEGER);
    CREATE TABLE synonym(variant TEXT PRIMARY KEY, canonical TEXT);
    CREATE TABLE commune(code TEXT, name TEXT, folded TEXT, lat REAL, lon REAL, population INTEGER, kind TEXT);
    CREATE TABLE catword(word TEXT, cat TEXT);
    INSERT INTO catword VALUES ('hopital', 'services.hospital'), ('parking', 'mobility.parking');
    CREATE TABLE name(place INTEGER, kind TEXT, name TEXT);
    CREATE VIRTUAL TABLE fts USING fts5(names, city, cat, content='', contentless_delete=1,
                                        tokenize='unicode61 remove_diacritics 2', prefix='2 3');
    CREATE VIRTUAL TABLE tri USING fts5(names, content='', contentless_delete=1, tokenize='trigram');
    INSERT INTO meta VALUES ('generated', '"2026-12-16T10:00:00Z"'), ('region', '"FR-69"'), ('schema', '2');
    INSERT INTO place VALUES
      (1, 'ov:1', 'Cabinet Medical Dupont', 'sante', 'services.hospital', 'Hôpital', 45.7601, 4.8401, 0,
       '1 Rue A', 'Lyon', 'Overture', 0.9, 0, 0),
      (2, 'ov:2', 'Clinique du Parc', 'sante', 'services.hospital', 'Hôpital', 45.7800, 4.8600, 0,
       '2 Rue B', 'Lyon', 'Overture', 0.9, 0, 0),
      (3, 'ov:3', 'Parking', 'mobility', 'mobility.parking', 'Parking', 45.7602, 4.8402, 0,
       '', 'Lyon', 'Overture', 0.9, 0, 0),
      (4, 'ov:4', 'Parking des Terreaux', 'mobility', 'mobility.parking', 'Parking', 45.7700, 4.8500, 0,
       '3 Rue C', 'Lyon', 'Overture', 0.9, 0, 0);
    INSERT INTO name VALUES (1, 'primary', 'Cabinet Medical Dupont'), (2, 'primary', 'Clinique du Parc'),
                            (3, 'primary', 'Parking'), (4, 'primary', 'Parking des Terreaux');
    INSERT INTO fts(rowid, names, city, cat) VALUES (1, 'cabinet medical dupont', 'lyon', 'hopital'),
      (2, 'clinique du parc', 'lyon', 'hopital'), (3, 'parking', 'lyon', 'parking'),
      (4, 'parking des terreaux', 'lyon', 'parking');
    INSERT INTO tri(rowid, names) VALUES (1, 'cabinet medical dupont'), (2, 'clinique du parc'), (3, 'parking'),
      (4, 'parking des terreaux');
  )");
  sqlite3_close(db);
  PlacesIndex::Instance().Clear();
  TEST(PlacesIndex::Instance().AddPack(path), ());
  ms::LatLon const lyon(45.7600, 4.8400);

  auto res = PlacesIndex::Instance().Search("hopital", lyon, 5);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  // The clinic, 3 km away, before the medical office filed as a hospital next door.
  TEST_EQUAL(res[0].m_place.m_name, "Clinique du Parc", ());
  // Asked by its own name, the office is still found first.
  res = PlacesIndex::Instance().Search("cabinet dupont", lyon, 5);
  TEST(!res.empty(), ());
  TEST_EQUAL(res[0].m_place.m_name, "Cabinet Medical Dupont", ());

  // Places named only « Parking » keep their place: the nearest one comes first.
  res = PlacesIndex::Instance().Search("parking", lyon, 5);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_place.m_name, "Parking", ());

  PlacesIndex::Instance().Clear();
  std::remove(path.c_str());
}

// "parking <town>": past the usual rows, the town's named places still come; one named only « Parking » does not.
UNIT_TEST(VoltPlaces_NamedTownPlacesFillMoreRows)
{
  std::vector<std::string> const names = {"Terreaux",  "Bellecour", "Brotteaux", "Perrache", "Cordeliers",
                                          "Celestins", "Jacobins",  "Morand",    "Gerland",  "Croix Rousse",
                                          "Fourviere", "",          "Confluence"};
  std::vector<ScoredPlace> places;
  for (size_t i = 0; i < names.size(); ++i)
  {
    ScoredPlace sp;
    sp.m_place.m_name = names[i].empty() ? "Parking" : "Parking " + names[i];
    sp.m_place.m_label = "Parking";
    sp.m_place.m_latLon = ms::LatLon(45.76 + 0.01 * i, 4.84);
    sp.m_textScore = 1.0;
    sp.m_score = 1.0 - 0.01 * i;
    sp.m_inNamedTown = i != 12;
    places.push_back(sp);
  }
  Results results;
  Result native(mercator::FromLatLon(ms::LatLon(45.70, 4.80)), "Gare de Lyon Perrache");
  native.SetType(Result::Type::LatLon);
  results.AddResultNoChecks(std::move(native));
  MergePlaces("parking lyon", places, mercator::FromLatLon(ms::LatLon(45.76, 4.84)), results);
  // The usual rows, the native one and only the extra named place of the town.
  TEST_EQUAL(results.GetCount(), kMaxPlacesInResults + 2, ());
  bool found = false;
  for (auto const & r : results)
    found = found || r.GetString() == "Parking Fourviere";
  TEST(found, ());
}

UNIT_TEST(VoltPlaces_MergeIntoNativeResults)
{
  PacksFixture f;
  auto const pivot = mercator::FromLatLon(kCrecy);
  auto const places = PlacesIndex::Instance().Search("kebab", kCrecy, 10);
  TEST(!places.empty(), ());

  // A native result far away and unrelated keeps its place after the pack result.
  Results results;
  Result far(mercator::FromLatLon(ms::LatLon(50.95, 1.85)), "Kebab du Port");
  far.SetType(Result::Type::LatLon);
  results.AddResultNoChecks(std::move(far));
  MergePlaces("kebab", places, pivot, results);
  TEST_EQUAL(results.GetCount(), 2, ());
  // LatLon results score as "keep first".
  TEST_EQUAL(results[1].GetResultType(), Result::Type::VoltPlace, ());
  TEST_EQUAL(results[1].GetString(), "My Kebab House", ());
  TEST_EQUAL(results[1].GetLocalizedFeatureType(), "Kebab", ());
  TEST_EQUAL(results[1].GetFeatureDescription(results[1].GetLocalizedFeatureType()), "Kebab", ());
  TEST_EQUAL(results[1].GetPositionInResults(), 1, ());

  // A native result with the same name within 100 m hides the pack place (deduplication on the device).
  Results dup;
  Result same(mercator::FromLatLon(ms::LatLon(50.25165, 1.88293)), "My Kebab House");
  same.SetType(Result::Type::LatLon);
  dup.AddResultNoChecks(std::move(same));
  MergePlaces("kebab", places, pivot, dup);
  TEST_EQUAL(dup.GetCount(), 1, ());
}

// Result::FromFeature asserts a live mwm (Debug).
struct RegisteredMwmInfo : MwmInfo
{
  RegisteredMwmInfo() { SetStatus(STATUS_REGISTERED); }
};

UNIT_TEST(VoltPlaces_TownNamedAsTypedGoesFirst)
{
  classificator::Load();
  MwmSet::MwmId const mwm(std::make_shared<RegisteredMwmInfo>());
  auto const town = classif().GetTypeByPath({"place", "town"});
  auto const village = classif().GetTypeByPath({"place", "village"});
  auto const shop = classif().GetTypeByPath({"shop", "car"});
  Results results;
  auto add = [&](std::string const & name, uint32_t type)
  {
    Result r(m2::PointD(0, 0), name);
    r.FromFeature(FeatureID(mwm, static_cast<uint32_t>(results.GetCount())), type, type, {});
    results.AddResultNoChecks(std::move(r));
  };
  add("European Netherlands", town);
  add("Eu", shop);
  add("Eu", town);
  add("Europe", village);
  add("Eu", village);
  add("Manhattan", town);

  // Without the national index, or for a name that is no commune, nothing moves.
  PromoteTownsNamedAsTyped("eu ", results);
  TEST_EQUAL(results[0].GetString(), "European Netherlands", ());

  auto const path = base::JoinPath(GetPlatform().TmpDir(), "volt_promote_index.sqlite");
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  TEST_EQUAL(sqlite3_exec(db,
                          "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);"
                          "INSERT INTO meta VALUES ('kind','places-index'),('schema','1'),('country','FR');"
                          "CREATE TABLE area(code TEXT PRIMARY KEY, level TEXT, name TEXT, dep TEXT, lat REAL, "
                          "lon REAL, population INTEGER);"
                          "CREATE TABLE area_name(code TEXT, folded TEXT);"
                          "INSERT INTO area VALUES ('76255','commune','Eu','76',50.05,1.42,4600);"
                          "INSERT INTO area_name VALUES ('76255','eu');",
                          nullptr, nullptr, nullptr),
             SQLITE_OK, ());
  sqlite3_close(db);
  SCOPE_GUARD(cleanIndex, [&path]
  {
    NationalIndex::Instance().Clear();
    std::remove(path.c_str());
  });
  TEST(NationalIndex::Instance().Add(path), ());
  PromoteTownsNamedAsTyped("manhattan", results);
  TEST_EQUAL(results[0].GetString(), "European Netherlands", ());
  PromoteTownsNamedAsTyped("eu ", results);
  std::vector<std::string> order;
  for (auto const & r : results)
    order.push_back(r.GetString() + (r.GetFeatureType() == shop ? " shop" : ""));
  TEST_EQUAL(order, (std::vector<std::string>{"Eu", "Eu", "European Netherlands", "Eu shop", "Europe", "Manhattan"}),
             ());
  TEST_EQUAL(results[1].GetFeatureType(), village, ());
  for (size_t i = 0; i < results.GetCount(); ++i)
    TEST_EQUAL(results[i].GetPositionInResults(), static_cast<int32_t>(i), ());
}

// A hamlet named as typed, 110 km away, comes after the street named so next to the user; one near them, or a big
// town far away, still goes first.
UNIT_TEST(VoltPlaces_FarHamletNamedAsTypedAfterTheNearStreet)
{
  classificator::Load();
  MwmSet::MwmId const mwm(std::make_shared<RegisteredMwmInfo>());
  auto const hamlet = classif().GetTypeByPath({"place", "hamlet"});
  auto const city = classif().GetTypeByPath({"place", "city"});
  auto const street = classif().GetTypeByPath({"highway", "residential"});
  ms::LatLon const lyon(45.7600, 4.8400);
  auto make = [&](std::vector<std::tuple<std::string, uint32_t, ms::LatLon>> const & rows)
  {
    Results results;
    for (auto const & [name, type, at] : rows)
    {
      Result r(mercator::FromLatLon(at), name);
      r.FromFeature(FeatureID(mwm, static_cast<uint32_t>(results.GetCount())), type, type, {});
      results.AddResultNoChecks(std::move(r));
    }
    return results;
  };
  auto const path = base::JoinPath(GetPlatform().TmpDir(), "volt_far_hamlet_index.sqlite");
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  Exec(db,
       "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);"
       "INSERT INTO meta VALUES ('kind','places-index'),('schema','1'),('country','FR');"
       "CREATE TABLE area(code TEXT PRIMARY KEY, level TEXT, name TEXT, dep TEXT, lat REAL, lon REAL, population "
       "INTEGER);"
       "CREATE TABLE area_name(code TEXT, folded TEXT);"
       "INSERT INTO area VALUES ('38544','commune','Vienne','38',45.52,4.87,30000),"
       "('75056','commune','Paris','75',48.86,2.35,2100000);"
       "INSERT INTO area_name VALUES ('38544','vienne'),('75056','paris');");
  sqlite3_close(db);
  SCOPE_GUARD(cleanIndex, [&path]
  {
    NationalIndex::Instance().Clear();
    std::remove(path.c_str());
  });
  TEST(NationalIndex::Instance().Add(path), ());
  auto const names = [](Results const & results)
  {
    std::vector<std::string> v;
    for (auto const & r : results)
      v.push_back(r.GetString());
    return v;
  };

  auto far = make({{"Vienne", hamlet, ms::LatLon(46.75, 4.84)},
                   {"Rue de Vienne", street, ms::LatLon(45.7630, 4.8400)},
                   {"Place Vienne", street, ms::LatLon(45.7650, 4.8400)}});
  PromoteTownsNamedAsTyped("vienne", far, mercator::FromLatLon(lyon));
  TEST_EQUAL(names(far), (std::vector<std::string>{"Rue de Vienne", "Place Vienne", "Vienne"}), ());

  auto near =
      make({{"Rue de Vienne", street, ms::LatLon(46.7530, 4.8400)}, {"Vienne", hamlet, ms::LatLon(46.75, 4.84)}});
  PromoteTownsNamedAsTyped("vienne", near, mercator::FromLatLon(ms::LatLon(46.7500, 4.8500)));
  TEST_EQUAL(names(near), (std::vector<std::string>{"Vienne", "Rue de Vienne"}), ());

  auto big = make({{"Rue de Paris", street, ms::LatLon(45.7630, 4.8400)}, {"Paris", city, ms::LatLon(48.86, 2.35)}});
  PromoteTownsNamedAsTyped("paris", big, mercator::FromLatLon(lyon));
  TEST_EQUAL(names(big), (std::vector<std::string>{"Paris", "Rue de Paris"}), ());
}

namespace
{
// A national index of a few communes, cleared at the end of the test.
std::string MakeNationalIndex(std::string const & name, std::string const & rows)
{
  auto const path = base::JoinPath(GetPlatform().TmpDir(), name);
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  std::string const sql =
      "CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);"
      "INSERT INTO meta VALUES ('kind','places-index'),('schema','1'),('country','FR');"
      "CREATE TABLE area(code TEXT PRIMARY KEY, level TEXT, name TEXT, dep TEXT, lat REAL, lon REAL, population "
      "INTEGER);"
      "CREATE TABLE area_name(code TEXT, folded TEXT);" +
      rows;
  TEST_EQUAL(sqlite3_exec(db, sql.c_str(), nullptr, nullptr, nullptr), SQLITE_OK, ());
  sqlite3_close(db);
  TEST(NationalIndex::Instance().Add(path), ());
  return path;
}
}  // namespace

UNIT_TEST(VoltPlaces_OneEdit)
{
  TEST(OneEdit("abeville", "abbeville"), ());
  TEST(OneEdit("amines", "amiens"), ());  // Two neighbours swapped.
  TEST(OneEdit("amiems", "amiens"), ());
  TEST(!OneEdit("amiens", "amiens"), ());
  TEST(!OneEdit("abvile", "abbeville"), ());
  TEST(!OneEdit("amisne", "amiens"), ());
}

UNIT_TEST(VoltPlaces_ReadTownAndTypedCommunes)
{
  auto const path = MakeNationalIndex(
      "volt_read_town.sqlite",
      "INSERT INTO area VALUES ('80001','commune','Abbeville','80',50.10,1.83,22000),"
      "('80002','commune','Roye','80',49.70,2.79,5800),('85003','commune','Roye','85',46.6,-1.0,300),"
      "('80004','commune','Amiens','80',49.89,2.30,133000),('80005','commune','Amy','80',49.65,2.83,200),"
      "('76255','commune','Eu','76',50.05,1.42,4600),('75056','commune','Paris','75',48.86,2.35,2100000),"
      "('75118','arrondissement_municipal','Paris 18e Arrondissement','75',48.89,2.35,190000),"
      "('80006','commune','Abbevillers','80',47.4,6.9,900),('62193','commune','Calais','62',50.95,1.86,67000),"
      "('13019','commune','Cabriès','13',43.44,5.38,10500),"
      "('69091','commune','Givors','69',45.59,4.77,20000);"
      "INSERT INTO area_name VALUES ('80001','abbeville'),('80002','roye'),('85003','roye'),('80004','amiens'),"
      "('80005','amy'),('76255','eu'),('75056','paris'),('75118','paris 18e arrondissement'),('75118','paris'),"
      "('80006','abbevillers'),('62193','calais'),('13019','cabries'),('13019','calas'),('69091','givors');");
  SCOPE_GUARD(cleanIndex, [&path]
  {
    NationalIndex::Instance().Clear();
    std::remove(path.c_str());
  });
  auto const & index = NationalIndex::Instance();

  // Last words, every homonym kept; first words too; the town alone is no reading.
  auto town = index.ReadTown({"carrefour", "roye"});
  TEST(town, ());
  TEST_EQUAL(town->m_rest, (std::vector<std::string>{"carrefour"}), ());
  TEST_EQUAL(town->m_centers.size(), 2, ());
  town = index.ReadTown({"amiens", "gare"});
  TEST(town && town->m_town == "amiens", ());
  TEST(!index.ReadTown({"amiens"}), ());
  // One typing error, only to a single big town: "abeville" is Abbeville, not the small Abbevillers.
  town = index.ReadTown({"leclerc", "abeville"});
  TEST(town && town->m_town == "abbeville", ());
  TEST_EQUAL(town->m_rest, (std::vector<std::string>{"leclerc"}), ());
  TEST(!index.ReadTown({"leclerc", "zzzzzz"}), ());
  // From Amiens: the small Roye of Vendée is too far to be meant, Paris is not.
  ms::LatLon const amiens(49.89, 2.30);
  town = index.ReadTown({"carrefour", "roye"}, amiens);
  TEST(town && town->m_centers.size() == 1, ());
  TEST(index.ReadTown({"gare", "paris"}, amiens), ());
  TEST(!index.ReadTown({"leclerc", "abeville"}, ms::LatLon(43.3, 5.4)), ());  // A typo only near the user.
  // A big town far away has the name typed, a big one near the user is one letter off: the near one is meant.
  town = index.ReadTown({"subway", "calas"}, amiens);
  TEST(town && town->m_town == "calais" && town->m_typed == "calas", ());
  town = index.ReadTown({"subway", "calas"}, ms::LatLon(43.3, 5.4));
  TEST(town && town->m_town == "calas" && town->m_typed.empty(), ());
  town = index.ReadTown({"subway", "calas"});
  TEST(town && town->m_town == "calas", ());
  // Five letters are enough for one typing error.
  town = index.ReadTown({"carrefour", "givor"});
  TEST(town && town->m_town == "givors" && town->m_typed == "givor", ());
  // With the installed packs' regions: a typo is corrected towards their communes only, and a commune elsewhere names
  // the town only at the end of the query ("eu ..." first is not Eu, Seine-Maritime, without its pack).
  std::vector<std::string> const somme = {"FR-80"};
  TEST(index.ReadTown({"leclerc", "abeville"}, {}, somme), ());
  TEST(!index.ReadTown({"leclerc", "abeville"}, {}, {"FR-62"}), ());
  TEST(index.ReadTown({"gare", "eu"}, {}, somme), ());
  TEST(!index.ReadTown({"eu", "gare"}, {}, somme), ());
  TEST(index.ReadTown({"amiens", "gare"}, {}, somme), ());

  // Communes typed: a whole name first, by its displayed name; a beginning after the first three results.
  Results results;
  for (auto const * name : {"A", "B", "C", "D"})
    results.AddResultNoChecks(Result(m2::PointD(0, 0), name));
  AddTypedCommunes("ami", mercator::FromLatLon(49.9, 2.3), results);
  TEST_EQUAL(results[3].GetString(), "Amiens", ());
  TEST_EQUAL(results[3].GetResultType(), Result::Type::VoltPlace, ());
  Results paris;
  AddTypedCommunes("paris", {}, paris);
  TEST_EQUAL(paris.GetCount(), 1, ());
  TEST_EQUAL(paris[0].GetString(), "Paris", ());
  // A small town far away after the places near the user named with every word: « Rue Cabriès » in Lyon first.
  ms::LatLon const lyon(45.76, 4.83);
  Results street;
  street.AddResultNoChecks(Result(mercator::FromLatLon(45.761, 4.831), "Rue Cabriès"));
  street.AddResultNoChecks(Result(mercator::FromLatLon(45.70, 4.80), "Boulangerie"));
  AddTypedCommunes("cabries", mercator::FromLatLon(lyon), street);
  TEST_EQUAL(street[0].GetString(), "Rue Cabriès", ());
  TEST_EQUAL(street[1].GetString(), "Cabriès", ());
  // Near it, or for a big city, the town first.
  Results nearby;
  nearby.AddResultNoChecks(Result(mercator::FromLatLon(43.44, 5.381), "Rue Cabriès"));
  AddTypedCommunes("cabries", mercator::FromLatLon(43.3, 5.4), nearby);
  TEST_EQUAL(nearby[0].GetString(), "Cabriès", ());
  Results city;
  city.AddResultNoChecks(Result(mercator::FromLatLon(45.761, 4.831), "Rue de Paris"));
  AddTypedCommunes("paris", mercator::FromLatLon(lyon), city);
  TEST_EQUAL(city[0].GetString(), "Paris", ());
  // Two letters only for a whole name.
  Results am;
  AddTypedCommunes("am", {}, am);
  TEST_EQUAL(am.GetCount(), 0, ());
  Results eu;
  AddTypedCommunes("eu", {}, eu);
  TEST_EQUAL(eu.GetCount(), 1, ());
  // Already found by the engine near the same place: not added again.
  Results known;
  known.AddResultNoChecks(Result(mercator::FromLatLon(50.05, 1.42), "Eu"));
  AddTypedCommunes("eu", {}, known);
  TEST_EQUAL(known.GetCount(), 1, ());
}

UNIT_TEST(VoltPlaces_Reorder)
{
  Results results;
  for (auto const * name : {"a", "b", "c"})
    results.AddResultNoChecks(Result(m2::PointD(0, 0), name));
  results.Reorder({2, 0, 1});
  TEST_EQUAL(results[0].GetString(), "c", ());
  TEST_EQUAL(results[2].GetString(), "b", ());
  TEST_EQUAL(results[1].GetPositionInResults(), 1, ());
}

UNIT_TEST(VoltPlaces_LowTextScoreIsNotMerged)
{
  PacksFixture f;
  // "house" alone matches My Kebab House through the OR query, with a weak text score.
  auto const places = PlacesIndex::Instance().Search("pizzeria house napoli", kCrecy, 10);
  TEST(!places.empty(), ());
  TEST_LESS(places[0].m_textScore, kMinPlaceTextScore, ());
  Results results;
  MergePlaces("pizzeria house napoli", places, mercator::FromLatLon(kCrecy), results);
  TEST_EQUAL(results.GetCount(), 0, ());
}
namespace
{
struct LyonPlace
{
  std::string m_name;
  double m_lat;
  double m_lon;
  std::string m_city = "Lyon";
  std::string m_cat = "mobility.parking";
  std::string m_label = "Parking";
};

// A pack of Lyon (schema 2) holding |places|, loaded alone in PlacesIndex.
std::string MakeLyonPack(std::string const & name, std::vector<LyonPlace> const & places)
{
  std::string const path = base::JoinPath(GetPlatform().TmpDir(), name);
  std::remove(path.c_str());
  sqlite3 * db = nullptr;
  TEST_EQUAL(sqlite3_open(path.c_str(), &db), SQLITE_OK, ());
  Exec(db, R"(
    CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
    CREATE TABLE place(id INTEGER PRIMARY KEY, sid TEXT, name TEXT, grp TEXT, cat TEXT, label TEXT, lat REAL,
                       lon REAL, cell INTEGER, address TEXT, city TEXT, sources TEXT, conf REAL, flags INTEGER,
                       updated INTEGER);
    CREATE TABLE synonym(variant TEXT PRIMARY KEY, canonical TEXT);
    CREATE TABLE commune(code TEXT, name TEXT, folded TEXT, lat REAL, lon REAL, population INTEGER, kind TEXT);
    INSERT INTO commune VALUES ('69123', 'Lyon', 'lyon', 45.7600, 4.8400, 520000, 'commune');
    CREATE TABLE catword(word TEXT, cat TEXT);
    INSERT INTO catword VALUES ('parking', 'mobility.parking');
    CREATE TABLE name(place INTEGER, kind TEXT, name TEXT);
    CREATE VIRTUAL TABLE fts USING fts5(names, city, cat, content='', contentless_delete=1,
                                        tokenize='unicode61 remove_diacritics 2', prefix='2 3');
    CREATE VIRTUAL TABLE tri USING fts5(names, content='', contentless_delete=1, tokenize='trigram');
    INSERT INTO meta VALUES ('generated', '"2026-12-16T10:00:00Z"'), ('region', '"FR-69"'), ('schema', '2');
  )");
  for (size_t i = 0; i < places.size(); ++i)
  {
    auto const & p = places[i];
    auto const id = std::to_string(i + 1);
    auto const folded = FoldForSearch(p.m_name);
    auto const quoted = [](std::string const & v) { return "'" + v + "'"; };
    Exec(db, "INSERT INTO place VALUES (" + id + ", 'ov:" + id + "', " + quoted(p.m_name) + ", 'g', " +
                 quoted(p.m_cat) + ", " + quoted(p.m_label) + ", " + std::to_string(p.m_lat) + ", " +
                 std::to_string(p.m_lon) + ", 0, '', " + quoted(p.m_city) + ", 'Overture', 0.9, 0, 0);");
    Exec(db, "INSERT INTO name VALUES (" + id + ", 'primary', " + quoted(p.m_name) + ");");
    Exec(db, "INSERT INTO fts(rowid, names, city, cat) VALUES (" + id + ", " + quoted(folded) + ", " +
                 quoted(FoldForSearch(p.m_city)) + ", " + quoted(FoldForSearch(p.m_label)) + ");");
    Exec(db, "INSERT INTO tri(rowid, names) VALUES (" + id + ", " + quoted(folded) + ");");
  }
  sqlite3_close(db);
  PlacesIndex::Instance().Clear();
  TEST(PlacesIndex::Instance().AddPack(path), ());
  return path;
}

std::string LyonIndex()
{
  return MakeNationalIndex("volt_lyon_index.sqlite",
                           "INSERT INTO area VALUES ('69123','commune','Lyon','69',45.7600,4.8400,520000),"
                           "('60999','commune','Ville','60',49.55,2.93,700);"
                           "INSERT INTO area_name VALUES ('69123','lyon'),('60999','ville');");
}

// About 78 m of longitude at Lyon.
double constexpr kLon78m = 0.001;
}  // namespace

// A name holding every word typed, the town included, is that place wherever it is: "musee givors" from afar is
// « Musée Givors » in Lyon, not a museum of Givors. From Givors, its own museum stays first.
UNIT_TEST(VoltPlaces_WholeNameNamingATownIsThatPlace)
{
  auto const index = MakeNationalIndex("volt_whole_name_index.sqlite",
                                       "INSERT INTO area VALUES ('69091','commune','Givors','69',45.5900,4.7700,20000);"
                                       "INSERT INTO area_name VALUES ('69091','givors');");
  auto const pack = MakeLyonPack("volt_whole_name.sqlite",
                                 {{"Musée Givors", 45.7600, 4.8400, "Lyon", "culture.museum", "Musée"},
                                  {"Musée Gallo-Romain", 45.5910, 4.7710, "Givors", "culture.museum", "Musée"}});
  auto res = PlacesIndex::Instance().Search("musee givors", ms::LatLon(48.85, 2.35), 5);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_place.m_name, "Musée Givors", ());
  res = PlacesIndex::Instance().Search("musee givors", ms::LatLon(45.5900, 4.7700), 5);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_place.m_name, "Musée Gallo-Romain", ());
  PlacesIndex::Instance().Clear();
  std::remove(pack.c_str());
  NationalIndex::Instance().Clear();
  std::remove(index.c_str());
}

// "parking <town>" replayed with 1 to 6 named car parks (audit 6.1): no jump at a count of names. A named one a few
// hundred metres away goes before a « Parking » next to the user, one 2.5 km away does not, whatever their number.
UNIT_TEST(VoltPlaces_NamedCarParksHaveNoThreshold)
{
  auto const index = LyonIndex();
  ms::LatLon const user(45.7600, 4.8400);
  std::vector<std::string> const kNames = {"Terreaux", "Bellecour", "Brotteaux", "Perrache", "Cordeliers", "Gerland"};
  for (double const namedKm : {0.4, 2.5})
  {
    for (size_t n = 1; n <= 6; ++n)
    {
      std::vector<LyonPlace> places = {{"Parking", 45.7600, 4.8400 + kLon78m * 100.0 / 78}};
      for (size_t i = 0; i < n; ++i)
        places.push_back({"Parking " + kNames[i], 45.7600,
                          4.8400 + kLon78m * (namedKm * 1000 + 150.0 * static_cast<double>(i)) / 78});
      auto const pack = MakeLyonPack("volt_parking_threshold.sqlite", places);
      auto const res = PlacesIndex::Instance().Search("parking lyon", user, 10);
      TEST_GREATER_OR_EQUAL(res.size(), n + 1, (n, namedKm));
      std::string const expected = namedKm < 1 ? "Parking Terreaux" : "Parking";
      TEST_EQUAL(res[0].m_place.m_name, expected, (n, namedKm));
      // The named ones among themselves: nearest first.
      double last = 0;
      for (auto const & sp : res)
      {
        if (sp.m_place.m_name == "Parking")
          continue;
        TEST_GREATER_OR_EQUAL(sp.m_distanceM, last, (n, namedKm, sp.m_place.m_name));
        last = sp.m_distanceM;
      }
      PlacesIndex::Instance().Clear();
      std::remove(pack.c_str());
    }
  }
  NationalIndex::Instance().Clear();
  std::remove(index.c_str());
}

// A large park of the map takes the pack's points of it, hundreds of metres away: « Parc du Thabor » was offered five
// times. Another park, a shop named after it and a park of the same name in another town stay.
UNIT_TEST(VoltPlaces_ALargeParkIsOneRow)
{
  classificator::Load();
  MwmSet::MwmId const mwm(std::make_shared<RegisteredMwmInfo>());
  auto const park = classif().GetTypeByPath({"leisure", "park"});
  ms::LatLon const center(48.1140, -1.6700);
  auto const north = [&](double m) { return ms::LatLon(center.m_lat + m / 111200.0, center.m_lon); };
  Results results;
  Result r(mercator::FromLatLon(center), "Parc du Thabor");
  r.FromFeature(FeatureID(mwm, 0), park, park, {});
  r.SetAddress("Rennes, Bretagne, France");
  results.AddResultNoChecks(std::move(r));

  struct Row
  {
    std::string m_name;
    double m_north;
    std::string m_city;
  };
  std::vector<ScoredPlace> places;
  for (auto const & [name, m, city] : std::vector<Row>{{"Jardin du Thabor", 400, "Rennes"},
                                                       {"Parc du Thabor", -500, "Rennes"},
                                                       {"Rennes Jardin du Thabor", 600, "Rennes"},
                                                       {"Parc du Thabor", 1900, "Rennes"},
                                                       {"Jardin du Thabor", 2000, "Rennes"},
                                                       {"Parc du Thabor", 2900, "Betton"},
                                                       {"Parc Oberthur", 700, "Rennes"},
                                                       {"Jardin public", 500, "Rennes"},
                                                       {"Pharmacie du Thabor", 450, "Rennes"}})
  {
    ScoredPlace sp;
    sp.m_place.m_name = name;
    sp.m_place.m_city = city;
    sp.m_place.m_latLon = north(m);
    sp.m_textScore = 1.0;
    sp.m_score = 0.5;
    places.push_back(sp);
  }
  MergePlaces("parc du thabor", places, mercator::FromLatLon(center), results);
  std::vector<std::string> rows;
  for (auto const & row : results)
    rows.push_back(row.GetString() + ", " + row.GetAddress());
  TEST_EQUAL(rows,
             (std::vector<std::string>{"Parc du Thabor, Rennes, Bretagne, France", "Jardin du Thabor, Rennes",
                                       "Parc du Thabor, Betton", "Parc Oberthur, Rennes", "Jardin public, Rennes",
                                       "Pharmacie du Thabor, Rennes"}),
             ());
}

// The map's own row of a pack place does not hold it below a farther one: « Parking Perret » 1 km away, put first by
// the engine, came before « Parking Terreaux » 300 m away, which the map also has, and every pack place after it.
UNIT_TEST(VoltPlaces_ItsOwnMapRowDoesNotHoldAPlaceBack)
{
  classificator::Load();
  MwmSet::MwmId const mwm(std::make_shared<RegisteredMwmInfo>());
  auto const parking = classif().GetTypeByPath({"amenity", "parking"});
  ms::LatLon const user(45.7600, 4.8400);
  auto const east = [&](double m) { return ms::LatLon(user.m_lat, user.m_lon + kLon78m * m / 78); };
  Results results;
  auto add = [&](std::string const & name, double m)
  {
    Result r(mercator::FromLatLon(east(m)), name);
    r.FromFeature(FeatureID(mwm, static_cast<uint32_t>(results.GetCount())), parking, parking, {});
    r.SetAddress("Lyon, Rhône, France");
    results.AddResultNoChecks(std::move(r));
  };
  add("Parking Perret", 1060);
  add("Parking Terreaux", 308);
  add("Parking Bellecour", 405);
  std::vector<ScoredPlace> places;
  for (auto const & [name, m] :
       std::vector<std::pair<std::string, double>>{{"Parking Terreaux", 309}, {"Parking Cordeliers", 357}})
  {
    ScoredPlace sp;
    sp.m_place.m_name = name;
    sp.m_place.m_label = "Parking";
    sp.m_place.m_latLon = east(m);
    sp.m_textScore = 1.0;
    sp.m_score = 0.99;
    sp.m_distanceM = m;
    sp.m_inNamedTown = true;
    sp.m_categoryAsked = true;
    places.push_back(sp);
  }
  MergePlaces("parking lyon", places, mercator::FromLatLon(user), results);
  std::vector<std::string> order;
  for (auto const & r : results)
    order.push_back(r.GetString());
  // The map's own rows too, nearest first: « Parking Perret » 1 km away came before « Parking Bellecour ».
  TEST_EQUAL(
      order,
      (std::vector<std::string>{"Parking Terreaux", "Parking Cordeliers", "Parking Bellecour", "Parking Perret"}), ());
}

// In the town typed, from the user: "parking lyon" 3 km east of the centre gives the car park next to the user.
UNIT_TEST(VoltPlaces_TownTypedIsOrderedFromTheUserInIt)
{
  auto const index = LyonIndex();
  ms::LatLon const user(45.7600, 4.8800);
  auto const pack = MakeLyonPack("volt_parking_user.sqlite",
                                 {{"Parking Terreaux", 45.7600, 4.8405}, {"Parking Villette", 45.7600, 4.8795}});
  auto res = PlacesIndex::Instance().Search("parking lyon", user, 10);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_place.m_name, "Parking Villette", ());
  // Away from Lyon, its centre orders them.
  res = PlacesIndex::Instance().Search("parking lyon", ms::LatLon(45.20, 5.70), 10);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_place.m_name, "Parking Terreaux", ());
  PlacesIndex::Instance().Clear();
  std::remove(pack.c_str());
  NationalIndex::Instance().Clear();
  std::remove(index.c_str());
}

// « Parking Lyon Hôtel de ville » names its own town: « de ville » is not the commune Ville (Oise), 400 km away.
UNIT_TEST(VoltPlaces_ANameWithItsOwnTownIsNotDoubtful)
{
  auto const index = LyonIndex();
  ms::LatLon const user(45.7600, 4.8400);
  auto const pack = MakeLyonPack("volt_parking_hdv.sqlite", {{"Parking Lyon Hôtel de ville", 45.7600, 4.8410},
                                                             {"Parking Celestins", 45.7600, 4.8450}});
  auto const res = PlacesIndex::Instance().Search("parking lyon", user, 10);
  TEST_GREATER_OR_EQUAL(res.size(), 2, ());
  TEST_EQUAL(res[0].m_place.m_name, "Parking Lyon Hôtel de ville", ());
  TEST(!res[0].m_doubtfulPosition, ());
  PlacesIndex::Instance().Clear();
  std::remove(pack.c_str());
  NationalIndex::Instance().Clear();
  std::remove(index.c_str());
}

// Benchmark of tools/volt/places/scenarios_places.tsv on real packs, same rule as search_pack.py --bench.
// Run with VOLT_PLACES_DIR=<dir of places-*.sqlite> VOLT_PLACES_SCENARIOS=<tsv>; skipped otherwise.
UNIT_TEST(VoltPlaces_RealPacksBench)
{
  char const * dir = std::getenv("VOLT_PLACES_DIR");
  char const * tsv = std::getenv("VOLT_PLACES_SCENARIOS");
  if (!dir || !tsv)
    return;
  auto & index = PlacesIndex::Instance();
  index.Clear();
  TEST_GREATER(index.LoadDirectory(dir), 0, ());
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
    auto const res = index.Search(f[2], ms::LatLon(ulat, ulon), 10);
    ms.push_back(std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count());
    std::optional<size_t> rank;
    for (size_t i = 0; i < res.size() && !rank; ++i)
      if (radius == 0 || ms::DistanceOnEarth(res[i].m_place.m_latLon, ms::LatLon(elat, elon)) <= radius)
        rank = i + 1;
    if (f[1] == "absent")
      rank = rank ? std::nullopt : std::optional<size_t>(1);
    ++n;
    top1 += rank == 1u;
    top5 += rank && *rank <= 5;
    LOG(LINFO, (f[0], f[2], rank ? std::to_string(*rank) : "-", res.empty() ? "-" : res[0].m_place.m_name, ms.back()));
  }
  std::sort(ms.begin(), ms.end());
  LOG(LINFO, (n, "scenarios, top1", top1, "top5", top5, "p50 ms", ms[ms.size() / 2], "max ms", ms.back()));
  index.Clear();
}
// The texts the packs give in French are shown in the app's language when it is one of the packs' languages.
UNIT_TEST(VoltPlaces_UiTextsInTheAppLanguage)
{
  using search::volt::Translate;
  using search::volt::UiText;
  TEST_EQUAL(Translate(UiText::Unverified, "fr"), "à vérifier", ());
  TEST_EQUAL(Translate(UiText::Unverified, "en"), "to be checked", ());
  TEST_EQUAL(Translate(UiText::Commune, "de"), "Gemeinde", ());
  TEST_EQUAL(Translate(UiText::Address, "it"), "Indirizzo", ());
  // Not translated: the caller keeps the pack's own text.
  TEST(Translate(UiText::Unverified, "ja").empty(), ());
}
// The packs as the generator of Places writes them (tools/volt/places/voltplaces/sample.py, invented places in Lyon):
// a change of the generator the phone could not read fails here.
UNIT_TEST(VoltPlaces_SamplePacksOfTheGenerator)
{
  PlacesIndex::Instance().Clear();
  NationalIndex::Instance().Clear();
  SCOPE_GUARD(clean, []
  {
    PlacesIndex::Instance().Clear();
    NationalIndex::Instance().Clear();
  });
  auto const path = [](char const * f)
  { return GetPlatform().TestsDataPathForFile(std::string("test_data/volt/") + f); };
  TEST(PlacesIndex::Instance().AddPack(path("places-6.1.sqlite")), ());
  TEST(PlacesIndex::Instance().AddPack(path("places-osm-6.1.sqlite")), ());
  TEST_EQUAL(PlacesIndex::Instance().GetRegions(), std::vector<std::string>{"FR-69"}, ());
  TEST(NationalIndex::Instance().Add(path("places-index-6.1.sqlite")), ());

  ms::LatLon const lyon(45.7640, 4.8357);
  // A place by its name, with the hours of the OpenStreetMap layer.
  auto const bakery = PlacesIndex::Instance().Search("boulangerie des exemples", lyon, 5);
  TEST(!bakery.empty(), ());
  TEST_EQUAL(bakery[0].m_place.m_name, "Boulangerie des Exemples", ());
  TEST_EQUAL(bakery[0].m_openingHours, "Mo-Sa 07:00-19:00", ());
  // A category in a commune.
  auto const pharmacy = PlacesIndex::Instance().Search("pharmacie lyon", lyon, 5);
  TEST(!pharmacy.empty(), ());
  TEST_EQUAL(pharmacy[0].m_place.m_name, "Pharmacie de l'Essai", ());
  // Folded as the phone folds the query.
  auto const imbiss = PlacesIndex::Instance().Search("hauptstrasse", lyon, 5);
  TEST(!imbiss.empty(), ());
  TEST_EQUAL(imbiss[0].m_place.m_name, "Hauptstraße Imbiss", ());
  // The communes of the index.
  auto const communes = NationalIndex::Instance().CommunesStartingWith("villeur", 5);
  TEST(!communes.empty(), ());
  TEST_EQUAL(communes[0].m_name, "Villeurbanne", ());
  auto const town = NationalIndex::Instance().ReadTown({"boulangerie", "villeurbanne"});
  TEST(town && town->m_town == "villeurbanne", ());
}

UNIT_TEST(VoltPlaces_FoldsLettersWithoutDecomposition)
{
  TEST_EQUAL(FoldForSearch("Hauptstraße"), "hauptstrasse", ());
  TEST_EQUAL(FoldForSearch("Søndergade"), "sondergade", ());
  TEST_EQUAL(FoldForSearch("Łódź"), "lodz", ());
  TEST_EQUAL(FoldForSearch("Đakovo"), "dakovo", ());
  TEST_EQUAL(FoldForSearch("Kırşehir"), "kirsehir", ());
}

}  // namespace volt_places_tests
