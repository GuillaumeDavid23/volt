#include "testing/testing.hpp"

#include "drape_frontend/stylist.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/drawing_rules.hpp"
#include "indexer/feature.hpp"
#include "indexer/feature_visibility.hpp"
#include "indexer/map_object.hpp"
#include "indexer/map_style_reader.hpp"
#include "indexer/scales.hpp"

#include "drape/hatching_decl.hpp"

#include <algorithm>
#include <array>
#include <initializer_list>
#include <memory>
#include <string>
#include <vector>

namespace
{
auto constexpr kStyles = []
{
  std::array<MapStyle, MapStyleCount - 1> styles{};
  for (size_t i = 0, s = 0; s < MapStyleCount; ++s)
    if (auto const style = static_cast<MapStyle>(s); style != MapStyleMerged)
      styles[i++] = style;
  return styles;
}();

class WaterArea : public osm::MapObject
{
public:
  explicit WaterArea(std::initializer_list<uint32_t> types)
  {
    m_geomType = feature::GeomType::Area;
    m_triangles = {{0.0, 0.0}, {0.01, 0.0}, {0.0, 0.01}};
    for (auto type : types)
      m_types.Add(type);
  }
};

class SampleFeature : public osm::MapObject
{
public:
  SampleFeature(uint32_t type, feature::GeomType geomType)
  {
    m_geomType = geomType;
    m_points = {{0.0, 0.0}, {0.01, 0.01}};
    m_triangles = {{0.0, 0.0}, {0.01, 0.0}, {0.0, 0.01}};
    m_types.Add(type);
    m_name.Add("en", "Sample");
    m_houseNumber = "12";
  }
};

class StyleSnapshotFixture
{
public:
  StyleSnapshotFixture() : m_originalStyle(GetStyleReader().GetCurrentStyle())
  {
    classificator::Load();
    for (auto const style : kStyles)
      classificator::EnsureStyleLoaded(style);
  }

