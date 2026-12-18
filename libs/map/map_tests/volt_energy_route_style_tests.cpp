#include "testing/testing.hpp"

#include "map/volt_energy_route_style.hpp"

#include "drape_frontend/route_renderer.hpp"

namespace volt_energy_route_style_tests
{
using volt::EnergyBand;
using volt::EnergyBandClass;

df::Subroute MakeSubroute(size_t segments)
{
  df::Subroute subroute;
  std::vector<m2::PointD> points;
  for (size_t i = 0; i <= segments; ++i)
    points.emplace_back(static_cast<double>(i) * 0.001, 0.0);
  subroute.m_polyline = m2::PolylineD(std::move(points));
  subroute.AddStyle(df::SubrouteStyle(df::kRouteColor, df::kRouteOutlineColor));
  return subroute;
}

UNIT_TEST(VoltEnergy_NoBandsLeavesTheRouteAlone)
{
  auto subroute = MakeSubroute(3);
  TEST(!volt::ApplyEnergyStyles({100.0, 200.0, 300.0}, {}, subroute), ());
  TEST(subroute.m_styleType == df::SubrouteStyleType::Single, ());
  TEST_EQUAL(subroute.m_style.size(), 1, ());
}

UNIT_TEST(VoltEnergy_RunsOfSegmentsGetOneStyleEach)
{
  // Route segments end at 100..600 m; bands: comfortable to 250 m, near to 450 m, below after.
  auto subroute = MakeSubroute(6);
  std::vector<EnergyBand> const bands = {{0.0, 250.0, EnergyBandClass::Comfortable},
                                         {250.0, 450.0, EnergyBandClass::NearReserve},
                                         {450.0, 600.0, EnergyBandClass::BelowReserve}};
  TEST(volt::ApplyEnergyStyles({100.0, 200.0, 300.0, 400.0, 500.0, 600.0}, bands, subroute), ());
  TEST(subroute.m_styleType == df::SubrouteStyleType::Multiple, ());
  TEST_EQUAL(subroute.m_style.size(), 3, ());
  TEST_EQUAL(subroute.m_style[0].m_color, df::kRouteColor, ());
  TEST_EQUAL(subroute.m_style[0].m_startIndex, 0, ());
  TEST_EQUAL(subroute.m_style[0].m_endIndex, 2, ());
  TEST_EQUAL(subroute.m_style[1].m_color, volt::kRouteEnergyNearReserveColor, ());
  TEST_EQUAL(subroute.m_style[1].m_startIndex, 2, ());
  TEST_EQUAL(subroute.m_style[1].m_endIndex, 4, ());
  TEST_EQUAL(subroute.m_style[2].m_color, volt::kRouteEnergyBelowReserveColor, ());
  TEST_EQUAL(subroute.m_style[2].m_startIndex, 4, ());
  TEST_EQUAL(subroute.m_style[2].m_endIndex, 6, ());
  for (auto const & style : subroute.m_style)
    TEST_EQUAL(style.m_outlineColor, df::kRouteOutlineColor, ());
}

UNIT_TEST(VoltEnergy_SegmentsOutsideTheBandsKeepTheRouteColor)
{
  // A later subroute (after a stop) starts at 1000 m; bands only cover up to 1150 m.
  auto subroute = MakeSubroute(3);
  std::vector<EnergyBand> const bands = {{0.0, 1150.0, EnergyBandClass::BelowReserve}};
  TEST(volt::ApplyEnergyStyles({1100.0, 1200.0, 1300.0}, bands, subroute), ());
  TEST_EQUAL(subroute.m_style.size(), 2, ());
  TEST_EQUAL(subroute.m_style[0].m_color, volt::kRouteEnergyBelowReserveColor, ());
  TEST_EQUAL(subroute.m_style[1].m_color, df::kRouteColor, ());
  TEST_EQUAL(subroute.m_style[1].m_endIndex, 3, ());
}

UNIT_TEST(VoltEnergy_FlatFormIsChecked)
{
  auto const ok = volt::EnergyBandsFromFlat({0.0, 1000.0, 0.0, 1000.0, 2500.0, 2.0});
  TEST_EQUAL(ok.size(), 2, ());
  TEST(ok[1].m_class == EnergyBandClass::BelowReserve, ());
  TEST(volt::EnergyBandsFromFlat({0.0, 1000.0}).empty(), ());
  TEST(volt::EnergyBandsFromFlat({0.0, 1000.0, 3.0}).empty(), ());
  TEST(volt::EnergyBandsFromFlat({1000.0, 0.0, 0.0}).empty(), ());
  TEST(volt::EnergyBandsFromFlat({0.0, 1000.0, 0.0, 900.0, 2000.0, 1.0}).empty(), ());
}
}  // namespace volt_energy_route_style_tests
