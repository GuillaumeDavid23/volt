#include "testing/testing.hpp"

#include "map/destination_street.hpp"
#include "map/map_context_tracker.hpp"
#include "map/traffic_event_mark.hpp"
#include "map/volt_charger_mark.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"

#include "platform/platform.hpp"

#include "coding/reader.hpp"

#include <algorithm>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace map_context_tests
{
double constexpr kKmPH = 1.0 / 3.6;

// One fix per second. Returns how many times the context changed.
size_t Drive(MapContextTracker & tracker, double & timeSec, double speedKmPH, bool isMotorway, double distanceToEndM,
             size_t seconds, double speedLimitKmPH = 0.0)
{
  size_t changes = 0;
  for (size_t i = 0; i < seconds; ++i)
  {
    auto const before = tracker.GetContext();
    tracker.Update({timeSec, speedKmPH * kKmPH, isMotorway, speedLimitKmPH, distanceToEndM});
    changes += before == tracker.GetContext() ? 0 : 1;
    timeSec += 1.0;
  }
  return changes;
}

UNIT_TEST(MapContextTracker_FastRoad)
{
  MapContextTracker tracker;
  double timeSec = 100.0;
  Drive(tracker, timeSec, 50.0, false, 50000.0, 30);
  TEST(tracker.GetContext().m_isNavigating, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::City, ());
  TEST_EQUAL(Drive(tracker, timeSec, 80.0, false, 50000.0, 30), 1, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::Country, ());

  // Overtaking.
  TEST_EQUAL(Drive(tracker, timeSec, 90.0, false, 50000.0, 5), 0, ());
  TEST_EQUAL(Drive(tracker, timeSec, 80.0, false, 50000.0, 30), 0, ());
  TEST_EQUAL(Drive(tracker, timeSec, 90.0, false, 50000.0, 30), 1, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::Fast, ());
  // The limit is 80 km/h on most of the French roads: the context must not blink around it.
  TEST_EQUAL(Drive(tracker, timeSec, 78.0, false, 50000.0, 60), 0, ());
  TEST_EQUAL(Drive(tracker, timeSec, 55.0, false, 50000.0, 30), 1, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::Country, ());

  // A traffic jam on a motorway.
  TEST_EQUAL(Drive(tracker, timeSec, 110.0, true, 50000.0, 30), 1, ());
  TEST_EQUAL(Drive(tracker, timeSec, 10.0, true, 50000.0, 300), 0, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::Fast, ());
}

UNIT_TEST(MapContextTracker_CityAndCountry)
{
  // The limit of the map wins over the speed.
  MapContextTracker tracker;
  double timeSec = 0.0;
  TEST_EQUAL(Drive(tracker, timeSec, 30.0, false, 50000.0, 30, 80.0), 2, ("Navigation, then the country"));
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::Country, ());
  TEST_EQUAL(Drive(tracker, timeSec, 0.0, false, 50000.0, 120, 80.0), 0, ("A stop in the country"));
  TEST_EQUAL(Drive(tracker, timeSec, 55.0, false, 50000.0, 30, 50.0), 1, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::City, ());

  // Without a limit, a stop at a crossroads is not a town.
  Drive(tracker, timeSec, 80.0, false, 50000.0, 30);
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::Country, ());
  TEST_EQUAL(Drive(tracker, timeSec, 0.0, false, 50000.0, 20), 0, ());
  TEST_EQUAL(Drive(tracker, timeSec, 80.0, false, 50000.0, 20), 0, ());
  TEST_EQUAL(Drive(tracker, timeSec, 40.0, false, 50000.0, 30), 1, ());
  TEST_EQUAL(tracker.GetContext().m_road, df::RoadContext::City, ());
}