  ~StyleSnapshotFixture() { GetStyleReader().SetCurrentStyle(m_originalStyle); }

private:
  MapStyle const m_originalStyle;
};

void TestSameRules(df::Stylist const & actual, df::Stylist const & expected)
{
  TEST_EQUAL(actual.m_symbolRule, expected.m_symbolRule, ());
  TEST_EQUAL(actual.m_captionRule, expected.m_captionRule, ());
  TEST_EQUAL(actual.m_houseNumberRule, expected.m_houseNumberRule, ());
  TEST_EQUAL(actual.m_pathtextRule, expected.m_pathtextRule, ());
  TEST_EQUAL(actual.m_shieldRule, expected.m_shieldRule, ());
  TEST_EQUAL(actual.m_areaRule, expected.m_areaRule, ());
  TEST_EQUAL(actual.m_hatchingRule, expected.m_hatchingRule, ());
  TEST(std::equal(actual.m_lineRules.begin(), actual.m_lineRules.end(), expected.m_lineRules.begin(),
                  expected.m_lineRules.end()),
       ());
}

UNIT_CLASS_TEST(StyleSnapshotFixture, Stylist_NoHouseNumbers)
{
  auto const & cl = classif();
  for (auto const style : kStyles)
  {
    GetStyleReader().SetCurrentStyle(style);
    for (auto const & path : std::vector<std::vector<std::string>>{{"building", "address"}, {"building"}, {"shop"}})
    {
      SampleFeature object(cl.GetTypeByPath(path), feature::GeomType::Point);
      auto feature = FeatureType::CreateFromMapObject(object);
      TEST_EQUAL(feature->GetHouseNumber(), "12", ());
      for (uint8_t zoom = 16; zoom <= scales::GetUpperStyleScale(); ++zoom)
      {
        df::Stylist const stylist(*feature, zoom, StringUtf8Multilang::kEnglishCode, style);
        TEST(stylist.m_houseNumberRule == nullptr, (style, zoom));
        TEST(!stylist.m_captionDescriptor.IsHouseNumberExists(), (style, zoom));
      }
    }
  }
}

UNIT_CLASS_TEST(StyleSnapshotFixture, Stylist_HouseNumbersOfDestinationStreet)
{
  auto constexpr kStyle = MapStyleVehicleLight;
  GetStyleReader().SetCurrentStyle(kStyle);
  SampleFeature object(classif().GetTypeByPath({"building", "address"}), feature::GeomType::Point);
  auto feature = FeatureType::CreateFromMapObject(object);

  df::MapContext context{.m_isNavigating = true, .m_isNearDestination = true};
  context.m_houseNumbers = std::make_shared<std::vector<FeatureID> const>(1, feature->GetID());
  int constexpr kZoom = 18;
  TEST(df::Stylist(*feature, kZoom, StringUtf8Multilang::kEnglishCode, kStyle, context).m_houseNumberRule, ());
  context.m_houseNumbers = std::make_shared<std::vector<FeatureID> const>();
  TEST(!df::Stylist(*feature, kZoom, StringUtf8Multilang::kEnglishCode, kStyle, context).m_houseNumberRule, ());
}

// See TileInfo::ReadPlaceCandidates.
UNIT_CLASS_TEST(StyleSnapshotFixture, Stylist_OnlyBigVillagesOnTripView)
{
  auto constexpr kStyle = MapStyleVehicleLight;
  GetStyleReader().SetCurrentStyle(kStyle);
  auto const type = classif().GetTypeByPath({"place", "village"});
  TEST_EQUAL(feature::GetDrawableScaleRange(type).first, 10, ("The style names some villages"));

  SampleFeature object(type, feature::GeomType::Point);
  auto feature = FeatureType::CreateFromMapObject(object);
  // The names themselves need a map, so look at the rules.
  auto const hasName = [&](int zoom)
  {
    drule::KeysT keys;
    classif().GetObject(type)->GetSuitable(zoom, feature::GeomType::Point, keys);
    TEST(!keys.empty(), (zoom));
    feature::FilterRulesByRuntimeSelector(*feature, zoom, drule::GetRules(kStyle), keys);
    return !keys.empty();
  };
  TEST(!hasName(10), ("No population, so a small village"));
  TEST(hasName(11), ());
}

UNIT_CLASS_TEST(StyleSnapshotFixture, Stylist_MapContext)
{
  auto const & cl = classif();
  auto constexpr kStyle = MapStyleVehicleLight;
  GetStyleReader().SetCurrentStyle(kStyle);
  auto const isVisible = [&](std::vector<std::string> const & path, df::MapContext const & context,
                             feature::GeomType geomType = feature::GeomType::Point)
  {
    SampleFeature object(cl.GetTypeByPath(path), geomType);
    auto feature = FeatureType::CreateFromMapObject(object);
    df::Stylist const s(*feature, 18, StringUtf8Multilang::kEnglishCode, kStyle, context);
    return s.m_symbolRule || s.m_captionRule || !s.m_lineRules.empty();
  };

  std::vector<std::string> const shop{"shop", "supermarket"}, museum{"tourism", "museum"}, fuel{"amenity", "fuel"},
      charger{"amenity", "charging_station", "motorcar"}, hospital{"amenity", "hospital"},
      footway{"highway", "footway"}, track{"highway", "track"}, street{"highway", "residential"};

  df::MapContext const exploration{.m_energy = df::VehicleEnergy::Electric};
  TEST(isVisible({"power", "substation"}, exploration), ());
  for (auto const & path : {shop, museum, fuel, charger, hospital})
    TEST(isVisible(path, exploration), (path));

  df::MapContext context{.m_isNavigating = true, .m_energy = df::VehicleEnergy::Electric};
  TEST(!isVisible(shop, context), ());
  TEST(!isVisible(fuel, context), ());
  TEST(!isVisible({"power", "substation"}, context), ());
  for (auto const & path : {museum, charger, hospital})
    TEST(isVisible(path, context), (path));
  TEST(!isVisible(footway, context, feature::GeomType::Line), ());
  TEST(!isVisible(track, context, feature::GeomType::Line), ());
  TEST(isVisible(footway, exploration, feature::GeomType::Line), ());

  context.m_road = df::RoadContext::Country;
  TEST(isVisible(museum, context), ());
  TEST(isVisible(track, context, feature::GeomType::Line), ());

  context.m_road = df::RoadContext::Fast;
  TEST(!isVisible(track, context, feature::GeomType::Line), ());
  TEST(!isVisible(museum, context), ());
  TEST(!isVisible(footway, context, feature::GeomType::Line), ());
  TEST(isVisible(charger, context), ());
  TEST(isVisible(hospital, context), ());
  TEST(isVisible(street, context, feature::GeomType::Line), ());

  context.m_isNearDestination = true;
  TEST(isVisible(shop, context), ());
  TEST(!isVisible(fuel, context), ());
  TEST(!isVisible({"power", "substation"}, context), ());

  context.m_energy = df::VehicleEnergy::Thermal;
  TEST(isVisible(fuel, context), ());
  TEST(!isVisible(charger, context), ());
  for (auto const energy : {df::VehicleEnergy::Hybrid, df::VehicleEnergy::Unknown})
  {
    context.m_energy = energy;
    TEST(isVisible(fuel, context), ());
    TEST(isVisible(charger, context), ());
  }
}

UNIT_TEST(Stylist_IsHatching)
{
  classificator::Load();
  auto const & cl = classif();

  auto const & checker = df::IsHatchingTerritoryChecker::Instance();

  TEST(checker(cl.GetTypeByPath({"boundary", "protected_area", "1"})), ());
  TEST(!checker(cl.GetTypeByPath({"boundary", "protected_area", "2"})), ());
  TEST(!checker(cl.GetTypeByPath({"boundary", "protected_area"})), ());

  TEST(checker(cl.GetTypeByPath({"boundary", "national_park"})), ());

  TEST(checker(cl.GetTypeByPath({"landuse", "military", "danger_area"})), ());

  TEST(checker(cl.GetTypeByPath({"amenity", "prison"})), ());
}

UNIT_TEST(Stylist_IsAreaPattern)
{
  classificator::Load();
  auto const & cl = classif();

  // Constructing the singleton resolves every checker type via GetTypeByPath, which CHECKs the type
  // exists - so an invalid path (e.g. the 3-level natural=beach=sand mistaken for 2-level) fails here.
  auto const & checker = df::IsAreaPatternChecker::Instance();

  // Stipple: sandy / desert surfaces and intermittent water. natural=sand is a beach subtype, matched via the parent.
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"natural", "beach"})), dp::kStipplePattern, ());
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"natural", "beach", "sand"})), dp::kStipplePattern, ());
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"natural", "desert"})), dp::kStipplePattern, ());
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"natural", "water", "intermittent"})), dp::kStipplePattern, ());
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"landuse", "basin", "intermittent"})), dp::kStipplePattern, ());

  // Speckle: rocky surfaces.
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"natural", "scree"})), dp::kSpecklePattern, ());
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"natural", "bare_rock"})), dp::kSpecklePattern, ());

  // Grid: planted landuse.
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"landuse", "orchard"})), dp::kGridPattern, ());
  TEST_EQUAL(checker.GetPattern(cl.GetTypeByPath({"landuse", "vineyard"})), dp::kGridPattern, ());

  // Permanent water and unrelated area types get no pattern.
  TEST(checker.GetPattern(cl.GetTypeByPath({"natural", "water"})).empty(), ());
  TEST(checker.GetPattern(cl.GetTypeByPath({"landuse", "basin"})).empty(), ());
}

