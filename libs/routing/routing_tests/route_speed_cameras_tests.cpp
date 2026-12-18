#include "testing/testing.hpp"

#include "routing/route_speed_cameras.hpp"
#include "routing/routing_helpers.hpp"
#include "routing/routing_tests/tools.hpp"

#include "geometry/mercator.hpp"

#include <ctime>
#include <memory>
#include <vector>

namespace route_speed_cameras_tests
{
using namespace routing;

std::shared_ptr<Route> MakeRoute(std::vector<RouteSegment::SpeedCamera> cameras)
{
  std::vector<m2::PointD> const points = {{0, 0}, {0, 0}, {0.001, 0}, {0.02, 0}, {0.02, 0}};
  std::vector<RouteSegment> segments;
  RouteSegmentsFrom({Segment{}, {0, 0, 0, true}, {0, 0, 1, true}, Segment{}}, points, {}, {}, segments);
  FillSegmentInfo({0, 0, 0, 0}, segments);
  segments[2].SetSpeedCameraInfo(std::move(cameras));

  auto route = std::make_shared<Route>();
  route->SetGeometry(points.begin(), points.end());
  route->SetRouteSegments(std::move(segments));
  route->SetSubroutes(std::vector<Route::SubrouteAttrs>{
      {geometry::PointWithAltitude(points.front(), 0), geometry::PointWithAltitude(points.back(), 0), 0, 4}});
  return route;
}

// RouteSegment::GetSpeedLimit() asserts a real (positive) time.
time_t constexpr kNow = 1765843200;  // 16/12/2025

UNIT_TEST(RouteSpeedCameras_EmptyWithoutRouteOrCameras)
{
  TEST(GetRouteSpeedCameras(Route{}, kNow).empty(), ());
  TEST(GetRouteSpeedCameras(*MakeRoute({}), kNow).empty(), ());
}

UNIT_TEST(RouteSpeedCameras_InterpolatesAlongItsSegment)
{
  auto const route = MakeRoute({{0.25, 50}});
  auto const cameras = GetRouteSpeedCameras(*route, kNow);
  TEST_EQUAL(cameras.size(), 1, ());

  auto const & segments = route->GetRouteSegments();
  double const startM = segments[1].GetDistFromBeginningMeters();
  double const endM = segments[2].GetDistFromBeginningMeters();
  TEST_GREATER(endM, startM, ());
  TEST_ALMOST_EQUAL_ABS(cameras[0].m_distFromBeginM, startM + (endM - startM) * 0.25, 1e-6, ());

  m2::PointD const start = segments[1].GetJunction().GetPoint();
  m2::PointD const end = segments[2].GetJunction().GetPoint();
  auto const expected = mercator::ToLatLon(start + (end - start) * 0.25);
  TEST_ALMOST_EQUAL_ABS(cameras[0].m_latLon.m_lat, expected.m_lat, 1e-9, ());
  TEST_ALMOST_EQUAL_ABS(cameras[0].m_latLon.m_lon, expected.m_lon, 1e-9, ());
  TEST(!cameras[0].m_motorway, ());
  // The camera's own limit is not the road limit: without road data the limit stays unknown.
  TEST(!cameras[0].m_roadLimitKmH, ());
}
}  // namespace route_speed_cameras_tests