UNIT_TEST(MapContextTracker_Destination)
{
  MapContextTracker tracker;
  tracker.SetEnergy(df::VehicleEnergy::Electric);
  double timeSec = 0.0;
  Drive(tracker, timeSec, 40.0, false, 900.0, 5);
  TEST(!tracker.GetContext().m_isNearDestination, ());
  TEST_EQUAL(Drive(tracker, timeSec, 40.0, false, 790.0, 5), 1, ());
  TEST(tracker.GetContext().m_isNearDestination, ());
  TEST_EQUAL(Drive(tracker, timeSec, 40.0, false, 1200.0, 5), 0, ("Around the block"));
  TEST_EQUAL(Drive(tracker, timeSec, 40.0, false, 1600.0, 5), 1, ());

  tracker.SetHouseNumbers(std::make_shared<std::vector<FeatureID> const>(1));
  tracker.StopNavigation();
  TEST_EQUAL(tracker.GetContext(), (df::MapContext{.m_energy = df::VehicleEnergy::Electric}), ());
}

UNIT_TEST(DestinationStreet_Address)
{
  using destination_street::GetStreetOfAddress;
  TEST_EQUAL(GetStreetOfAddress("12 Rue des Jacobins"), "Rue des Jacobins", ());
  TEST_EQUAL(GetStreetOfAddress("12 bis Rue des Jacobins, 80000 Amiens"), "Rue des Jacobins", ());
  TEST_EQUAL(GetStreetOfAddress("12B Rue des Jacobins"), "Rue des Jacobins", ());
  TEST_EQUAL(GetStreetOfAddress("4-6 Rue des Jacobins"), "Rue des Jacobins", ());
  TEST_EQUAL(GetStreetOfAddress("Mairie, 1 Place de l’Hôtel de Ville"), "Place de l’Hôtel de Ville", ());
  TEST_EQUAL(GetStreetOfAddress("Rue Neuve 12, Bruxelles"), "Rue Neuve", ());
  TEST_EQUAL(GetStreetOfAddress("Friterie\nRue Neuve 12"), "Rue Neuve", ());

  TEST_EQUAL(GetStreetOfAddress(""), "", ());
  TEST_EQUAL(GetStreetOfAddress("12"), "", ());
  TEST_EQUAL(GetStreetOfAddress("80000 Amiens"), "", ());
  TEST_EQUAL(GetStreetOfAddress("Rue des Jacobins, Amiens"), "", ());
}

UNIT_TEST(TrafficEvent_Zoom)
{
  using Kind = TrafficEvent::Kind;
  using State = TrafficEvent::State;
  TrafficEvent const closure{.m_kind = Kind::Closure, .m_state = State::Confirmed};
  auto const zoom = [](TrafficEvent event) { return GetTrafficEventMinZoom(event); };
  TEST_LESS(zoom(closure), zoom({.m_kind = Kind::Roadworks, .m_state = State::Confirmed}), ());
  TEST_LESS(zoom(closure), zoom({.m_kind = Kind::Closure, .m_state = State::Unconfirmed}), ());
  TEST_LESS(zoom({.m_kind = Kind::Closure, .m_state = State::Unconfirmed}),
            zoom({.m_kind = Kind::Closure, .m_state = State::Planned}), ());
  TEST_LESS(zoom({.m_kind = Kind::Closure, .m_state = State::Confirmed, .m_isOnRoute = true}), zoom(closure), ());
}

UNIT_TEST(TrafficEvent_SymbolsAreDrawn)
{
  for (uint8_t kind = 0; kind < static_cast<uint8_t>(TrafficEvent::Kind::Count); ++kind)
  {
    for (uint8_t state = 0; state < static_cast<uint8_t>(TrafficEvent::State::Count); ++state)
    {
      auto const symbol =
          GetTrafficEventSymbol(static_cast<TrafficEvent::Kind>(kind), static_cast<TrafficEvent::State>(state));
      std::string skin;
      ReaderPtr<Reader>(GetPlatform().GetReader("symbols/xxhdpi/light/symbols.xml")).ReadAsString(skin);
      TEST_NOT_EQUAL(skin.find("\"" + symbol + "\""), std::string::npos, (symbol));
    }
  }
}
UNIT_TEST(VoltCharger_Symbol)
{
  TEST_EQUAL(GetVoltChargerSymbol({.m_powerKw = 150}), "volt-charger-fast", ());
  TEST_EQUAL(GetVoltChargerSymbol({.m_powerKw = 50}), "volt-charger-fast", ());
  TEST_EQUAL(GetVoltChargerSymbol({.m_powerKw = 22}), "volt-charger-medium", ());
  TEST_EQUAL(GetVoltChargerSymbol({.m_powerKw = 3.4}), "volt-charger-slow", ());
  TEST_EQUAL(GetVoltChargerSymbol({.m_powerKw = 0}), "volt-charger-unknown", ());
  TEST_EQUAL(GetVoltChargerSymbol({.m_powerKw = 3.4, .m_toConfirm = true}), "volt-charger-slow-doubt", ());
}