UNIT_TEST(Stylist_IntermittentWaterAreaPriority)
{
  auto & reader = GetStyleReader();
  for (size_t s = 0; s < MapStyleCount; ++s)
  {
    auto const style = static_cast<MapStyle>(s);
    if (style == MapStyleMerged)
      continue;
    reader.SetCurrentStyle(style);
    classificator::Load();
    auto const & cl = classif();
    auto const lake = cl.GetTypeByPath({"natural", "water", "lake"});
    auto const intermittent = cl.GetTypeByPath({"natural", "water", "intermittent"});
    auto const ditch = cl.GetTypeByPath({"natural", "water", "ditch"});
    auto const river = cl.GetTypeByPath({"waterway", "river"});
    auto const basin = cl.GetTypeByPath({"landuse", "basin"});
    auto const intermittentBasin = cl.GetTypeByPath({"landuse", "basin", "intermittent"});
    auto const areaPriority = [style](std::initializer_list<uint32_t> types, uint8_t zoom)
    {
      auto feature = FeatureType::CreateFromMapObject(WaterArea(types));
      df::Stylist stylist(*feature, zoom, StringUtf8Multilang::kEnglishCode, style);
      CHECK(stylist.m_areaRule != nullptr, ());
      return stylist.m_areaRule->priority;
    };

    auto const permanentDepthPriority = areaPriority({lake}, 14);
    auto const intermittentDepthPriority = areaPriority({lake, intermittent}, 14);
    auto const ditchDepthPriority = areaPriority({ditch, intermittent}, 14);
    drule::KeysT lineKeys;
    feature::GetDrawRule({river}, 14, feature::GeomType::Line, lineKeys);
    auto const line =
        std::find_if(lineKeys.begin(), lineKeys.end(), [](drule::Key const & k) { return k.m_type == drule::line; });
    CHECK(line != lineKeys.end(), ());
    // BG-top scales style priority by 0.1; gaps above 8 stay distinct even with a 16-bit depth buffer.
    TEST_GREATER(intermittentDepthPriority - line->m_priority, 8, (style));
    TEST_GREATER(permanentDepthPriority - intermittentDepthPriority, 8, (style));
    TEST_GREATER(ditchDepthPriority - permanentDepthPriority, 8, (style));
    TEST_EQUAL(areaPriority({ditch, intermittent}, 11), intermittentDepthPriority, (style));
    TEST_LESS(areaPriority({intermittentBasin}, 14), areaPriority({basin}, 14), (style));
  }
  reader.SetCurrentStyle(kDefaultMapStyle);
  classificator::Load();
}

