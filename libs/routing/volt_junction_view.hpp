#pragma once

#include "geometry/point2d.hpp"
#include "geometry/point_with_altitude.hpp"

#include "indexer/feature_decl.hpp"
#include "indexer/ftypes_matcher.hpp"

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

/// VoltNav: the roads around a fork of a fast road, read from the map, for the junction view
/// (docs/volt/JUNCTION_VIEW.md). Nothing is guessed here: what the map does not say stays empty.
namespace routing::volt
{
/// Side of the route's road among the roads that leave the fork.
enum class ForkSide : int8_t
{
  Left = -1,
  Right = 1
};

std::string DebugPrint(ForkSide side);

/// A road of the view. Points are in meters, in the frame of the fork: origin at the fork, y along the road that
/// arrives there, x to the right. They follow the driving direction.
struct JunctionRoad
{
  std::vector<m2::PointF> m_points;
  /// True for a road that joins the route, false for a road that leaves it.
  bool m_joins = false;
  bool m_isLink = false;
  /// Number of lanes of its first stretch (the last one for a road that joins). 0 when the map does not tell.
  uint8_t m_lanes = 0;
  /// Number of the exit, for the road of the route only.
  std::string m_exit;
  std::string m_ref;
  std::string m_destinationRef;
  std::string m_destination;
};

struct JunctionView
{
  ForkSide m_side = ForkSide::Right;
  /// The route itself, before and after the fork. m_points[m_forkIndex] is the fork.
  JunctionRoad m_route;
  uint32_t m_forkIndex = 0;
  /// Lanes of the road just before the fork, 0 when the map does not tell.
  uint8_t m_lanesBefore = 0;
  /// How far before the fork the road already has its lanes, in meters, up to the start of the view. Further back the
  /// map gives another number, or none. 0 when it does not tell the lanes at the fork.
  float m_lanesSinceM = 0.0F;
  /// The other roads, in route order.
  std::vector<JunctionRoad> m_others;
};

using JunctionViewPtr = std::shared_ptr<JunctionView const>;

/// What BuildJunctionView needs from the road graph and from the features.
class JunctionSource
{
public:
  using Junction = geometry::PointWithAltitude;

  struct Edge
  {
    FeatureID m_feature;
    uint32_t m_segment = 0;
    bool m_forward = true;
    Junction m_start;
    Junction m_end;
  };

  struct Road
  {
    ftypes::HighwayClass m_class = ftypes::HighwayClass::Undefined;
    bool m_isLink = false;
    bool m_onRoundabout = false;
    /// Lanes with a painted arrow.
    uint8_t m_lanes = 0;
    /// Lanes in the direction of the edge as the map counts them, 0 when it does not.
    uint8_t m_lanesCount = 0;
    std::string m_ref;
    std::string m_destinationRef;
    std::string m_destination;
  };

  virtual ~JunctionSource() = default;
  /// Only for the inner junctions of the route: the graph of a route does not know the others.
  virtual std::vector<Edge> GetOutgoing(Junction const & junction) const = 0;
  virtual std::vector<Edge> GetIngoing(Junction const & junction) const = 0;
  /// The edges after (|outgoing|) or before |edge|, for any road.
  virtual std::vector<Edge> GetNext(Edge const & edge, bool outgoing) const = 0;
  virtual Road GetRoad(Edge const & edge) const = 0;
};

/// \param path is the points of the route.
/// \param index is the point of |path| where the maneuver is.
/// \returns the view, or nullptr when the maneuver is not a fork of a fast road with the route on one clear side.
std::shared_ptr<JunctionView> BuildJunctionView(std::vector<JunctionSource::Junction> const & path, size_t index,
                                                JunctionSource const & source);
}  // namespace routing::volt
