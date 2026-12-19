#include "map/volt_energy_route_style.hpp"

#include "drape_frontend/route_renderer.hpp"

#include "base/assert.hpp"

#include <algorithm>

namespace volt
{
std::string const kRouteEnergyNearReserveColor = "RouteEnergyNearReserve";
std::string const kRouteEnergyBelowReserveColor = "RouteEnergyBelowReserve";

namespace
{
std::string const & ColorOf(EnergyBandClass c)
{
  switch (c)
  {
  case EnergyBandClass::Comfortable: return df::kRouteColor;
  case EnergyBandClass::NearReserve: return kRouteEnergyNearReserveColor;
  case EnergyBandClass::BelowReserve: return kRouteEnergyBelowReserveColor;
  }
  UNREACHABLE();
}

EnergyBandClass ClassAt(std::vector<EnergyBand> const & bands, double distM)
{
  // Bands are sorted and contiguous: the first one ending at or after |distM| holds it.
  auto const it = std::lower_bound(bands.begin(), bands.end(), distM,
                                   [](EnergyBand const & b, double d) { return b.m_endM < d; });
  if (it == bands.end() || distM <= it->m_startM)
    return EnergyBandClass::Comfortable;
  return it->m_class;
}
}  // namespace

std::vector<EnergyBand> EnergyBandsFromFlat(std::vector<double> const & flat)
{
  std::vector<EnergyBand> bands;
  if (flat.size() % 3 != 0)
    return bands;
  bands.reserve(flat.size() / 3);
  for (size_t i = 0; i < flat.size(); i += 3)
  {
    auto const c = flat[i + 2];
    bool const ordered = flat[i] < flat[i + 1] && (bands.empty() || bands.back().m_endM <= flat[i]);
    if (!ordered || !(c == 0.0 || c == 1.0 || c == 2.0))
      return {};
    bands.push_back({flat[i], flat[i + 1], static_cast<EnergyBandClass>(static_cast<uint8_t>(c))});
  }
  return bands;
}

bool ApplyEnergyStyles(std::vector<double> const & segmentEndM, std::vector<EnergyBand> const & bands,
                       df::Subroute & subroute)
{
  if (bands.empty() || segmentEndM.empty())
    return false;
  ASSERT_EQUAL(segmentEndM.size() + 1, subroute.m_polyline.GetSize(), ());

  std::vector<df::SubrouteStyle> styles;
  for (size_t i = 0; i < segmentEndM.size(); ++i)
  {
    df::SubrouteStyle style(ColorOf(ClassAt(bands, segmentEndM[i])), df::kRouteOutlineColor);
    if (!styles.empty() && styles.back() == style)
    {
      styles.back().m_endIndex = i + 1;
      continue;
    }
    style.m_startIndex = i;
    style.m_endIndex = i + 1;
    styles.push_back(std::move(style));
  }

  subroute.m_style = std::move(styles);
  subroute.m_styleType = df::SubrouteStyleType::Multiple;
  return true;
}
}  // namespace volt