UNIT_CLASS_TEST(StyleSnapshotFixture, Stylist_ExplicitStyleIgnoresGlobalSwitches)
{
  using feature::GeomType;
  struct Sample
  {
    uint32_t m_type;
    GeomType m_geomType;
  };
  auto const & cl = classif(MapStyleDefaultLight);
  std::array const samples = {Sample{cl.GetTypeByPath({"highway", "motorway"}), GeomType::Line},
                              Sample{cl.GetTypeByPath({"highway", "path"}), GeomType::Line},
                              Sample{cl.GetTypeByPath({"amenity", "cafe"}), GeomType::Point},
                              Sample{cl.GetTypeByPath({"building"}), GeomType::Area},
                              Sample{cl.GetTypeByPath({"natural", "water", "lake"}), GeomType::Area}};

  for (auto const style : kStyles)
  {
    for (auto const & sample : samples)
    {
      auto feature = FeatureType::CreateFromMapObject(SampleFeature(sample.m_type, sample.m_geomType));
      bool hasRules = false;
      for (uint8_t zoom = 1; zoom <= 19; ++zoom)
      {
        GetStyleReader().SetCurrentStyle(style);
        df::Stylist const expected(*feature, zoom, StringUtf8Multilang::kEnglishCode, style);
        hasRules = hasRules || expected.m_symbolRule || expected.m_areaRule || !expected.m_lineRules.empty();
        for (auto const current : kStyles)
        {
          GetStyleReader().SetCurrentStyle(current);
          df::Stylist const actual(*feature, zoom, StringUtf8Multilang::kEnglishCode, style);
          TestSameRules(actual, expected);
        }
      }
      TEST(hasRules, (style, sample.m_type));
    }
  }
}
}  // namespace
