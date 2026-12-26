#include "map/volt_route_forks.hpp"

#include "routing/turns.hpp"

#include "base/math.hpp"

#include <algorithm>
#include <cmath>

namespace volt
{
using routing::turns::CarDirection;

std::vector<df::RouteFork> GetRouteForks(std::vector<routing::RouteSegment> const & segments, m2::PointD const & start,
                                         double baseDistance)
{
  // A sharper turn is seen on the map.
  double constexpr kMaxAngleDeg = 35.0;
  // Mercator, about 200 and 60 meters in France.
  double constexpr kReturnLength = 0.0028;
  double constexpr kMinReturnLength = 0.0008;

  std::vector<df::RouteFork> forks;
  if (segments.empty())
    return forks;

  // The route is back on its axis at the next maneuver, a fork just before another maneuver is not marked.
  double nextManeuver = segments.back().GetDistFromBeginningMerc() - baseDistance;
  for (size_t i = segments.size() - 1; i-- > 0;)
  {
    auto const turn = segments[i].GetTurn().m_turn;
    if (turn == CarDirection::None || turn == CarDirection::GoStraight)
      continue;

    double const distance = segments[i].GetDistFromBeginningMerc() - baseDistance;
    double const returnLength = std::min(kReturnLength, nextManeuver - distance);
    nextManeuver = distance;

    bool const toLeft = turn == CarDirection::ExitHighwayToLeft || turn == CarDirection::TurnSlightLeft;
    if (!toLeft && turn != CarDirection::ExitHighwayToRight && turn != CarDirection::TurnSlightRight)
      continue;
    if (returnLength < kMinReturnLength)
      continue;

    auto const & point = segments[i].GetJunction().GetPoint();
    auto const before = point - (i == 0 ? start : segments[i - 1].GetJunction().GetPoint());
    auto const after = segments[i + 1].GetJunction().GetPoint() - point;
    double const angle = std::atan2(m2::CrossProduct(before, after), m2::DotProduct(before, after));
    if (std::fabs(math::RadToDeg(angle)) < kMaxAngleDeg)
      forks.push_back({point, distance, returnLength, toLeft});
  }
  std::reverse(forks.begin(), forks.end());
  return forks;
}
}  // namespace volt
