#include "drape_frontend/route_fork.hpp"

#include <algorithm>
#include <cmath>

namespace df
{
namespace
{
// In half-widths of the route.
float constexpr kSide = 1.8f;
float constexpr kAlong = 0.5f;

// About 10 and 50 meters in France.
double constexpr kFadeStart = 0.00014;
double constexpr kFadeEnd = 0.0007;

double constexpr kMinZoom = 14.0;
double constexpr kFullZoom = 14.5;

LineSegment MakeSegment(glsl::vec2 const & p1, glsl::vec2 const & p2, glsl::vec2 const & tangent,
                        glsl::vec4 const & color)
{
  LineSegment segment(p1, p2);
  segment.m_tangent = tangent;
  segment.m_leftBaseNormal = glsl::vec2(-tangent.y, tangent.x);
  segment.m_rightBaseNormal = -segment.m_leftBaseNormal;
  segment.m_leftNormals[StartPoint] = segment.m_leftNormals[EndPoint] = segment.m_leftBaseNormal;
  segment.m_rightNormals[StartPoint] = segment.m_rightNormals[EndPoint] = segment.m_rightBaseNormal;
  segment.m_color = color;
  return segment;
}

double GetSide(RouteFork const & fork, double fromFork)
{
  if (fromFork < 0.0 || fromFork >= fork.m_returnLength)
    return 0.0;
  return (fork.m_toLeft ? kSide : -kSide) * (1.0 - fromFork / fork.m_returnLength);
}

// The normals that the segments have without the steps.
std::vector<LineSegment> GetPlainSegments(std::vector<LineSegment> const & segments)
{
  auto plain = segments;
  LineSegment * prev = nullptr;
  for (auto & segment : plain)
  {
    if (segment.m_isStep)
      continue;
    UpdateNormals(&segment, prev, nullptr);
    prev = &segment;
  }
  return plain;
}
}  // namespace

float ForkFading::GetStrength(double forkDistance) const
{
  return m_strength * std::clamp((static_cast<float>(forkDistance) - m_start) * m_factor, 0.0f, 1.0f);
}

ForkFading GetForkFading(bool isFollowing, double carDistance, double zoom)
{
  if (!isFollowing)
    return {};

  ForkFading fading;
  fading.m_strength = static_cast<float>(std::clamp((zoom - kMinZoom) / (kFullZoom - kMinZoom), 0.0, 1.0));
  fading.m_start = static_cast<float>(carDistance + kFadeStart);
  fading.m_factor = static_cast<float>(1.0 / (kFadeEnd - kFadeStart));
  return fading;
}

double GetForkSide(std::vector<RouteFork> const & forks, double distance, ForkFading const & fading)
{
  double side = 0.0;
  for (auto const & fork : forks)
  {
    if (fork.m_distance > distance)
      break;
    side = GetSide(fork, distance - fork.m_distance) * fading.GetStrength(fork.m_distance);
  }
  return side;
}

std::vector<LineSegment> ApplyForks(std::vector<RouteFork> const & forks, double pathStart,
                                    std::vector<LineSegment> & segments)
{
  if (forks.empty() || segments.empty())
    return {};

  // The path has no points closer than 1e-5, and its float distances drift from the ones of the forks.
  float constexpr kPointEps = 2.0e-5f;
  double constexpr kDistanceEps = 1.0e-3;

  auto fork = forks.end();  // The last passed one.
  double fromFork = 0.0;
  auto next = forks.begin();
  while (next != forks.end() && next->m_distance < pathStart - kPointEps)
  {
    fork = next++;
    fromFork = pathStart - fork->m_distance;
  }

  bool isShifted = false;
  std::vector<LineSegment> result;
  result.reserve(segments.size() + 2 * forks.size());
  auto const getShift = [&](glsl::vec2 const & leftNormal)
  { return static_cast<float>(fork == forks.end() ? 0.0 : GetSide(*fork, fromFork)) * leftNormal; };

  double distance = pathStart;
  for (size_t i = 0; i < segments.size(); ++i)
  {
    auto segment = segments[i];
    auto const start = segment.m_points[StartPoint];
    auto const reached = std::find_if(next, forks.end(), [&](RouteFork const & f)
    {
      return std::fabs(f.m_distance - distance) < kDistanceEps &&
             glsl::length(glsl::vec2(f.m_position.x, f.m_position.y) - start) < kPointEps;
    });

    if (reached != forks.end())
    {
      auto const shiftBefore = getShift(result.empty() ? segment.m_leftBaseNormal : result.back().m_leftBaseNormal);
      fork = reached;
      if (!result.empty())
        result.back().m_forkDistance = static_cast<float>(fork->m_distance);
      next = reached + 1;
      fromFork = 0.0;
      segment.m_shift[StartPoint] = getShift(segment.m_leftBaseNormal) + kAlong * segment.m_tangent;
      if (!result.empty())
      {
        auto & before = result.back();
        before.m_shift[EndPoint] = shiftBefore - kAlong * before.m_tangent;
        auto const step = segment.m_shift[StartPoint] - before.m_shift[EndPoint];
        auto stepSegment = MakeSegment(start, start, glsl::normalize(step), segment.m_color);
        stepSegment.m_isStep = true;
        stepSegment.m_forkDistance = static_cast<float>(fork->m_distance);
        stepSegment.m_shift[StartPoint] = before.m_shift[EndPoint];
        stepSegment.m_shift[EndPoint] = segment.m_shift[StartPoint];
        result.push_back(stepSegment);
      }
    }
    else
    {
      segment.m_shift[StartPoint] =
          result.empty() ? getShift(segment.m_leftBaseNormal) : result.back().m_shift[EndPoint];
    }

    double const length = glsl::length(segment.m_points[EndPoint] - start);
    distance += length;
    double const left = fork == forks.end() ? 0.0 : fork->m_returnLength - fromFork;
    fromFork += length;
    if (left > 0.0)
    {
      isShifted = true;
      segment.m_forkDistance = static_cast<float>(fork->m_distance);
      if (left < length)
      {
        // The route is back on its axis inside the segment.
        auto const middle = start + static_cast<float>(left) * segment.m_tangent;
        auto const rest = MakeSegment(middle, segment.m_points[EndPoint], segment.m_tangent, segment.m_color);
        segment.m_points[EndPoint] = middle;
        result.push_back(segment);
        result.push_back(rest);
        continue;
      }
      segment.m_shift[EndPoint] = getShift((i + 1 < segments.size() ? segments[i + 1] : segment).m_leftBaseNormal);
    }
    result.push_back(segment);
  }

  if (!isShifted)
    return {};

  segments = std::move(result);
  return GetPlainSegments(segments);
}
}  // namespace df
