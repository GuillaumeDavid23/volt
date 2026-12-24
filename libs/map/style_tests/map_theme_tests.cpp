#include "testing/testing.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/drawing_rules.hpp"
#include "indexer/map_style.hpp"
#include "indexer/map_style_reader.hpp"

#include <vector>

namespace map_theme_tests
{
// Everything that a rule says except its colours: the kinds, the zooms and the priorities of all the types.
std::vector<drule::Key> GetKeys(MapStyle style, MapTheme theme)
{
  std::vector<drule::Key> keys;
  auto const & c = classif(style, theme);
  c.ForEachTree([&](ClassifObject const * object, uint32_t)
  {
    for (int zoom = 1; zoom <= scales::GetUpperStyleScale(); ++zoom)
    {
      for (auto const geomType : {feature::GeomType::Point, feature::GeomType::Line, feature::GeomType::Area})
      {
        drule::KeysT suitable;
        object->GetSuitable(zoom, geomType, suitable);
        keys.insert(keys.end(), suitable.begin(), suitable.end());
      }
    }
  });
  return keys;
}

UNIT_TEST(MapTheme_SameRulesOtherColors)
{
  for (auto const style : {MapStyleDefaultLight, MapStyleDefaultDark, MapStyleVehicleLight, MapStyleVehicleDark,
                           MapStyleOutdoorsLight, MapStyleOutdoorsDark})
  {
    classificator::EnsureStyleLoaded(style, kDefaultMapTheme);
    auto const expected = GetKeys(style, kDefaultMapTheme);
    auto const & defaultRules = drule::GetRules(style, kDefaultMapTheme);
    TEST_GREATER(expected.size(), 1000, (style));

    for (auto const theme : {MapTheme::Graphite, MapTheme::Nature})
    {
      classificator::EnsureStyleLoaded(style, theme);
      auto const keys = GetKeys(style, theme);
      TEST_EQUAL(keys.size(), expected.size(), (style, theme));
      for (size_t i = 0; i < keys.size(); ++i)
        TEST(keys[i].m_type == expected[i].m_type && keys[i].m_index == expected[i].m_index &&
                 keys[i].m_priority == expected[i].m_priority,
             (style, theme, i));

      auto const & rules = drule::GetRules(style, theme);
      TEST_NOT_EQUAL(rules.GetBgColor(15), defaultRules.GetBgColor(15), (style, theme));
      // The driver finds the same route and traffic in all the themes.
      for (auto const * name : {"Route", "RouteOutline", "RouteAlternative", "TrafficG0", "TrafficG3"})
        TEST_EQUAL(rules.GetColor(name), defaultRules.GetColor(name), (style, theme, name));
    }
  }
}

UNIT_TEST(MapTheme_IndependentOfDayAndNight)
{
  auto & reader = GetStyleReader();
  for (auto const theme : {MapTheme::Graphite, MapTheme::Nature, MapTheme::Clarte})
  {
    classificator::EnsureStyleLoaded(MapStyleVehicleLight, theme);
    reader.SetCurrentTheme(theme);
    for (auto const style : {MapStyleVehicleLight, MapStyleVehicleDark})
    {
      TEST(classificator::IsStyleLoaded(style), (style, theme));
      TEST_EQUAL(&drule::GetRules(style), &drule::GetRules(style, theme), ());
    }
    TEST_NOT_EQUAL(drule::GetRules(MapStyleVehicleLight).GetBgColor(15),
                   drule::GetRules(MapStyleVehicleDark).GetBgColor(15), (theme));
  }
  TEST_EQUAL(reader.GetCurrentTheme(), kDefaultMapTheme, ());
}

UNIT_TEST(MapTheme_Settings)
{
  for (size_t i = 0; i < kMapThemeCount; ++i)
    TEST_EQUAL(MapThemeFromSettings(DebugPrint(static_cast<MapTheme>(i))), static_cast<MapTheme>(i), ());
  TEST_EQUAL(MapThemeFromSettings("horizon"), kDefaultMapTheme, ());
}
}  // namespace map_theme_tests
