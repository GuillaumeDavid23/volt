#include "routing/volt_junction_view.hpp"

#include "geometry/angles.hpp"
#include "geometry/mercator.hpp"

#include "base/assert.hpp"
#include "base/math.hpp"

#include <algorithm>
#include <cmath>
#include <optional>

namespace routing::volt
{
namespace
{
using ftypes::HighwayClass;
using Edge = JunctionSource::Edge;
using Junction = JunctionSource::Junction;
using Road = JunctionSource::Road;

/// As far as the view opens (routing_session.cpp), so that the car always moves on a road of the map.
double constexpr kBackM = 420.0;
double constexpr kForwardM = 260.0;
double constexpr kSideRoadM = 220.0;
/// Other roads are looked for in this part of the route: the exit just before, the split just after.
double constexpr kOthersBackM = 380.0;
double constexpr kOthersForwardM = 180.0;
/// A road of a fork leaves ahead. Beyond that angle it is a crossroads, not a fork.
double constexpr kMaxForkAngleDeg = 55.0;
double constexpr kMaxFollowAngleDeg = 50.0;
/// Geometry used for a direction: long enough to skip the small kinks at the junction points.
double constexpr kHeadingM = 25.0;
size_t constexpr kMaxOthers = 6;
size_t constexpr kMaxFollowedEdges = 200;

bool IsSame(Junction const & a, Junction const & b)
{
  return a.GetPoint().EqualDxDy(b.GetPoint(), mercator::kPointEqualityEps);
}

/// Mercator to the frame of the fork.
class Frame
{
public:
  Frame(m2::PointD const & origin, m2::PointD const & from) : m_origin(origin)
  {
    double constexpr kDelta = 1.0E-3;
    m_metersPerUnit = mercator::DistanceOnEarth(origin, origin + m2::PointD(kDelta, 0.0)) / kDelta;
    m_ahead = (origin - from).Normalize();
  }

