#include "testing/testing.hpp"

#include "map/extrapolation/extrapolator.hpp"
#include "map/extrapolation/vehicle_motion.hpp"

#include "drape_frontend/animation_constants.hpp"
#include "drape_frontend/animation_system.hpp"
#include "drape_frontend/my_position_controller.hpp"

#include "routing/base/followed_polyline.hpp"

#include "geometry/mercator.hpp"
#include "geometry/parametrized_segment.hpp"

#include "base/math.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <functional>
#include <iomanip>
#include <limits>
#include <optional>
#include <random>
#include <sstream>
#include <string>
#include <vector>

namespace vehicle_motion_tests
{
using namespace extrapolation;

double constexpr kFrameSec = 1.0 / 60.0;
double constexpr kTickSec = Extrapolator::kExtrapolationPeriodMs / 1000.0;
// Latitude of the simulated roads.
double constexpr kLat = 50.0;

double GetMeter()
{
  return mercator::MetersToMercator(1.0) / std::cos(math::DegToRad(kLat));
}

m2::PointD GetOrigin()
{
  return mercator::FromLatLon(kLat, 2.0);
}

struct TruthPoint
{
  m2::PointD m_position = m2::PointD::Zero();  // Meters from GetOrigin(), x to the east and y to the north.
  double m_speed = 0.0;
  double m_bearing = 0.0;
};

// The way of a vehicle, one point per frame.
using Drive = std::vector<TruthPoint>;

// The speed changes from |m_startSpeed| with |m_acceleration|, the direction with |m_turnDegPerMeter|.
struct Leg
{
  double m_sec;
  double m_acceleration;
  double m_turnDegPerMeter;
};

Drive MakeDrive(double startSpeed, std::vector<Leg> const & legs)
{
  Drive drive;
  TruthPoint p;
  p.m_speed = startSpeed;
  p.m_bearing = 30.0;
  for (auto const & leg : legs)
  {
    for (int i = 0; i < std::lround(leg.m_sec / kFrameSec); ++i)
    {
      drive.push_back(p);
      double const step = p.m_speed * kFrameSec;
      double const angle = math::DegToRad(p.m_bearing);
      p.m_position += m2::PointD(std::sin(angle), std::cos(angle)) * step;
      p.m_bearing = std::fmod(p.m_bearing + leg.m_turnDegPerMeter * step + 360.0, 360.0);
      p.m_speed = std::max(0.0, p.m_speed + leg.m_acceleration * kFrameSec);
    }
  }
  return drive;
}

struct GpsModel
{
  double m_periodSec = 1.0;
  // Slowly changing error of the position.
  double m_noiseM = 1.0;
  double m_speedNoiseMps = 0.15;
  double m_bearingNoiseDeg = 1.0;
  // Delay between the measurement and the application, and its random part.
  double m_delaySec = 0.1;
  double m_delayJitterSec = 0.005;
  // Fixes measured in this interval are lost.
  double m_lostFromSec = -1.0;
  double m_lostToSec = -1.0;
};

struct Quality
{
  // Shares of the frames while the vehicle drives faster than 2 m/s: the shown vehicle stands or goes less than 30 % of
  // the real speed, goes more than 170 % of it, goes back.
  double m_frozen = 0.0;
  double m_rushed = 0.0;
  double m_backward = 0.0;
  // RMS of the difference between the shown and the real speeds, relative to the real one.
  double m_speedError = 0.0;
  double m_maxTurnDegPerSec = 0.0;
  // Way of the shown vehicle while the real one stands.
  double m_standingWayM = 0.0;
  double m_maxDistanceM = 0.0;
};

std::string DebugPrint(Quality const & q)
{
  std::ostringstream out;
  out << std::fixed << std::setprecision(1) << "frozen " << q.m_frozen * 100 << "% rushed " << q.m_rushed * 100
      << "% backward " << q.m_backward * 100 << "% speed error " << q.m_speedError * 100 << "% max turn "
      << q.m_maxTurnDegPerSec << " deg/s standing way " << q.m_standingWayM << " m max distance " << q.m_maxDistanceM
      << " m";
  return out.str();
}

// The way of a location from the receiver to the screen, before (|isLegacy|) and with the classes of
// vehicle_motion.hpp. The predicted positions are matched to the road as the route following does, and the arrow is
// animated with the real animation system.
Quality Simulate(Drive const & drive, GpsModel const & gps, bool isLegacy, bool hasRoute = true)
{
  using namespace df;
  std::mt19937 rng(7);
  std::normal_distribution<double> normal;
  std::uniform_real_distribution<double> uniform(0.0, 1.0);

  // A big epoch-like offset, as the timestamps are not in the clock of the application.
  double constexpr kEpoch = 1.7e9;
  double const meter = GetMeter();
  auto const origin = GetOrigin();

  struct Arrival
  {
    double m_sec;
    location::GpsInfo m_fix;
  };
  std::vector<Arrival> arrivals;
  auto noise = m2::PointD::Zero();
  for (double t = 0.0; t < drive.size() * kFrameSec; t += gps.m_periodSec)
  {
    // About 10 seconds of correlation.
    noise = noise * 0.9 + m2::PointD(normal(rng), normal(rng)) * (gps.m_noiseM * std::sqrt(1.0 - 0.9 * 0.9));
    if (t >= gps.m_lostFromSec && t < gps.m_lostToSec)
      continue;
    auto const & truth = drive[static_cast<size_t>(t / kFrameSec)];
    location::GpsInfo fix;
    fix.m_source = location::EGoogle;
    fix.m_timestamp = kEpoch + t;
    auto const latLon = mercator::ToLatLon(origin + (truth.m_position + noise) * meter);
    fix.m_latitude = latLon.m_lat;
    fix.m_longitude = latLon.m_lon;
    fix.m_horizontalAccuracy = 4.0;
    fix.m_speed = truth.m_speed == 0.0 ? 0.0 : std::max(0.0, truth.m_speed + gps.m_speedNoiseMps * normal(rng));
    fix.m_bearing = std::fmod(truth.m_bearing + gps.m_bearingNoiseDeg * normal(rng) + 360.0, 360.0);
    double const arrival = t + gps.m_delaySec + gps.m_delayJitterSec * uniform(rng);
    arrivals.push_back({arrivals.empty() ? arrival : std::max(arrival, arrivals.back().m_sec), fix});
  }

  Drive road;
  for (auto const & p : drive)
    if (road.empty() || road.back().m_position.Length(p.m_position) > 0.2)
      road.push_back(p);
  // Closest point of the road that is not behind the matched one, and the direction of the road there.
  size_t matched = 0;
  auto const match = [&](location::GpsInfo & info)
  {
    auto const p = (mercator::FromLatLon(info.GetLatLon()) - origin) / meter;
    // The real matcher looks at the route near the current position.
    double constexpr kLookAheadM = 100.0;
    double best = std::numeric_limits<double>::max();
    auto position = road[matched].m_position;
    double way = 0.0;
    for (size_t i = matched; i + 1 < road.size() && way < kLookAheadM; ++i)
    {
      m2::ParametrizedSegment<m2::PointD> const segment(road[i].m_position, road[i + 1].m_position);
      auto const candidate = segment.ClosestPointTo(p);
      if (double const d = candidate.SquaredLength(p); d < best)
      {
        best = d;
        position = candidate;
        matched = i;
      }
      way += road[i].m_position.Length(road[i + 1].m_position);
    }
    auto const latLon = mercator::ToLatLon(origin + position * meter);
    info.m_latitude = latLon.m_lat;
    info.m_longitude = latLon.m_lon;
    info.m_bearing = road[matched].m_bearing;
  };

  AnimationClock::time_point const clockStart{std::chrono::hours(1)};
  auto const toClock = [&](double sec)
  {
    return clockStart +
           std::chrono::duration_cast<AnimationClock::duration>(std::chrono::duration<double>(std::max(0.0, sec)));
  };

  AnimationSystem animations;
  std::optional<ArrowPose> pose;
  FixPredictor predictor;
  DisplaySmoother smoother;
  location::GpsInfo beforeLast, last;
  size_t nextArrival = 0;
  size_t run = 0;
  double nextTick = std::numeric_limits<double>::max();
  struct Message
  {
    double m_sec;
    location::GpsInfo m_info;
  };
  std::vector<Message> queue;

  Quality q;
  size_t moving = 0;
  std::optional<ArrowPose> previous;
  for (size_t frame = 0; frame < drive.size(); ++frame)
  {
    double const now = frame * kFrameSec;

    // The background and the GUI threads until this frame.
    while (true)
    {
      double const arrival = nextArrival < arrivals.size() ? arrivals[nextArrival].m_sec : 1e9;
      double const t = std::min(arrival, nextTick);
      if (t > now)
        break;
      if (arrival <= nextTick)
      {
        beforeLast = last;
        last = arrivals[nextArrival++].m_fix;
        predictor.OnFix(last, t);
        run = 0;
      }

      location::GpsInfo info;
      if (isLegacy)
      {
        auto const time = run * Extrapolator::kExtrapolationPeriodMs;
        if (time < Extrapolator::kMaxExtrapolationTimeMs)
          info = hasRoute && AreCoordsGoodForExtrapolation(beforeLast, last)
                   ? LinearExtrapolation(beforeLast, last, time)
                   : last;
      }
      else if (predictor.GetSecondsSinceFix(t) < Extrapolator::kMaxExtrapolationTimeMs / 1000.0)
      {
        info = predictor.Predict(t, hasRoute || last.m_speed >= 4.0);
      }

      // The GUI thread is busy sometimes.
      double const shownAt = t + 0.004 * uniform(rng) + (uniform(rng) < 0.05 ? 0.06 : 0.0);
      if (info.IsValid())
      {
        if (hasRoute)
          match(info);
        if (!isLegacy)
        {
          auto const shown = smoother.Update({mercator::FromLatLon(info.GetLatLon()), info.m_bearing}, info.m_speed,
                                             run == 0 /* isNewFix */, shownAt);
          auto const latLon = mercator::ToLatLon(shown.m_position);
          info.m_latitude = latLon.m_lat;
          info.m_longitude = latLon.m_lon;
          info.m_bearing = shown.m_bearing;
        }
        queue.push_back({shownAt, info});
      }
      ++run;
      // A delayed task starts 1-3 ms after its period.
      nextTick = t + kTickSec + 0.001 + 0.002 * uniform(rng);
    }

    // The render thread: a frame sends the received position to the camera, which starts to follow it in the next one.
    double constexpr kRequestSec = 0.003;
    double const requestedAt = now - kFrameSec + kRequestSec;
    while (!queue.empty() && queue.front().m_sec <= now - kFrameSec)
    {
      auto const info = queue.front().m_info;
      queue.erase(queue.begin());
      ArrowPose const target{mercator::FromLatLon(info.GetLatLon()), math::DegToRad(info.m_bearing)};
      if (!pose)
      {
        pose = target;
        continue;
      }
      // MyPositionController::AlmostCurrentPosition() and AlmostCurrentAzimut().
      double const delta = isLegacy ? 1e-5 : kArrowPositionEps;
      if (pose->m_position.EqualDxDy(target.m_position, delta) &&
          AlmostEqualAbs(pose->m_azimuth, target.m_azimuth, 1e-3))
        continue;
      double const duration = isLegacy ? kShortMoveTimeSec : kFollowMoveTimeSec;
      animations.HoldArrowPose(*pose);
      animations.AnimateArrowTo(target, toClock(requestedAt), duration, duration);
    }
    animations.Advance(toClock(now));
    if (auto const p = animations.GetArrowPose())
      pose = *p;

    if (pose && previous && now > 5.0)
    {
      auto const & truth = drive[frame];
      auto const step = (pose->m_position - previous->m_position) / meter;
      double const angle = math::DegToRad(truth.m_bearing);
      double const speed = m2::DotProduct(step, {std::sin(angle), std::cos(angle)}) / kFrameSec;
      q.m_maxDistanceM = std::max(q.m_maxDistanceM, ((pose->m_position - origin) / meter).Length(truth.m_position));
      double const turn = std::remainder(pose->m_azimuth - previous->m_azimuth, 2.0 * math::pi);
      q.m_maxTurnDegPerSec = std::max(q.m_maxTurnDegPerSec, math::RadToDeg(std::abs(turn)) / kFrameSec);
      if (truth.m_speed > 2.0)
      {
        ++moving;
        q.m_frozen += speed < 0.3 * truth.m_speed;
        q.m_rushed += speed > 1.7 * truth.m_speed;
        q.m_backward += speed < -0.05 * truth.m_speed;
        q.m_speedError += math::Pow2(speed / truth.m_speed - 1.0);
      }
      else if (truth.m_speed == 0.0)
      {
        q.m_standingWayM += step.Length();
      }
    }
    previous = pose;
  }

  if (moving > 0)
  {
    q.m_frozen /= moving;
    q.m_rushed /= moving;
    q.m_backward /= moving;
    q.m_speedError = std::sqrt(q.m_speedError / moving);
  }
  return q;
}

void Compare(std::string const & name, Drive const & drive, GpsModel const & gps,
             std::function<void(Quality const & before, Quality const & after)> const & check, bool hasRoute = true)
{
  auto const before = Simulate(drive, gps, true, hasRoute);
  auto const after = Simulate(drive, gps, false, hasRoute);
  LOG(LINFO, (name, "\n  before:", before, "\n  after: ", after));
  check(before, after);
}

UNIT_TEST(VehicleMotion_SteadyRoad)
{
  Compare("80 km/h, straight", MakeDrive(22.2, {{60.0, 0.0, 0.0}}), {},
          [](Quality const & before, Quality const & after)
  {
    TEST_LESS(after.m_speedError, 0.5 * before.m_speedError, (before, after));
    TEST_LESS(after.m_frozen, 0.001, (after));
    TEST_LESS(after.m_backward, 0.001, (after));
    // Half a second of driving at most, and no more delay than before.
    TEST_LESS(after.m_maxDistanceM, 11.1, (after));
    TEST_LESS(after.m_maxDistanceM, before.m_maxDistanceM + 0.5, (before, after));
  });
}

UNIT_TEST(VehicleMotion_SlowStreet)
{
  Compare("10 km/h, straight", MakeDrive(2.8, {{60.0, 0.0, 0.0}}), {}, [](Quality const & before, Quality const & after)
  {
    TEST_LESS(after.m_speedError, 0.5 * before.m_speedError, (before, after));
    TEST_LESS(after.m_frozen, 0.05, (after));
    TEST_LESS(after.m_backward, 0.001, (after));
  });
}

UNIT_TEST(VehicleMotion_BrakeStopStart)
{
  Drive const drive =
      MakeDrive(13.9, {{10.0, 0.0, 0.0}, {5.6, -2.5, 0.0}, {20.0, 0.0, 0.0}, {7.0, 2.0, 0.0}, {15.0, 0.0, 0.0}});
  Compare("50 km/h, brake, stop, start", drive, {}, [](Quality const & before, Quality const & after)
  {
    TEST_LESS(after.m_backward, 0.001, (after));
    TEST_LESS(after.m_frozen, 0.05, (after));
    TEST_LESS(after.m_standingWayM, 0.5, (before, after));
  });
}

UNIT_TEST(VehicleMotion_BendsAndRoundabout)
{
  // Bends of 80 m, then most of a roundabout of 15 m.
  Drive const drive = MakeDrive(13.9, {{8.0, 0.0, 0.0},
                                       {6.0, 0.0, 0.7},
                                       {6.0, 0.0, -0.7},
                                       {4.0, -1.8, 0.0},
                                       {9.0, 0.0, -3.8},
                                       {4.0, 1.8, 0.0},
                                       {8.0, 0.0, 0.0}});
  Compare("bends and roundabout", drive, {}, [](Quality const & before, Quality const & after)
  {
    TEST_LESS(after.m_speedError, before.m_speedError, (before, after));
    TEST_LESS(after.m_backward, 0.001, (after));
    TEST_LESS(after.m_maxTurnDegPerSec, before.m_maxTurnDegPerSec, (before, after));
  });
}

UNIT_TEST(VehicleMotion_NoRoute)
{
  Drive const drive = MakeDrive(13.9, {{20.0, 0.0, 0.0}, {6.0, 0.0, 0.7}, {6.0, 0.0, -0.7}, {20.0, 0.0, 0.0}});
  Compare("50 km/h without a route", drive, {}, [](Quality const & before, Quality const & after)
  {
    TEST_LESS(after.m_speedError, 0.2 * before.m_speedError, (before, after));
    TEST_LESS(after.m_frozen, 0.001, (after));
    TEST_LESS(after.m_backward, 0.001, (after));
  }, false /* hasRoute */);
}

UNIT_TEST(VehicleMotion_LateFixes)
{
  GpsModel gps;
  gps.m_delayJitterSec = 0.3;
  Compare("80 km/h, fixes late by up to 0.3 s", MakeDrive(22.2, {{60.0, 0.0, 0.0}}), gps,
          [](Quality const & before, Quality const & after)
  {
    TEST_LESS(after.m_speedError, 0.5 * before.m_speedError, (before, after));
    TEST_LESS(after.m_backward, 0.001, (after));
  });
}

UNIT_TEST(VehicleMotion_LostAndFoundSignal)
{
  GpsModel gps;
  gps.m_lostFromSec = 20.0;
  gps.m_lostToSec = 24.5;
  Compare("50 km/h, no fix for 5 s", MakeDrive(13.9, {{60.0, 0.0, 0.0}}), gps,
          [](Quality const & before, Quality const & after) { TEST_LESS(after.m_backward, 0.001, (before, after)); });
}

// Maps draw a roundabout with a few straight segments. The direction of a segment changes at once on each vertex and
// the vehicle turned by jerks, although the driver holds the wheel still.
UNIT_TEST(VehicleMotion_RoundaboutOfStraightSegments)
{
  double const meter = GetMeter();
  double constexpr kRadiusM = 15.0;
  size_t constexpr kSegments = 10;
  std::vector<m2::PointD> points = {GetOrigin() + m2::PointD(kRadiusM, -100.0) * meter};
  for (size_t i = 0; i <= kSegments; ++i)
  {
    double const angle = 2.0 * math::pi * i / kSegments;
    points.push_back(GetOrigin() + m2::PointD(std::cos(angle), std::sin(angle)) * (kRadiusM * meter));
  }
  double constexpr kSpeed = 7.0;

  // RMS of the difference between the turn of the car, or of the camera, and a steady turn, in degrees per second.
  auto const getJerk = [&](bool isAround, bool isCamera)
  {
    routing::FollowedPolyline route(points.begin(), points.end());
    DisplaySmoother smoother;
    std::optional<double> previous;
    double camera = 0.0;
    double sum = 0.0;
    size_t count = 0;
    double const steady = math::RadToDeg(kSpeed / kRadiusM);
    double const total = route.GetTotalDistanceMeters();
    for (double way = 50.0; way < total - 15.0; way += kSpeed * kTickSec)
    {
      double left = way;
      size_t segment = 0;
      for (; left > mercator::DistanceOnEarth(points[segment], points[segment + 1]); ++segment)
        left -= mercator::DistanceOnEarth(points[segment], points[segment + 1]);
      auto const side = points[segment + 1] - points[segment];
      auto const position =
          points[segment] + side * (left / mercator::DistanceOnEarth(points[segment], points[segment + 1]));
      route.SetCurrentIter({position, segment});
      auto const direction = isAround ? route.GetDirectionAround(6.0) : side;
      double const bearing = std::fmod(math::RadToDeg(std::atan2(direction.x, direction.y)) + 360.0, 360.0);
      auto const shown = smoother.Update({position, bearing}, kSpeed, false /* isNewFix */, way / kSpeed);
      camera = previous ? df::SmoothDriveCamera(camera, math::DegToRad(shown.m_bearing), kTickSec)
                        : math::DegToRad(shown.m_bearing);
      double const direct = isCamera ? math::RadToDeg(camera) : shown.m_bearing;
      if (previous && way > 100.0 + 15.0)
      {
        sum += math::Pow2(-std::remainder(direct - *previous, 360.0) / kTickSec - steady);
        ++count;
      }
      previous = direct;
    }
    return std::sqrt(sum / count);
  };

  double const before = getJerk(false, false);
  double const car = getJerk(true, false);
  double const camera = getJerk(true, true);
  LOG(LINFO, ("Roundabout, deg/s around the steady turn: before", before, "car", car, "camera", camera));
  TEST_LESS(car, 0.5 * before, ());
  TEST_LESS(camera, 0.5 * before, ());
}

UNIT_TEST(DisplaySmoother_ShowsRealDeparture)
{
  // The matched position leaves the road for a point 15 m to the side: the arrow must get there within 2 seconds.
  double const meter = GetMeter();
  DisplaySmoother smoother;
  DisplaySmoother::Pose target{GetOrigin(), 0.0};
  double now = 0.0;
  smoother.Update(target, 10.0, true, now);
  target.m_position.x += 15.0 * meter;
  DisplaySmoother::Pose shown;
  for (int i = 0; i < 10; ++i)
  {
    now += 0.2;
    target.m_position.y += 2.0 * meter;
    shown = smoother.Update(target, 10.0, i == 0, now);
  }
  TEST_LESS(shown.m_position.Length(target.m_position) / meter, 1.5, ());

  // A far position is shown at once.
  target.m_position.x += 100.0 * meter;
  TEST_EQUAL(smoother.Update(target, 10.0, true, now + 0.2).m_position, target.m_position, ());
}

UNIT_TEST(FixPredictor_WrongZeroSpeedAndNoSpeed)
{
  double const meter = GetMeter();
  for (double const speed : {0.0, -1.0})
  {
    FixPredictor predictor;
    location::GpsInfo fix;
    fix.m_source = location::EGoogle;
    fix.m_speed = speed;
    fix.m_bearing = 0.0;
    for (int i = 0; i < 2; ++i)
    {
      auto const latLon = mercator::ToLatLon(GetOrigin() + m2::PointD(0.0, 20.0 * i * meter));
      fix.m_latitude = latLon.m_lat;
      fix.m_longitude = latLon.m_lon;
      fix.m_timestamp = 1000.0 + i;
      predictor.OnFix(fix, i);
    }
    auto const p = mercator::FromLatLon(predictor.Predict(1.5, true).GetLatLon());
    TEST_ALMOST_EQUAL_ABS((p.y - GetOrigin().y) / meter, 30.0, 0.1, (speed));
    TEST_EQUAL(predictor.Predict(1.5, false).GetLatLon(), fix.GetLatLon(), (speed));
  }
}
}  // namespace vehicle_motion_tests
