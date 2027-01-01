#pragma once

#include "map/user_mark.hpp"

#include <string>

// Volt: a charger of the app's own data (IRVE pack, OpenStreetMap chargers that IRVE does not know). The app chooses
// which ones are shown; the engine draws them in place of the chargers of the map (df::MapContext::m_appDrawsChargers).
struct VoltCharger
{
  bool operator==(VoltCharger const &) const = default;

  m2::PointD m_position;
  // Not positive when the source does not say it.
  double m_powerKw = 0.0;
  // A doubtful record, or a charger of one source only: drawn apart and said « à confirmer ».
  bool m_toConfirm = false;
  // Already localized, for the place page.
  std::string m_title;
  std::string m_subtitle;
};

class VoltChargerMark : public UserMark
{
public:
  explicit VoltChargerMark(m2::PointD const & ptOrg);

  void SetCharger(VoltCharger && charger);
  VoltCharger const & GetCharger() const { return m_charger; }

  drape_ptr<SymbolNameZoomInfo> GetSymbolNames() const override;
  bool SymbolIsPOI() const override { return true; }
  // A POI symbol shows only in a layer of the displacement, like the traffic events; not UserMarkLayer.
  df::DepthLayer GetDepthLayer() const override { return df::DepthLayer::RoutingBottomMarkLayer; }
  int GetMinZoom() const override;
  bool IsAvailableForSearch() const override { return false; }

private:
  VoltCharger m_charger;
};

// Fast (50 kW and more), medium (22 kW and more), slow, or unknown power; « -doubt » for one to confirm.
std::string GetVoltChargerSymbol(VoltCharger const & charger);
// The faster and the surer a charger, the farther away it shows.
int GetVoltChargerMinZoom(VoltCharger const & charger);