  m2::PointF ToLocal(m2::PointD const & pt) const
  {
    m2::PointD const v = (pt - m_origin) * m_metersPerUnit;
    return m2::PointF(static_cast<float>(v.x * m_ahead.y - v.y * m_ahead.x),
                      static_cast<float>(v.x * m_ahead.x + v.y * m_ahead.y));
  }

private:
  m2::PointD m_origin;
  m2::PointD m_ahead;
  double m_metersPerUnit;
};

/// Signed angle in degrees from |a| to |b|, positive to the right.
double AngleDeg(m2::PointD const & a, m2::PointD const & b)
{
  return math::RadToDeg(std::atan2(a.y * b.x - a.x * b.y, a.x * b.x + a.y * b.y));
}

/// The point |meters| further along |points|, or its last one when it is shorter.
m2::PointD PointAt(std::vector<m2::PointD> const & points, double meters)
{
  ASSERT(!points.empty(), ());
  for (size_t i = 1; i < points.size(); ++i)
  {
    double const d = mercator::DistanceOnEarth(points[i - 1], points[i]);
    if (d >= meters && d > 0.0)
      return points[i - 1] + (points[i] - points[i - 1]) * (meters / d);
    meters -= d;
  }
  return points.back();
}

/// Cuts |points| at |meters|.
void CutAt(std::vector<m2::PointD> & points, double meters)
{
  for (size_t i = 1; i < points.size(); ++i)
  {
    double const d = mercator::DistanceOnEarth(points[i - 1], points[i]);
    if (d >= meters && d > 0.0)
    {
      points[i] = points[i - 1] + (points[i] - points[i - 1]) * (meters / d);
      points.resize(i + 1);
      return;
    }
    meters -= d;
  }
}

std::vector<m2::PointD> RoutePart(std::vector<Junction> const & path, size_t index, bool forward, double meters)
{
  std::vector<m2::PointD> res{path[index].GetPoint()};
  double length = 0.0;
  for (size_t i = index; length < meters && (forward ? i + 1 < path.size() : i > 0);)
  {
    i = forward ? i + 1 : i - 1;
    length += mercator::DistanceOnEarth(res.back(), path[i].GetPoint());
    res.push_back(path[i].GetPoint());
  }
  CutAt(res, meters);
  return res;
}

bool IsRoadOfView(Road const & road)
{
  if (road.m_onRoundabout || road.m_class == HighwayClass::Undefined || road.m_class == HighwayClass::Transported)
    return false;
  return road.m_isLink || road.m_class <= HighwayClass::Secondary;
}

/// The road from |edge| on, always the straightest way, away from the route (|outgoing|) or back from it.
/// In both cases the first point is the one on the route.
std::vector<m2::PointD> Follow(Edge const & edge, bool outgoing, JunctionSource const & source)
{
  auto const nearEnd = [outgoing](Edge const & e) { return outgoing ? e.m_start : e.m_end; };
  auto const farEnd = [outgoing](Edge const & e) { return outgoing ? e.m_end : e.m_start; };

  std::vector<m2::PointD> res{nearEnd(edge).GetPoint(), farEnd(edge).GetPoint()};
  double length = mercator::DistanceOnEarth(res[0], res[1]);
  Edge current = edge;
  for (size_t n = 0; length < kSideRoadM && n < kMaxFollowedEdges; ++n)
  {
    auto const next = source.GetNext(current, outgoing);
    m2::PointD const direction = farEnd(current).GetPoint() - nearEnd(current).GetPoint();
    double best = kMaxFollowAngleDeg;
    std::optional<Edge> bestEdge;
    for (auto const & e : next)
    {
      if (IsSame(farEnd(e), nearEnd(current)))
        continue;
      // The same feature goes on: a split on the way does not make the road jump to the other branch.
      double const handicap = e.m_feature == current.m_feature ? 0.0 : 5.0;
      double const angle = std::abs(AngleDeg(direction, farEnd(e).GetPoint() - nearEnd(e).GetPoint())) + handicap;
      if (angle < best)
      {
        best = angle;
        bestEdge = e;
      }
    }
    if (!bestEdge)
      break;
    current = *bestEdge;
    length += mercator::DistanceOnEarth(res.back(), farEnd(current).GetPoint());
    res.push_back(farEnd(current).GetPoint());
  }
  CutAt(res, kSideRoadM);
  return res;
}

uint8_t KnownLanes(Road const & road)
{
  return road.m_lanesCount != 0 ? road.m_lanesCount : road.m_lanes;
}

void FillAttributes(Road const & from, JunctionRoad & to)
{
  to.m_isLink = from.m_isLink;
  to.m_lanes = KnownLanes(from);
  to.m_ref = from.m_ref;
  to.m_destinationRef = from.m_destinationRef;
  to.m_destination = from.m_destination;
}

std::optional<Edge> FindEdge(std::vector<Edge> const & edges, Junction const & from, Junction const & to)
{
  for (auto const & e : edges)
    if (IsSame(e.m_start, from) && IsSame(e.m_end, to))
      return e;
  return {};
}

/// How far back from |index| the route has |lanes| lanes without a change. A lane often opens just before an exit.
float LanesSince(std::vector<Junction> const & path, size_t index, uint8_t lanes, JunctionSource const & source)
{
  double res = 0.0;
  // The first point of the route is not an inner junction, but the road that arrives at the next one is known.
  for (size_t i = index; lanes != 0 && i > 0 && res < kBackM; --i)
  {
    auto const edge = FindEdge(source.GetIngoing(path[i]), path[i - 1], path[i]);
    if (!edge || KnownLanes(source.GetRoad(*edge)) != lanes)
      break;
    res += mercator::DistanceOnEarth(path[i - 1].GetPoint(), path[i].GetPoint());
  }
  return static_cast<float>(std::min(res, kBackM));
}
}  // namespace

std::string DebugPrint(ForkSide side)
{
  return side == ForkSide::Left ? "Left" : "Right";
}

std::shared_ptr<JunctionView> BuildJunctionView(std::vector<Junction> const & path, size_t index,
                                                JunctionSource const & source)
{
  if (index == 0 || index + 1 >= path.size() || IsSame(path[index - 1], path[index]) ||
      IsSame(path[index], path[index + 1]))
    return nullptr;

  // The road that arrives at the fork, and the one that the route takes.
  auto const inEdge = FindEdge(source.GetIngoing(path[index]), path[index - 1], path[index]);
  auto const outgoing = source.GetOutgoing(path[index]);
  auto const outEdge = FindEdge(outgoing, path[index], path[index + 1]);
  if (!inEdge || !outEdge)
    return nullptr;

  Road const in = source.GetRoad(*inEdge);
  Road const out = source.GetRoad(*outEdge);
  if (!IsRoadOfView(in) || !IsRoadOfView(out))
    return nullptr;
  // Motorways and trunk roads with their links, and the slip roads of a primary road.
  if (in.m_class != HighwayClass::Trunk && !(in.m_class == HighwayClass::Primary && !in.m_isLink && out.m_isLink))
    return nullptr;

  auto const back = RoutePart(path, index, false /* forward */, kBackM);
  auto const forward = RoutePart(path, index, true /* forward */, kForwardM);
  m2::PointD const origin = path[index].GetPoint();
  m2::PointD const from = PointAt(back, kHeadingM);
  if (origin.EqualDxDy(from, mercator::kPointEqualityEps))
    return nullptr;
  Frame const frame(origin, from);

  auto const angleOf = [&](std::vector<m2::PointD> const & points)
  { return AngleDeg(origin - from, PointAt(points, kHeadingM) - origin); };
  double const routeAngle = angleOf(forward);
  if (std::abs(routeAngle) > kMaxForkAngleDeg)
    return nullptr;

  auto view = std::make_shared<JunctionView>();
  std::optional<ForkSide> side;
  for (auto const & e : outgoing)
  {
    if (IsSame(e.m_end, path[index + 1]) || IsSame(e.m_end, path[index - 1]) || !IsRoadOfView(source.GetRoad(e)))
      continue;
    double const angle = angleOf(Follow(e, true /* outgoing */, source));
    if (std::abs(angle) > kMaxForkAngleDeg)
      continue;
    ForkSide const s = angle < routeAngle ? ForkSide::Right : ForkSide::Left;
    if (side && *side != s)
      return nullptr;  // The route goes between two roads: no clear side to show.
    side = s;
  }
  if (!side)
    return nullptr;
  view->m_side = *side;
  view->m_lanesBefore = in.m_lanesCount;
  view->m_lanesSinceM = LanesSince(path, index, KnownLanes(in), source);

  FillAttributes(out, view->m_route);
  for (size_t i = back.size(); i > 0; --i)
    view->m_route.m_points.push_back(frame.ToLocal(back[i - 1]));
  view->m_forkIndex = static_cast<uint32_t>(back.size() - 1);
  for (size_t i = 1; i < forward.size(); ++i)
    view->m_route.m_points.push_back(frame.ToLocal(forward[i]));

  // Every road that leaves or joins the route around the fork, from the first one met to the last one.
  size_t first = index;
  for (double d = 0.0; first > 1; --first)
  {
    d += mercator::DistanceOnEarth(path[first - 1].GetPoint(), path[first].GetPoint());
    if (d > kOthersBackM)
      break;
  }
  double ahead = 0.0;
  for (size_t i = first; i + 1 < path.size(); ++i)
  {
    if (i > index)
      ahead += mercator::DistanceOnEarth(path[i - 1].GetPoint(), path[i].GetPoint());
    if (ahead > kOthersForwardM)
      break;
    m2::PointD const routeIn = path[i].GetPoint() - path[i - 1].GetPoint();

    auto const add = [&](Edge const & e, bool isOutgoing)
    {
      Junction const & farEnd = isOutgoing ? e.m_end : e.m_start;
      if (IsSame(farEnd, path[i - 1]) || IsSame(farEnd, path[i + 1]) || view->m_others.size() == kMaxOthers)
        return;
      Road const road = source.GetRoad(e);
      if (!IsRoadOfView(road) ||
          std::abs(AngleDeg(routeIn, e.m_end.GetPoint() - e.m_start.GetPoint())) > kMaxForkAngleDeg)
        return;
      auto points = Follow(e, isOutgoing, source);
      if (!isOutgoing)
        std::reverse(points.begin(), points.end());
      JunctionRoad other;
      other.m_joins = !isOutgoing;
      FillAttributes(road, other);
      for (auto const & p : points)
        other.m_points.push_back(frame.ToLocal(p));
      view->m_others.push_back(std::move(other));
    };
    for (auto const & e : source.GetIngoing(path[i]))
      add(e, false /* isOutgoing */);
    for (auto const & e : source.GetOutgoing(path[i]))
      add(e, true /* isOutgoing */);
  }
  return view;
}
}  // namespace routing::volt