UNIT_TEST(VoltCharger_Zoom)
{
  auto const zoom = [](VoltCharger const & charger) { return GetVoltChargerMinZoom(charger); };
  TEST_LESS(zoom({.m_powerKw = 50}), zoom({.m_powerKw = 22}), ());
  TEST_LESS(zoom({.m_powerKw = 22}), zoom({.m_powerKw = 7}), ());
  TEST_EQUAL(zoom({.m_powerKw = 7}), zoom({.m_powerKw = 0}), ());
  // The map of OpenStreetMap showed every car charger from zoom 14.
  TEST_LESS_OR_EQUAL(zoom({.m_powerKw = 7}), 14, ());
  TEST_LESS(zoom({.m_powerKw = 50}), zoom({.m_powerKw = 50, .m_toConfirm = true}), ());
}

UNIT_TEST(VoltCharger_SymbolsAreDrawn)
{
  std::string skin;
  ReaderPtr<Reader>(GetPlatform().GetReader("symbols/xxhdpi/light/symbols.xml")).ReadAsString(skin);
  for (double const kw : {0.0, 3.0, 22.0, 50.0})
  {
    for (bool const toConfirm : {false, true})
    {
      auto const symbol = GetVoltChargerSymbol({.m_powerKw = kw, .m_toConfirm = toConfirm});
      TEST_NOT_EQUAL(skin.find("\"" + symbol + "\""), std::string::npos, (symbol));
    }
  }
}

UNIT_TEST(VoltCharger_MarkGoesThroughTheDisplacement)
{
  // In UserMarkLayer, the POI symbol of a charger was never shown: 48 210 chargers sent, none on the map.
  VoltChargerMark const mark({0.0, 0.0});
  TEST(mark.SymbolIsPOI(), ());
  TEST(std::ranges::find(df::kOverlayTreeLayers, mark.GetDepthLayer()) != df::kOverlayTreeLayers.end(), ());
}

UNIT_TEST(MapContext_AppChargersHideThoseOfTheMap)
{
  classificator::Load();
  auto const & c = classif();
  uint32_t const car = c.GetTypeByPath({"amenity", "charging_station", "motorcar"});
  uint32_t const unsaid = c.GetTypeByPath({"amenity", "charging_station"});
  uint32_t const bicycle = c.GetTypeByPath({"amenity", "charging_station", "bicycle"});
  uint32_t const fuel = c.GetTypeByPath({"amenity", "fuel"});

  df::MapContext const app{.m_appDrawsChargers = true};
  TEST(df::IsLabelHidden(app, car), ());
  TEST(df::IsLabelHidden(app, unsaid), ());
  TEST(!df::IsLabelHidden(app, bicycle), ());
  TEST(!df::IsLabelHidden(app, fuel), ());
  TEST(!df::IsLabelHidden({}, car), ());
  TEST(!df::IsLabelHidden({}, unsaid), ());
}

UNIT_TEST(MapContextTracker_KeepsTheAppChargersAfterATrip)
{
  MapContextTracker tracker;
  tracker.SetAppDrawsChargers(true);
  double timeSec = 0.0;
  Drive(tracker, timeSec, 50.0, false /* isMotorway */, 5000.0, 10);
  tracker.StopNavigation();
  TEST(tracker.GetContext().m_appDrawsChargers, ());
  TEST(!tracker.GetContext().m_isNavigating, ());
}
}  // namespace map_context_tests
