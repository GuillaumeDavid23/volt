#pragma once

#include "routing/segment.hpp"

#include "routing_common/num_mwm_id.hpp"

#include "geometry/rect2d.hpp"

#include <cstdint>
#include <functional>
#include <memory>
#include <optional>
#include <set>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

class DataSource;

// VoltNav: road closures to avoid. The app matches the certain, active and recent closures of the official
// traffic file on the map roads (android/libs/ev ClosureAvoidance, only matches of HIGH confidence) and writes
// the closed directed segments to volt_closures.tsv in the writable directory. The router reads the file at
// each request: past its validity, or with the setting off, nothing changes. See docs/volt/traffic/CLOSURES.md.
namespace routing::volt
{
std::string_view constexpr kClosuresFileName = "volt_closures.tsv";
std::string_view constexpr kClosuresFormat = "#volt-closures-1";
// Off: the router ignores the file (no rebuild of the app needed to turn the avoidance off).
std::string_view constexpr kAvoidClosuresSetting = "VoltAvoidClosures";
bool constexpr kAvoidClosuresByDefault = true;
// A closed segment costs as much as a segment inside a strict avoid area: the destination or a stop on a
// closed road stays reachable, any detour wins otherwise.
double constexpr kClosureFactor = 1.0E4;

struct ClosedSegment
{
  std::string m_eventId;
  std::string m_road;
  std::string m_mwmName;
  int64_t m_mwmVersion = 0;
  uint32_t m_featureId = 0;
  uint32_t m_segmentIdx = 0;
  bool m_forward = true;

  bool operator==(ClosedSegment const & rhs) const = default;
};

struct ClosuresFile
{
  int64_t m_producedS = 0;
  int64_t m_validUntilS = 0;
  std::vector<ClosedSegment> m_segments;
};

// Null on another format or a header without validity; skips malformed lines.
std::optional<ClosuresFile> ParseClosures(std::string_view text);
std::string FormatClosures(ClosuresFile const & file);
// The segments of the file in the writable directory, empty when missing, past its validity at |nowS|, or when
// the driver or a developer turned the avoidance off.
std::vector<ClosedSegment> LoadClosuresFile(int64_t nowS);
bool LoadAvoidClosuresFromSettings();

// The closed segments of the maps the router knows, with the version it routes on (a match done on another
// version of a map is dropped: its feature ids may name other roads).
class Closures
{
public:
  using MwmVersionFn = std::function<std::optional<int64_t>(NumMwmId mwmId)>;

  Closures() = default;
  Closures(std::vector<ClosedSegment> const & segments, NumMwmIds const & numMwmIds, MwmVersionFn const & version);

  bool IsEmpty() const { return m_segments.empty(); }
  size_t GetSize() const { return m_segments.size(); }
  bool IsClosed(Segment const & segment) const;
  // Ids of the closures the path runs on, sorted.
  std::set<std::string> ClosuresOn(std::vector<Segment> const & path) const;

private:
  struct Key
  {
    NumMwmId m_mwmId;
    uint32_t m_featureId;
    uint32_t m_segmentIdx;
    bool m_forward;
    bool operator==(Key const & rhs) const = default;
  };
  struct KeyHash
  {
    size_t operator()(Key const & k) const;
  };

  std::unordered_map<Key, std::string, KeyHash> m_segments;
};

// One car road crossing |rect|, as the app's traffic matcher reads it (one line of RoadPolyline in
// android/libs/ev): "mwm<TAB>version<TAB>featureId<TAB>ref<TAB>oneway<TAB>link<TAB>lat,lon;lat,lon;...".
void ForEachCarRoadLine(DataSource const & dataSource, m2::RectD const & rect,
                        std::function<void(std::string const &)> const & fn);
}  // namespace routing::volt
