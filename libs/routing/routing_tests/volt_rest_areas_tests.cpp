#include "testing/testing.hpp"

#include "routing/volt_rest_areas.hpp"

#include "generator/generator_tests_support/test_feature.hpp"
#include "generator/generator_tests_support/test_with_custom_mwms.hpp"

#include "geometry/mercator.hpp"

#include <algorithm>

namespace volt_rest_areas_tests
{
using namespace generator::tests_support;
using namespace routing::volt;

UNIT_CLASS_TEST(TestWithCustomMwms, VoltRestAreas_OnlyThoseOfTheBox)
{
  TestPOI rest(m2::PointD(0.0, 0.0), "Aire du Test", "default");
  rest.SetTypes({{"highway", "rest_area"}});
  TestPOI services(m2::PointD(0.001, 0.0), "", "default");
  services.SetTypes({{"highway", "services"}});
  TestPOI far(m2::PointD(0.5, 0.5), "Aire lointaine", "default");
  far.SetTypes({{"highway", "rest_area"}});
  TestPOI other(m2::PointD(0.0, 0.001), "Station", "default");
  other.SetTypes({{"amenity", "fuel"}});

  BuildCountry("Testland", [&](TestMwmBuilder & builder)
  {
    builder.Add(rest);
    builder.Add(services);
    builder.Add(far);
    builder.Add(other);
  });

  auto areas = GetRestAreas(m_dataSource, m2::RectD(-0.01, -0.01, 0.01, 0.01));
  std::sort(areas.begin(), areas.end(), [](auto const & a, auto const & b) { return a.m_services < b.m_services; });
  TEST_EQUAL(areas.size(), 2, ());
  TEST(!areas[0].m_services, ());
  TEST_EQUAL(areas[0].m_name, "Aire du Test", ());
  TEST(areas[1].m_services, ());
  TEST(areas[1].m_name.empty(), (areas[1].m_name));
  TEST(mercator::FromLatLon(areas[0].m_center).EqualDxDy(rest.GetCenter(), 1e-4), (areas[0].m_center));
}

UNIT_TEST(VoltRestAreas_Line)
{
  TEST_EQUAL(ToLine({{49.5, 2.25}, "Aire\tdu\nTest", true}), "1\t49.5\t2.25\tAire du Test", ());
}
}  // namespace volt_rest_areas_tests
