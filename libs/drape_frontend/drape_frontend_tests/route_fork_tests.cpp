#include "testing/testing.hpp"

#include "drape_frontend/route_fork.hpp"
#include "drape_frontend/route_renderer.hpp"

#include "geometry/any_rect2d.hpp"
#include "geometry/screenbase.hpp"

#include <algorithm>
#include <vector>

namespace route_fork_tests
{
using df::EndPoint;
using df::LineSegment;
using df::StartPoint;

// To the east, the fork is at 0.01.
std::vector<m2::PointD> const kPath = {{0.0, 0.0}, {0.01, 0.0}, {0.012, 0.0001}, {0.03, 0.0001}};

df::RouteFork MakeFork(bool toLeft)
{
  return {{0.01, 0.0} /* position */, 0.01 /* distance */, 0.0028 /* returnLength */, toLeft};
}

// The car is far before the fork.
df::ForkFading const kFullShift = df::GetForkFading(true, 0.0, 17.0);

std::vector<LineSegment> MakeSegments(std::vector<m2::PointD> const & path)
{
  std::vector<LineSegment> segments;
  df::ConstructLineSegments(path, {}, segments);
  return segments;
}

float Length(LineSegment const & s)
{
  return glsl::length(s.m_points[EndPoint] - s.m_points[StartPoint]);
}

UNIT_TEST(RouteFork_StepToTheSideOfTheExit)
{
  for (bool const toLeft : {true, false})
  {
    auto segments = MakeSegments(kPath);
    auto const plain = df::ApplyForks({MakeFork(toLeft)}, 0.0, segments);
    // Before, the step, after, the end of the return and the rest.
    TEST_EQUAL(segments.size(), 5, ());
    TEST_EQUAL(plain.size(), segments.size(), ());

    TEST_EQUAL(glsl::length(segments[0].m_shift[StartPoint]), 0.0f, ());
    TEST_EQUAL(segments[0].m_forkDistance, 0.01f, ("The whole step fades at once"));
    TEST(segments[1].m_isStep, ());
    TEST_EQUAL(Length(segments[1]), 0.0f, ("The length of the route does not change"));
    float const side = segments[1].m_shift[EndPoint].y;
    TEST(toLeft ? side > 1.0f : side < -1.0f, (side));

    for (size_t i = 1; i < segments.size(); ++i)
    {
      TEST_ALMOST_EQUAL_ABS(glsl::length(segments[i].m_shift[StartPoint] - segments[i - 1].m_shift[EndPoint]), 0.0f,
                            1.0E-5f, ("The route has no gap", i));
      TEST_EQUAL(glsl::length(segments[i].m_points[StartPoint] - segments[i - 1].m_points[EndPoint]), 0.0f, (i));
      TEST(segments[i].m_shift[StartPoint] == segments[i].m_shift[EndPoint] || segments[i].m_forkDistance == 0.01f,
           (i));
    }
    TEST_LESS(glsl::length(segments[2].m_shift[EndPoint]), glsl::length(segments[2].m_shift[StartPoint]), ());
    TEST_EQUAL(glsl::length(segments[3].m_shift[EndPoint]), 0.0f, ("Back on the axis"));
    TEST_EQUAL(glsl::length(segments[4].m_shift[EndPoint]), 0.0f, ());
  }
}

UNIT_TEST(RouteFork_PlainRouteIgnoresTheStep)
{
  auto segments = MakeSegments(kPath);
  auto const plain = df::ApplyForks({MakeFork(true)}, 0.0, segments);

  auto expected = MakeSegments(kPath);
  for (size_t i = 1; i < expected.size(); ++i)
    df::UpdateNormals(&expected[i], &expected[i - 1], nullptr);

  for (bool const isLeft : {true, false})
  {
    for (auto const type : {df::StartNormal, df::EndNormal})
      TEST(df::GetNormal(plain[0], isLeft, type) == df::GetNormal(expected[0], isLeft, type), ());
    TEST(df::GetNormal(plain[2], isLeft, df::StartNormal) == df::GetNormal(expected[1], isLeft, df::StartNormal), ());
  }
}

UNIT_TEST(RouteFork_NothingToShift)
{
  auto segments = MakeSegments(kPath);
  TEST(df::ApplyForks({}, 0.0, segments).empty(), ());
  auto fork = MakeFork(true);
  fork.m_distance = 0.02;
  TEST(df::ApplyForks({fork}, 0.0, segments).empty(), ("Another passage at the same point"));
  TEST_EQUAL(segments.size(), 3, ());

  segments = MakeSegments({{0.02, 0.0001}, {0.03, 0.0001}});
  TEST(df::ApplyForks({MakeFork(true)}, 0.02, segments).empty(), ("The fork is far behind"));
  TEST_EQUAL(segments.size(), 1, ());
}

UNIT_TEST(RouteFork_PieceThatStartsAfterTheFork)
{
  auto segments = MakeSegments({{0.011, 0.0}, {0.03, 0.0}});
  TEST(!df::ApplyForks({MakeFork(true)}, 0.011, segments).empty(), ());
  TEST_EQUAL(segments.size(), 2, ());
  TEST(!segments[0].m_isStep, ());
  TEST_ALMOST_EQUAL_ABS(static_cast<double>(segments[0].m_shift[StartPoint].y),
                        df::GetForkSide({MakeFork(true)}, 0.011, kFullShift), 1.0E-3, ());
}

UNIT_TEST(RouteFork_Side)
{
  std::vector<df::RouteFork> const forks = {MakeFork(true)};
  TEST_EQUAL(df::GetForkSide(forks, 0.009, kFullShift), 0.0, ());
  TEST_GREATER(df::GetForkSide(forks, 0.0101, kFullShift), df::GetForkSide(forks, 0.012, kFullShift), ());
  TEST_GREATER(df::GetForkSide(forks, 0.012, kFullShift), 0.0, ());
  TEST_EQUAL(df::GetForkSide(forks, 0.013, kFullShift), 0.0, ());
  TEST_LESS(df::GetForkSide({MakeFork(false)}, 0.0101, kFullShift), 0.0, ());
  TEST_EQUAL(df::GetForkSide(forks, 0.0101, {}), 0.0, ());
}

UNIT_TEST(RouteFork_OnlyInGuidanceBeforeTheFork)
{
  double constexpr kCar = 1.0;
  double constexpr kAhead = 1.01;
  TEST_EQUAL(df::GetForkFading(false, kCar, 17.0).GetStrength(kAhead), 0.0f, ("Preparation of the trip"));
  TEST_EQUAL(df::GetForkFading(true, kCar, 13.0).GetStrength(kAhead), 0.0f, ("Whole trip"));

  auto const fading = df::GetForkFading(true, kCar, 17.0);
  TEST_EQUAL(fading.GetStrength(kAhead), 1.0f, ());
  TEST_EQUAL(fading.GetStrength(kCar), 0.0f, ("The route is straight when the car is at the fork"));
  float const near = fading.GetStrength(kCar + 0.0004);
  TEST(near > 0.0f && near < 1.0f, (near));
}

UNIT_TEST(RouteFork_ArrowRectsFollowTheShift)
{
  ScreenBase screen;
  screen.OnSize(0, 0, 1000, 1000);
  screen.SetFromRect(m2::AnyRectD(m2::RectD(0.005, -0.005, 0.015, 0.005)));

  df::ArrowBorders arrow;
  arrow.m_startDistance = 0.0095;
  arrow.m_endDistance = 0.0105;
  auto const topY = [&](df::ForkFading const & fading)
  {
    double res = 1000.0;
    for (auto const & rect : df::GetArrowPixelRects(m2::PolylineD({{0.0, 0.0}, {0.01, 0.0}, {0.02, 0.0}}), {arrow},
                                                    10.0f /* halfWidth */, screen, {MakeFork(true)}, fading))
      res = std::min(res, static_cast<double>(rect.minY()));
    return res;
  };
  TEST_ALMOST_EQUAL_ABS(topY({}), 490.0, 1.0, ());
  TEST_LESS(topY(df::GetForkFading(true, 0.0, 17.0)), 475.0, ("The arrow is higher on the screen"));
}
}  // namespace route_fork_tests
