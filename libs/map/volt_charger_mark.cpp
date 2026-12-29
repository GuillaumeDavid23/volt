#include "map/volt_charger_mark.hpp"

#include <utility>

namespace
{
double constexpr kFastKw = 50.0;
double constexpr kMediumKw = 22.0;
}  // namespace

std::string GetVoltChargerSymbol(VoltCharger const & charger)
{
  std::string symbol = "volt-charger-";
  if (charger.m_powerKw <= 0)
    symbol += "unknown";
  else if (charger.m_powerKw >= kFastKw)
    symbol += "fast";
  else if (charger.m_powerKw >= kMediumKw)
    symbol += "medium";
  else
    symbol += "slow";
  return charger.m_toConfirm ? symbol + "-doubt" : symbol;
}

int GetVoltChargerMinZoom(VoltCharger const & charger)
{
  // The map of OpenStreetMap showed every car charger from zoom 14.
  int const zoom = charger.m_powerKw >= kFastKw ? 12 : (charger.m_powerKw >= kMediumKw ? 13 : 14);
  return charger.m_toConfirm ? zoom + 1 : zoom;
}

VoltChargerMark::VoltChargerMark(m2::PointD const & ptOrg) : UserMark(ptOrg, Type::VOLT_CHARGER) {}

void VoltChargerMark::SetCharger(VoltCharger && charger)
{
  SetDirty();
  m_charger = std::move(charger);
  m_ptOrg = m_charger.m_position;
}

drape_ptr<df::UserPointMark::SymbolNameZoomInfo> VoltChargerMark::GetSymbolNames() const
{
  auto symbol = make_unique_dp<SymbolNameZoomInfo>();
  symbol->emplace(1 /* zoomLevel */, GetVoltChargerSymbol(m_charger));
  return symbol;
}

int VoltChargerMark::GetMinZoom() const
{
  return GetVoltChargerMinZoom(m_charger);
}
