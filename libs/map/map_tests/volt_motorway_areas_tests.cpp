#include "testing/testing.hpp"

#include "generator/generator_tests_support/test_feature.hpp"
#include "generator/generator_tests_support/test_mwm_builder.hpp"
#include "generator/generator_tests_support/test_with_custom_mwms.hpp"

#include "map/volt_motorway_areas.hpp"

#include "indexer/classificator.hpp"

#include "geometry/mercator.hpp"

#include <string>
#include <vector>

namespace volt_motorway_areas_tests
{
using generator::tests_support::TestBuilding;
using generator::tests_support::TestMwmBuilder;
using generator::tests_support::TestPOI;

class MotorwayAreasTest : public generator::tests_support::TestWithCustomMwms
{};

// Metres east and north of a place on the equator, where a metre is the same both ways.
m2::PointD At(double eastM, double northM)
{
  return {mercator::MetersToMercator(eastM), mercator::MetersToMercator(northM)};
}

TestPOI Poi(m2::PointD const & p, base::StringIL const & type, std::string const & name = "")
{
  TestPOI poi(p, name, "default");
  poi.SetTypes({type});
  return poi;
}

TestBuilding Outline(m2::PointD const & from, m2::PointD const & to, std::string const & name)
{
  TestBuilding area(m2::RectD(from, to), name, "", "", "default");
  area.SetType(classif().GetTypeByPath({std::string_view("highway"), std::string_view("services")}));
  return area;
}

std::vector<m2::PointD> const kRoute = {At(0, 0), At(3000, 0), At(5000, 0), At(20000, 0)};

UNIT_CLASS_TEST(MotorwayAreasTest, InDrivingOrderWithWhatTheyOffer)
{
  BuildCountry("Motorway", [](TestMwmBuilder & builder)
  {
    builder.Add(Poi(At(12000, -100), {"highway", "rest_area"}, "Plain"));
    builder.Add(Poi(At(12050, -100), {"amenity", "toilets"}));
    // Further than what belongs to a point.
    builder.Add(Poi(At(12400, -100), {"amenity", "restaurant"}));

    builder.Add(Outline(At(3800, -400), At(4200, -100), "Services"));
    builder.Add(Poi(At(3850, -350), {"amenity", "fuel"}));
    builder.Add(Poi(At(4100, -150), {"amenity", "fast_food"}));
    // Next to the outline: a village, not the area.
    builder.Add(Poi(At(4250, -200), {"amenity", "toilets"}));
  });

  auto const areas = volt::GetMotorwayAreasAlong(m_dataSource, kRoute);
  TEST_EQUAL(areas.size(), 2, ());
  TEST_EQUAL(areas[0].m_name, "Services", ());
  TEST(areas[0].m_services, ());
  TEST_ALMOST_EQUAL_ABS(areas[0].m_distM, 4000.0, 20.0, ());
  TEST_ALMOST_EQUAL_ABS(areas[0].m_radiusM, 250.0, 5.0, ());
  TEST_EQUAL(areas[0].m_facilities, volt::Food | volt::Fuel, ());

  TEST_EQUAL(areas[1].m_name, "Plain", ());
  TEST(!areas[1].m_services, ());
  TEST_ALMOST_EQUAL_ABS(areas[1].m_distM, 12000.0, 20.0, ());
  TEST_EQUAL(areas[1].m_radiusM, 0.0, ());
  TEST_EQUAL(areas[1].m_facilities, volt::Toilets, ());
}

UNIT_CLASS_TEST(MotorwayAreasTest, FarFromTheRouteOrNoRoute)
{
  BuildCountry("Motorway", [](TestMwmBuilder & builder)
  { builder.Add(Poi(At(6000, 700), {"highway", "services"}, "Another road")); });

  TEST(volt::GetMotorwayAreasAlong(m_dataSource, kRoute).empty(), ());
  TEST(volt::GetMotorwayAreasAlong(m_dataSource, {}).empty(), ());
  TEST(volt::GetMotorwayAreasAlong(m_dataSource, {At(6000, 700)}).empty(), ());
}

UNIT_TEST(MotorwayAreas_Line)
{
  volt::MotorwayArea area;
  area.m_distM = 1234.56;
  area.m_center = {49.5, 2.25};
  area.m_services = true;
  area.m_facilities = volt::Food | volt::Toilets;
  area.m_name = "Nord; Sud";
  TEST_EQUAL(volt::ToLine(area), "1234.6;49.500000;2.250000;0.0;1;5;Nord; Sud", ());
}
}  // namespace volt_motorway_areas_tests
