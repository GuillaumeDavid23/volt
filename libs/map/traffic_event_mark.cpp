#include "map/traffic_event_mark.hpp"

#include "base/assert.hpp"

#include <utility>

namespace
{
std::string_view GetKindName(TrafficEvent::Kind kind)
{
  switch (kind)
  {
    using enum TrafficEvent::Kind;
  case Closure: return "closure";
  case Accident: return "accident";
  case Congestion: return "congestion";
  case Roadworks: return "roadworks";
  case Lanes: return "lanes";
  case Hazard: return "hazard";
  case Count: break;
  }
  UNREACHABLE();
}
}  // namespace

std::string GetTrafficEventSymbol(TrafficEvent::Kind kind, TrafficEvent::State state)
{
  std::string symbol = "volt-traffic-";
  symbol += GetKindName(kind);
  switch (state)
  {
    using enum TrafficEvent::State;
  case Confirmed: return symbol;
  case Unconfirmed: return symbol + "-unconfirmed";
  case Planned: return symbol + "-planned";
  case Outdated: return symbol + "-outdated";
  case Count: break;
  }
  UNREACHABLE();
}

int GetTrafficEventMinZoom(TrafficEvent const & event)
{
  bool const isBlocking = event.m_kind == TrafficEvent::Kind::Closure || event.m_kind == TrafficEvent::Kind::Accident;
  int zoom = isBlocking ? 9 : (event.m_kind == TrafficEvent::Kind::Congestion ? 10 : 12);
  if (event.m_state == TrafficEvent::State::Unconfirmed)
    zoom += 1;
  else if (event.m_state != TrafficEvent::State::Confirmed)
    zoom += 2;
  return event.m_isOnRoute ? zoom - 3 : zoom;
}

TrafficEventMark::TrafficEventMark(m2::PointD const & ptOrg) : UserMark(ptOrg, Type::TRAFFIC_EVENT) {}

void TrafficEventMark::SetEvent(TrafficEvent && event)
{
  SetDirty();
  m_event = std::move(event);
  m_ptOrg = m_event.m_position;
}

drape_ptr<df::UserPointMark::SymbolNameZoomInfo> TrafficEventMark::GetSymbolNames() const
{
  auto symbol = make_unique_dp<SymbolNameZoomInfo>();
  symbol->emplace(1 /* zoomLevel */, GetTrafficEventSymbol(m_event.m_kind, m_event.m_state));
  return symbol;
}

uint16_t TrafficEventMark::GetPriority() const
{
  // When two marks overlap, only the first one of this order stays.
  if (m_event.m_state != TrafficEvent::State::Confirmed)
    return static_cast<uint16_t>(Priority::TrafficOther);
  return static_cast<uint16_t>(m_event.m_kind == TrafficEvent::Kind::Closure ? Priority::TrafficClosure
                                                                             : Priority::TrafficConfirmed);
}

int TrafficEventMark::GetMinZoom() const
{
  return GetTrafficEventMinZoom(m_event);
}
