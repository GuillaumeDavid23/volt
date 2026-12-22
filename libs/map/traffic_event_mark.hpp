#pragma once

#include "map/user_mark.hpp"

#include <cstdint>
#include <string>

// Volt: a road event of an official source (Bison Futé, DIR). The platform code downloads, checks and dates the events;
// the engine only draws them.
struct TrafficEvent
{
  // Keep these values in sync with TrafficEventMark.java.
  enum class Kind : uint8_t
  {
    Closure,
    Accident,
    Congestion,
    Roadworks,
    Lanes,
    Hazard,
    Count
  };

  enum class State : uint8_t
  {
    Confirmed,    // Active now, from a fresh source.
    Unconfirmed,  // The source itself is not certain.
    Planned,      // Announced for later.
    Outdated,     // The source has not confirmed it for too long.
    Count
  };

  bool operator==(TrafficEvent const &) const = default;

  m2::PointD m_position;
  Kind m_kind = Kind::Hazard;
  State m_state = State::Outdated;
  // Near the current route.
  bool m_isOnRoute = false;
  // Already localized. The licence of the data requires its producer and its time, which are in the subtitle.
  std::string m_title;
  std::string m_subtitle;
};

class TrafficEventMark : public UserMark
{
public:
  explicit TrafficEventMark(m2::PointD const & ptOrg);

  void SetEvent(TrafficEvent && event);
  TrafficEvent const & GetEvent() const { return m_event; }

  drape_ptr<SymbolNameZoomInfo> GetSymbolNames() const override;
  bool SymbolIsPOI() const override { return true; }
  df::DepthLayer GetDepthLayer() const override { return df::DepthLayer::RoutingBottomMarkLayer; }
  df::SpecialDisplacement GetDisplacement() const override { return df::SpecialDisplacement::SpecialModeUserMark; }
  uint16_t GetPriority() const override;
  int GetMinZoom() const override;
  bool IsAvailableForSearch() const override { return false; }

private:
  TrafficEvent m_event;
};

std::string GetTrafficEventSymbol(TrafficEvent::Kind kind, TrafficEvent::State state);
// The less an event matters to the driver, the closer the map must be to show it.
int GetTrafficEventMinZoom(TrafficEvent const & event);
