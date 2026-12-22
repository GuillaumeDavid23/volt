// VoltNav routing benchmark: builds a fixed list of routes with the offline engine and writes one JSON
// line per route with its time, distance, road mix, turns, elevation, model energy, alternatives and
// build cost. See docs/volt/ROUTING_ENGINE_REVIEW.md and tools/volt/routing_bench/.
//
// Built with -DVOLT_BASELINE against an unmodified Organic Maps tree, it measures the reference engine.

#include "routing/checkpoints.hpp"
#include "routing/directions_engine.hpp"
#include "routing/index_router.hpp"
#include "routing/route.hpp"
#include "routing/router_delegate.hpp"
#include "routing/routing_options.hpp"
#include "routing/turns.hpp"
#ifndef VOLT_BASELINE
#include "routing/volt_access.hpp"
#include "routing/volt_avoid.hpp"
#include "routing/volt_route_choice.hpp"
#include "routing/volt_weighting.hpp"
#endif

#include "routing_common/num_mwm_id.hpp"

#include "traffic/traffic_cache.hpp"

#include "storage/country_info_getter.hpp"
#include "storage/country_parent_getter.hpp"
#include "storage/routing_helpers.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"

#include "platform/local_country_file_utils.hpp"
#include "platform/platform.hpp"

#include "geometry/mercator.hpp"

#include "base/logging.hpp"
#include "base/string_utils.hpp"
#include "base/timer.hpp"

#include <sys/resource.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iomanip>
#include <limits>
#include <map>
#include <memory>
#include <set>
#include <sstream>
#include <string>
#include <vector>

#include <gflags/gflags.h>

DEFINE_string(data_path, "", "Writable dir with <version>/*.mwm maps.");
DEFINE_string(resources_path, "", "Resources dir (repository data/).");
DEFINE_string(scenarios, "", "TSV: id, category, vehicle, lat1, lon1, lat2, lon2, note.");
DEFINE_string(profile, "fast", "VoltNav car profile: fast|intelligent|economic|comfort (ignored in baseline).");
DEFINE_string(label, "", "Engine label written in each line.");
DEFINE_int32(launches, 3, "Builds per route; the median build time is kept.");
DEFINE_string(only, "", "Run only the scenario with this id.");
DEFINE_bool(finish_off_motorways, false,
            "Experiment: never end a route on a motorway or a motorway link "
            "when another road can be snapped to.");
DEFINE_string(avoid, "", "Roads avoided in every run, comma separated: motorway, toll, ferry, dirty.");
DEFINE_string(access, "",
              "Charging stations \"lat,lon;lat,lon\": access legs from/to the active route (tolls allowed).");
DEFINE_string(reach, "",
              "TSV of access candidates: id, category, dept, kind, rank, confidence, lat, lon[, start_lat, start_lon]. "
              "Routes from the department's reference point (or from the start columns) to each candidate, one JSON line per "
              "candidate. With --reach_compass_m, the optional start columns centre the 4 starts, so that two "
              "destinations of the same site share their starts.");
DEFINE_string(reach_from,
              "49.8942,2.2957;50.1056,1.8350;49.9297,2.9330;49.6487,2.5650;50.2910,2.7775;50.7264,1.6147;"
              "50.9513,1.8587;50.7500,2.2520;50.5300,2.6400;50.4320,2.8300;50.4660,1.7650;50.3800,2.3300",
              "Reference starts on the public network \"lat,lon;...\": the nearest one is used. Defaults: town "
              "centres of the Somme and the Pas-de-Calais.");
DEFINE_double(reach_compass_m, 0.0,
              "If > 0, route to each candidate from 4 starts at this distance (N, E, S, W) instead of a town.");
DEFINE_double(reach_snap_m, 150.0, "A candidate farther than this from the road it snaps to is TooFar.");
DEFINE_string(dump_regions, "",
              "Write every region of packed_polygons.bin to this TSV (id, rect, outlines in WGS84) and exit.");
DEFINE_string(geojson_dir, "", "If set, write each active route as <dir>/<label>_<id>[_notoll].geojson.");
DEFINE_bool(exit_numbers_from_nodes, false,
            "Experiment: exit number from the motorway_junction node when the link has no junction:ref.");
DEFINE_string(turns_out, "",
              "If set, append one TSV line per announced turn of each active route: what the guidance shows "
              "(lanes, junction:ref, destination:ref, destination of the road after the turn).");

namespace
{
using namespace routing;

struct Scenario
{
  std::string m_id, m_category, m_vehicle, m_note;
  ms::LatLon m_from, m_to;
  // Optional 9th column, ignored by the baseline build:
  // "circle:<lat>,<lon>,<radius m>,<strict|prefer>" or "polygon:<strict|prefer>:<lat> <lon>;<lat> <lon>;...",
  // several areas separated by "|". A leading "!" measures the length inside the areas without avoiding them.
  std::string m_avoid;
};

std::vector<Scenario> LoadScenarios(std::string const & path)
{
  std::vector<Scenario> res;
  std::ifstream in(path);
  CHECK(in, ("Cannot open", path));
  std::string line;
  while (std::getline(in, line))
  {
    if (line.empty() || line[0] == '#')
      continue;
    std::vector<std::string> cols;
    std::stringstream ss(line);
    std::string col;
    while (std::getline(ss, col, '\t'))
      cols.push_back(col);
    CHECK_GREATER_OR_EQUAL(cols.size(), 7, (line));
    Scenario s;
    s.m_id = cols[0];
    s.m_category = cols[1];
    s.m_vehicle = cols[2];
    s.m_from = {std::stod(cols[3]), std::stod(cols[4])};
    s.m_to = {std::stod(cols[5]), std::stod(cols[6])};
    s.m_note = cols.size() > 7 ? cols[7] : "";
    s.m_avoid = cols.size() > 8 ? cols[8] : "";
    res.push_back(s);
  }
  return res;
}

VehicleType ParseVehicle(std::string const & v)
{
  if (v == "car")
    return VehicleType::Car;
  if (v == "pedestrian")
    return VehicleType::Pedestrian;
  if (v == "bicycle")
    return VehicleType::Bicycle;
  CHECK(false, ("Unknown vehicle", v));
  return VehicleType::Car;
}

long MaxRssKb()
{
  rusage usage;
  getrusage(RUSAGE_SELF, &usage);
  return usage.ru_maxrss;
}

std::string Escape(std::string const & s)
{
  std::string r;
  for (char c : s)
  {
    if (c == '"' || c == '\\')
      r += '\\';
    r += c;
  }
  return r;
}

// Same model as android/libs/ev EnergyConsumptionEstimator with the e-208 2020 profile: the
// consumption the app would display for this route on a mild day, before any learning.
double E208SegmentKwh(double lengthM, double speedKmh, double elevationDeltaM)
{
  double constexpr kRefWhKm = 160.0, kRefSpeed = 90.0, kConstantShare = 0.45, kMinSpeed = 20.0;
  double constexpr kMassKg = 1530.0, kG = 9.81, kJPerKwh = 3.6e6, kDrivetrain = 0.88, kRegen = 0.6;
  double const ratio = std::max(speedKmh, kMinSpeed) / kRefSpeed;
  double const whKm = kRefWhKm * (kConstantShare + (1 - kConstantShare) * ratio * ratio);
  double const potential = kMassKg * kG * elevationDeltaM / kJPerKwh;
  return whKm * lengthM / 1e6 + (potential >= 0 ? potential / kDrivetrain : potential * kRegen);
}

class Bench
{
public:
  Bench()
  {
    classificator::Load();
    routing::SetExitNumbersFromJunctionNodes(FLAGS_exit_numbers_from_nodes);
    std::vector<platform::LocalCountryFile> localFiles;
    platform::FindAllLocalMapsAndCleanup(std::numeric_limits<int64_t>::max(), localFiles);
    for (auto const & localFile : localFiles)
    {
      auto const & countryFile = localFile.GetCountryFile();
      if (!m_cpg->GetStorageForTesting().IsLeaf(countryFile.GetName()))
        continue;
      m_numMwmIds->RegisterFile(countryFile);
      auto const result = m_dataSource.RegisterMap(localFile);
      CHECK_EQUAL(result.second, MwmSet::RegResult::Success, (localFile));
      LOG(LINFO, ("Registered", countryFile.GetName()));
    }
  }

  IndexRouter & GetRouter(VehicleType type)
  {
    auto & router = m_routers[type];
    if (!router)
    {
      auto const cig = m_cig;
      router = std::make_unique<IndexRouter>(
          type, true /* loadAltitudes: elevation for the energy figures, no effect on car weights */, *m_cpg,
          [cig](m2::PointD const & pt) { return cig->GetRegionCountryId(pt); }, [cig](std::string const & id) {
        return cig->GetLimitRectForLeaf(id);
      }, m_numMwmIds, MakeNumMwmTree(*m_numMwmIds, *m_cig), m_trafficCache, m_dataSource);
#ifndef VOLT_BASELINE
      router->SetFinishOffMotorways(FLAGS_finish_off_motorways);
#endif
    }
    return *router;
  }

  // Road class of a feature ("motorway", "residential", "ferry"...), cached.
  std::string GetClass(Segment const & seg)
  {
    auto const full = GetType(seg);
    return full.substr(0, full.find('-'));
  }

  // Highway type with its subtype ("service-parking_aisle", "primary-link"...), cached.
  std::string GetType(Segment const & seg)
  {
    if (seg.GetMwmId() == kFakeNumMwmId)
      return "fake";
    auto const key = std::make_pair(seg.GetMwmId(), seg.GetFeatureId());
    auto const it = m_classes.find(key);
    if (it != m_classes.end())
      return it->second;

    std::string cls = "other";
    auto const mwmId = m_dataSource.GetMwmIdByCountryFile(m_numMwmIds->GetFile(seg.GetMwmId()));
    FeaturesLoaderGuard guard(m_dataSource, mwmId);
    if (auto ft = guard.GetFeatureByIndex(seg.GetFeatureId()))
    {
      ft->ForEachType([&cls](uint32_t type)
      {
        auto const name = classif().GetReadableObjectName(type);
        if (name.rfind("highway-", 0) == 0 && cls == "other")
          cls = name.substr(8);
        else if (name.rfind("route-ferry", 0) == 0)
          cls = "ferry";
      });
    }
    m_classes.emplace(key, cls);
    return cls;
  }

private:
  std::shared_ptr<storage::CountryParentGetter> m_cpg = std::make_shared<storage::CountryParentGetter>();
  std::shared_ptr<storage::CountryInfoGetter> m_cig =
      storage::CountryInfoReader::CreateCountryInfoGetter(GetPlatform());
  std::shared_ptr<NumMwmIds> m_numMwmIds = std::make_shared<NumMwmIds>();
  traffic::TrafficCache m_trafficCache;
  FrozenDataSource m_dataSource;
  std::map<VehicleType, std::unique_ptr<IndexRouter>> m_routers;
  std::map<std::pair<NumMwmId, uint32_t>, std::string> m_classes;
};

bool IsMinor(std::string const & cls)
{
  return cls == "residential" || cls == "living_street" || cls == "service" || cls == "unclassified" ||
         cls == "track" || cls == "road";
}

bool IsTurnManeuver(turns::CarDirection d)
{
  using turns::CarDirection;
  return d != CarDirection::None && d != CarDirection::GoStraight && d != CarDirection::ReachedYourDestination &&
         d != CarDirection::StayOnRoundAbout;
}

struct RouteStats
{
  // Length driven inside the scenario's avoid areas (VoltNav build only).
  double m_zoneM = 0;
  double m_etaS = 0, m_distanceM = 0, m_tollM = 0, m_dirtyM = 0, m_minorM = 0, m_ascentM = 0, m_descentM = 0;
  double m_kwh = 0;
  int m_maneuvers = 0, m_sharpTurns = 0, m_pedestrianTurns = 0;
  std::map<std::string, double> m_byClass;
  // Direction-independent road pieces, for the overlap.
  std::vector<std::tuple<uint32_t, uint32_t, uint32_t, double>> m_pieces;
};

#ifndef VOLT_BASELINE
volt::AvoidMode ParseAvoidMode(std::string const & m)
{
  CHECK(m == "strict" || m == "prefer", ("Unknown avoid mode", m));
  return m == "strict" ? volt::AvoidMode::Strict : volt::AvoidMode::Prefer;
}

std::vector<volt::AvoidArea> ParseAvoid(std::string const & spec)
{
  std::vector<volt::AvoidArea> areas;
  std::stringstream all(!spec.empty() && spec[0] == '!' ? spec.substr(1) : spec);
  std::string one;
  while (std::getline(all, one, '|'))
  {
    if (one.rfind("circle:", 0) == 0)
    {
      double lat, lon, radius;
      char mode[16] = {};
      CHECK_EQUAL(std::sscanf(one.c_str() + 7, "%lf,%lf,%lf,%15s", &lat, &lon, &radius, mode), 4, (one));
      areas.push_back(volt::AvoidArea::Circle({lat, lon}, radius, ParseAvoidMode(mode)));
    }
    else
    {
      CHECK_EQUAL(one.rfind("polygon:", 0), 0, ("Unknown avoid area", one));
      auto const modeEnd = one.find(':', 8);
      CHECK(modeEnd != std::string::npos, (one));
      std::vector<ms::LatLon> polygon;
      std::stringstream pts(one.substr(modeEnd + 1));
      std::string pt;
      while (std::getline(pts, pt, ';'))
      {
        double lat, lon;
        CHECK_EQUAL(std::sscanf(pt.c_str(), "%lf %lf", &lat, &lon), 2, (pt));
        polygon.emplace_back(lat, lon);
      }
      areas.push_back(volt::AvoidArea::Polygon(std::move(polygon), ParseAvoidMode(one.substr(8, modeEnd - 8))));
    }
  }
  return areas;
}
#endif

RouteStats Analyze(Bench & bench, RouteBase const & route, [[maybe_unused]] Scenario const & sc)
{
  RouteStats st;
#ifndef VOLT_BASELINE
  volt::AvoidAreas const zones(ParseAvoid(sc.m_avoid));
#endif
  auto const & segs = route.GetRouteSegments();
  double prevDist = 0, prevTime = 0;
  bool haveAlt = route.HaveAltitudes();
  std::optional<double> prevAlt;
  for (auto const & s : segs)
  {
    double const len = s.GetDistFromBeginningMeters() - prevDist;
    double const dt = s.GetTimeFromBeginningSec() - prevTime;
    prevDist = s.GetDistFromBeginningMeters();
    prevTime = s.GetTimeFromBeginningSec();

    auto const cls = bench.GetClass(s.GetSegment());
    st.m_byClass[cls] += len;
    auto const types = s.GetRoadTypes();
    if (types.Has(RoutingOptions::Road::Toll))
      st.m_tollM += len;
    if (types.Has(RoutingOptions::Road::Dirty))
      st.m_dirtyM += len;
    if (IsMinor(cls) || types.Has(RoutingOptions::Road::Dirty))
      st.m_minorM += len;

    double elev = 0;
    if (haveAlt)
    {
      double const alt = s.GetJunction().GetAltitude();
      if (prevAlt)
      {
        elev = alt - *prevAlt;
        (elev > 0 ? st.m_ascentM : st.m_descentM) += std::fabs(elev);
      }
      prevAlt = alt;
    }
    double const speedKmh = dt > 0 ? len / dt * 3.6 : 0;
    st.m_kwh += E208SegmentKwh(len, speedKmh, elev);

    auto const & turn = s.GetTurn();
    if (IsTurnManeuver(turn.m_turn))
      ++st.m_maneuvers;
    if (turn.m_turn == turns::CarDirection::TurnSharpLeft || turn.m_turn == turns::CarDirection::TurnSharpRight ||
        turn.m_turn == turns::CarDirection::UTurnLeft || turn.m_turn == turns::CarDirection::UTurnRight)
      ++st.m_sharpTurns;
    if (turn.m_pedestrianTurn != turns::PedestrianDirection::None &&
        turn.m_pedestrianTurn != turns::PedestrianDirection::GoStraight &&
        turn.m_pedestrianTurn != turns::PedestrianDirection::ReachedYourDestination)
      ++st.m_pedestrianTurns;

#ifndef VOLT_BASELINE
    if (zones.FindArea(s.GetJunction().ToLatLon()))
      st.m_zoneM += len;
#endif

    auto const & seg = s.GetSegment();
    st.m_pieces.emplace_back(seg.GetMwmId(), seg.GetFeatureId(), seg.GetSegmentIdx(), len);
  }
  st.m_distanceM = prevDist;
  st.m_etaS = route.GetTotalTimeSec();
  return st;
}

double Overlap(RouteStats const & a, RouteStats const & b)
{
  using Key = std::tuple<uint32_t, uint32_t, uint32_t>;
  auto const & shorter = a.m_distanceM <= b.m_distanceM ? a : b;
  auto const & longer = a.m_distanceM <= b.m_distanceM ? b : a;
  std::set<Key> keys;
  for (auto const & [m, f, i, l] : longer.m_pieces)
    keys.insert({m, f, i});
  double shared = 0, total = 0;
  for (auto const & [m, f, i, l] : shorter.m_pieces)
  {
    total += l;
    if (keys.contains({m, f, i}))
      shared += l;
  }
  return total > 0 ? shared / total : 0;
}

std::string StatsJson(RouteStats const & st)
{
  std::ostringstream o;
  o.precision(6);
  o << "{\"zone_m\":" << st.m_zoneM << ",\"eta_s\":" << st.m_etaS << ",\"distance_m\":" << st.m_distanceM
    << ",\"toll_m\":" << st.m_tollM << ",\"dirty_m\":" << st.m_dirtyM << ",\"minor_m\":" << st.m_minorM
    << ",\"ascent_m\":" << st.m_ascentM << ",\"descent_m\":" << st.m_descentM << ",\"model_kwh\":" << st.m_kwh
    << ",\"maneuvers\":" << st.m_maneuvers << ",\"sharp_turns\":" << st.m_sharpTurns
    << ",\"pedestrian_turns\":" << st.m_pedestrianTurns << ",\"by_class_m\":{";
  bool first = true;
  for (auto const & [cls, len] : st.m_byClass)
  {
    o << (first ? "" : ",") << "\"" << cls << "\":" << len;
    first = false;
  }
  o << "}}";
  return o.str();
}

struct RunResult
{
  RouterResultCode m_code = RouterResultCode::RouteNotFound;
  double m_buildS = 0;
  std::vector<RouteStats> m_routes;
  std::string m_accessJson;
};

void WriteGeoJson(Bench & bench, RouteBase const & route, Scenario const & sc, bool avoidToll)
{
  std::ofstream out(FLAGS_geojson_dir + "/" + FLAGS_label + "_" + sc.m_id + (avoidToll ? "_notoll" : "") + ".geojson");
  out << R"({"type":"FeatureCollection","features":[{"type":"Feature","properties":{"label":")" << Escape(FLAGS_label)
      << R"("},"geometry":{"type":"LineString","coordinates":[)";
  auto const & segs = route.GetRouteSegments();
  for (size_t i = 0; i < segs.size(); ++i)
  {
    auto const ll = segs[i].GetJunction().ToLatLon();
    out << (i ? "," : "") << "[" << std::fixed << std::setprecision(6) << ll.m_lon << "," << ll.m_lat << "]";
  }
  out << "]}}";
  // One point per route segment: feature, segment and the turn announced at its end.
  for (auto const & s : route.GetRouteSegments())
  {
    auto const ll = s.GetJunction().ToLatLon();
    auto const & seg = s.GetSegment();
    out << R"(,{"type":"Feature","properties":{"cls":")" << bench.GetType(seg) << R"(","fid":)" << seg.GetFeatureId()
        << R"(,"seg":)" << seg.GetSegmentIdx() << R"(,"fwd":)" << seg.IsForward() << R"(,"turn":")"
        << DebugPrint(s.GetTurn().m_turn) << R"(","t":)" << std::setprecision(1) << s.GetTimeFromBeginningSec()
        << std::setprecision(6) << R"(},"geometry":{"type":"Point","coordinates":[)" << ll.m_lon << "," << ll.m_lat
        << "]}}";
  }
  out << "]}\n";
}

// Tabs and newlines of OSM values would break the TSV.
std::string Field(std::string s)
{
  std::replace_if(s.begin(), s.end(), [](char c) { return c == '\t' || c == '\n'; }, ' ');
  return s;
}

void WriteTurns(Bench & bench, Route const & route, Scenario const & sc, bool avoidToll)
{
  static std::ofstream out = []
  {
    std::ofstream o(FLAGS_turns_out, std::ios::app);
    o << "id\tnotoll\tidx\tdist_m\tlat\tlon\tturn\tlanes\tin_type\tout_type\tout_link\tjunction_ref"
         "\tdestination_ref\tdestination\tref\tname\n";
    return o;
  }();
  auto const & segs = route.GetRouteSegments();
  for (size_t i = 0; i < segs.size(); ++i)
  {
    auto const & turn = segs[i].GetTurn();
    if (turn.m_turn == turns::CarDirection::None)
      continue;
    // Road after the turn, as the guidance names it (Route::GetNextTurnStreetName).
    RouteSegment::RoadNameInfo road;
    route.GetClosestStreetNameAfterIdx(turn.m_index, road);
    auto const ll = segs[i].GetJunction().ToLatLon();
    std::string const outType = i + 1 < segs.size() ? bench.GetType(segs[i + 1].GetSegment()) : "";
    out << sc.m_id << '\t' << avoidToll << '\t' << i << '\t' << std::fixed << std::setprecision(0)
        << segs[i].GetDistFromBeginningMeters() << '\t' << std::setprecision(6) << ll.m_lat << '\t' << ll.m_lon << '\t'
        << DebugPrint(turn.m_turn) << '\t' << Field(turn.m_lanes.empty() ? "" : DebugPrint(turn.m_lanes)) << '\t'
        << bench.GetType(segs[i].GetSegment()) << '\t' << outType << '\t' << road.m_isLink << '\t'
        << Field(road.m_junction_ref) << '\t' << Field(road.m_destination_ref) << '\t' << Field(road.m_destination)
        << '\t' << Field(road.m_ref) << '\t' << Field(road.m_name) << '\n';
  }
}

#ifndef VOLT_BASELINE
std::string AccessJson(IndexRouter & router, Route const & route)
{
  std::vector<volt::AccessQuery> queries;
  auto const & rs = route.GetRouteSegments();
  std::istringstream in(FLAGS_access);
  std::string item;
  while (std::getline(in, item, ';'))
  {
    double lat = 0, lon = 0;
    CHECK_EQUAL(std::sscanf(item.c_str(), "%lf,%lf", &lat, &lon), 2, (item));
    volt::AccessQuery q{ms::LatLon(lat, lon), 0};
    auto const p = mercator::FromLatLon(q.m_point);
    double best = std::numeric_limits<double>::max();
    for (size_t i = 0; i < rs.size(); ++i)
    {
      double const d = mercator::DistanceOnEarth(rs[i].GetJunction().GetPoint(), p);
      if (d < best)
        best = d, q.m_routeSegmentIdx = i;
    }
    queries.push_back(q);
  }
  base::Timer timer;
  auto const results = volt::ComputeAccess(router, route, queries, volt::AccessParams());
  double const totalS = timer.ElapsedSeconds();
  std::ostringstream o;
  o.precision(6);
  o << "{\"total_s\":" << totalS << ",\"stations\":[";
  for (size_t i = 0; i < results.size(); ++i)
  {
    auto const & r = results[i];
    o << (i ? "," : "") << "{\"lat\":" << queries[i].m_point.m_lat << ",\"lon\":" << queries[i].m_point.m_lon
      << ",\"status\":\"" << volt::DebugPrint(r.m_status) << "\",\"to_m\":" << r.m_toM << ",\"to_s\":" << r.m_toS
      << ",\"back_m\":" << r.m_backM << ",\"back_s\":" << r.m_backS << ",\"direct_m\":" << r.m_directM
      << ",\"detour_s\":" << r.m_detourS << "}";
  }
  o << "]}";
  return o.str();
}
#endif

RunResult Run(Bench & bench, Scenario const & sc, bool avoidToll)
{
  auto const vehicle = ParseVehicle(sc.m_vehicle);
  auto & router = bench.GetRouter(vehicle);
  RoutingOptions options;
  if (avoidToll)
    options.Add(RoutingOptions::Road::Toll);
  for (auto const & road : strings::Tokenize(FLAGS_avoid, ","))
    if (road == "motorway")
      options.Add(RoutingOptions::Road::Motorway);
    else if (road == "toll")
      options.Add(RoutingOptions::Road::Toll);
    else if (road == "ferry")
      options.Add(RoutingOptions::Road::Ferry);
    else if (road == "dirty")
      options.Add(RoutingOptions::Road::Dirty);
    else
      CHECK(false, ("Unknown --avoid road", road));
  RouterDelegate delegate(options);
  delegate.SetTimeout(10 * 60);

#ifndef VOLT_BASELINE
  bool const measureOnly = !sc.m_avoid.empty() && sc.m_avoid[0] == '!';
  router.SetVoltAvoidAreas(measureOnly ? std::vector<volt::AvoidArea>{} : ParseAvoid(sc.m_avoid));
#endif
  Checkpoints const checkpoints(mercator::FromLatLon(sc.m_from), mercator::FromLatLon(sc.m_to));
  std::vector<double> times;
  RunResult res;
  for (int i = 0; i < std::max(1, FLAGS_launches); ++i)
  {
    RoutesResult routes("", 0);
    base::Timer timer;
    res.m_code = router.CalculateRoute(checkpoints, m2::PointD::Zero(), false /* adjust */, true /* needAlternatives */,
                                       delegate, routes);
    times.push_back(timer.ElapsedSeconds());
    if (i == 0 && routes.IsValid())
    {
      // Active route first, then the alternatives.
      res.m_routes.push_back(Analyze(bench, routes.GetActive(), sc));
      if (!FLAGS_geojson_dir.empty())
        WriteGeoJson(bench, routes.GetActive(), sc, avoidToll);
      if (!FLAGS_turns_out.empty())
        WriteTurns(bench, Route(routes.GetActive()), sc, avoidToll);
#ifndef VOLT_BASELINE
      if (!FLAGS_access.empty() && !avoidToll)
        res.m_accessJson = AccessJson(router, Route(routes.GetActive()));
#endif
      for (size_t r = 0; r < routes.m_routes.size(); ++r)
        if (r != routes.m_activeIdx)
          res.m_routes.push_back(Analyze(bench, routes.m_routes[r], sc));
    }
    if (res.m_code != RouterResultCode::NoError && res.m_code != RouterResultCode::HasWarnings)
      break;
  }
  std::sort(times.begin(), times.end());
  res.m_buildS = times[times.size() / 2];
  return res;
}

std::string RunJson(RunResult const & r)
{
  std::ostringstream o;
  o.precision(6);
  o << "{\"code\":\"" << DebugPrint(r.m_code) << "\",\"build_s\":" << r.m_buildS << ",\"routes\":[";
  for (size_t i = 0; i < r.m_routes.size(); ++i)
    o << (i ? "," : "") << StatsJson(r.m_routes[i]);
  o << "],";
  if (!r.m_accessJson.empty())
    o << "\"access\":" << r.m_accessJson << ",";
  o << "\"overlap_main_alt\":";
  if (r.m_routes.size() >= 2)
    o << Overlap(r.m_routes[0], r.m_routes[1]);
  else
    o << "null";
  o << "}";
  return o.str();
}

#ifndef VOLT_BASELINE
volt::RouteCandidate ToCandidate(RouteStats const & st)
{
  volt::RouteCandidate c;
  c.m_etaS = st.m_etaS;
  c.m_distanceM = st.m_distanceM;
  c.m_tollM = st.m_tollM;
  c.m_minorRoadsM = st.m_minorM;
  for (auto const & [m, f, i, l] : st.m_pieces)
    c.m_pieces.push_back({volt::EdgeKey{m, f, i}, l});
  return c;
}

std::string ChoiceJson(RunResult const & tollFree, RunResult const & tollAllowed)
{
  std::vector<volt::RouteCandidate> a, b;
  for (auto const & r : tollFree.m_routes)
    a.push_back(ToCandidate(r));
  for (auto const & r : tollAllowed.m_routes)
    b.push_back(ToCandidate(r));
  auto const chosen = volt::ChooseRoutes(a, b);
  std::ostringstream o;
  o << "[";
  for (size_t i = 0; i < chosen.size(); ++i)
  {
    auto const & c = chosen[i];
    auto const & st = c.m_fromTollAllowed ? tollAllowed.m_routes[c.m_idx] : tollFree.m_routes[c.m_idx];
    o << (i ? "," : "") << "{\"reason\":\"" << DebugPrint(c.m_reason) << "\",\"eta_s\":" << st.m_etaS
      << ",\"distance_m\":" << st.m_distanceM << ",\"toll_m\":" << st.m_tollM << ",\"model_kwh\":" << st.m_kwh << "}";
  }
  o << "]";
  return o.str();
}
#endif

#ifndef VOLT_BASELINE
// Whether a car reaches an access candidate (parking entrance, parking edge, road) from the public network:
// a normal route from the nearest reference point, plus how far the candidate is from the road
// the route ends on.
int RunReach(Bench & bench)
{
  std::vector<ms::LatLon> from;
  {
    std::istringstream in(FLAGS_reach_from);
    std::string item;
    while (std::getline(in, item, ';'))
    {
      double lat = 0, lon = 0;
      CHECK_EQUAL(std::sscanf(item.c_str(), "%lf,%lf", &lat, &lon), 2, (item));
      from.emplace_back(lat, lon);
    }
  }
  CHECK(!from.empty(), ());
  auto & router = bench.GetRouter(VehicleType::Car);
  std::ifstream in(FLAGS_reach);
  CHECK(in, ("Cannot open", FLAGS_reach));
  std::string line;
  while (std::getline(in, line))
  {
    if (line.empty() || line[0] == '#')
      continue;
    std::vector<std::string> f;
    std::istringstream ls(line);
    std::string cell;
    while (std::getline(ls, cell, '\t'))
      f.push_back(cell);
    if (f.size() < 8 || f[0] == "id")
      continue;
    ms::LatLon const point(std::stod(f[6]), std::stod(f[7]));
    std::vector<ms::LatLon> starts;
    if (FLAGS_reach_compass_m > 0)
    {
      // Arrivals from the four directions, to see whether the destination depends on the approach.
      ms::LatLon const centre = f.size() >= 10 && !f[8].empty() ? ms::LatLon(std::stod(f[8]), std::stod(f[9])) : point;
      double const dLat = FLAGS_reach_compass_m / 111320.0;
      double const dLon = dLat / std::cos(centre.m_lat * M_PI / 180.0);
      starts = {{centre.m_lat + dLat, centre.m_lon},
                {centre.m_lat, centre.m_lon + dLon},
                {centre.m_lat - dLat, centre.m_lon},
                {centre.m_lat, centre.m_lon - dLon}};
    }
    else if (f.size() >= 10 && !f[8].empty())
    {
      // An explicit start per candidate (e.g. upstream on one carriageway of a motorway).
      starts.emplace_back(std::stod(f[8]), std::stod(f[9]));
    }
    else
    {
      starts.push_back(*std::min_element(from.begin(), from.end(), [&point](auto const & a, auto const & b)
      { return ms::DistanceOnEarth(a, point) < ms::DistanceOnEarth(b, point); }));
    }
    std::ostringstream o;
    o.precision(9);
    o << "{\"id\":\"" << Escape(f[0]) << "\",\"category\":\"" << Escape(f[1]) << "\",\"dept\":\"" << Escape(f[2])
      << "\",\"kind\":\"" << Escape(f[3]) << "\",\"rank\":\"" << Escape(f[4]) << "\",\"confidence\":\"" << Escape(f[5])
      << "\",\"lat\":" << point.m_lat << ",\"lon\":" << point.m_lon;
    std::ostringstream arrivals;
    arrivals.precision(9);
    for (size_t k = 0; k < starts.size(); ++k)
    {
      RouterDelegate delegate((RoutingOptions()));
      delegate.SetTimeout(120);
      RoutesResult routes("", 0);
      base::Timer timer;
      auto const code =
          router.CalculateRoute(Checkpoints(mercator::FromLatLon(starts[k]), mercator::FromLatLon(point)),
                                m2::PointD::Zero(), false /* adjust */, false /* needAlternatives */, delegate, routes);
      double const buildS = timer.ElapsedSeconds();
      std::string status = "Unreachable";
      std::string cls = "none";
      double snapM = -1, lengthM = -1, timeS = -1;
      ms::LatLon proj = point;
      std::ostringstream tail;
      tail.precision(9);
      if ((code == RouterResultCode::NoError || code == RouterResultCode::HasWarnings) && routes.IsValid())
      {
        Route const route(routes.GetActive());
        auto const & rs = route.GetRouteSegments();
        // The route ends on fake segments from the projection on the last real road to the candidate.
        size_t last = rs.size();
        for (size_t i = rs.size(); i-- > 0;)
        {
          if (rs[i].GetSegment().IsRealSegment())
          {
            last = i;
            cls = bench.GetType(rs[i].GetSegment());
            proj = mercator::ToLatLon(rs[i].GetJunction().GetPoint());
            snapM = ms::DistanceOnEarth(proj, point);
            break;
          }
        }
        // The last ~300 m driven before the projection, for the destination checks.
        if (last < rs.size())
        {
          double driven = 0;
          size_t first = last;
          while (first > 0 && driven < 300)
          {
            driven +=
                mercator::DistanceOnEarth(rs[first - 1].GetJunction().GetPoint(), rs[first].GetJunction().GetPoint());
            --first;
          }
          for (size_t i = first; i <= last; ++i)
          {
            auto const ll = mercator::ToLatLon(rs[i].GetJunction().GetPoint());
            tail << (i == first ? "" : ",") << "[" << ll.m_lat << "," << ll.m_lon << "]";
          }
        }
        lengthM = route.GetTotalDistanceMeters();
        timeS = route.GetTotalTimeSec();
        status = snapM >= 0 && snapM <= FLAGS_reach_snap_m ? "Ok" : "TooFar";
      }
      if (k == 0)
      {
        o << ",\"code\":\"" << DebugPrint(code) << "\",\"status\":\"" << status << "\",\"snap_m\":" << snapM
          << ",\"road\":\"" << cls << "\",\"length_m\":" << lengthM << ",\"time_s\":" << timeS
          << ",\"build_s\":" << buildS;
      }
      arrivals << (k ? "," : "") << "{\"from\":[" << starts[k].m_lat << "," << starts[k].m_lon << "],\"status\":\""
               << status << "\",\"snap_m\":" << snapM << ",\"road\":\"" << cls << "\",\"proj\":[" << proj.m_lat << ","
               << proj.m_lon << "],\"length_m\":" << lengthM << ",\"time_s\":" << timeS << ",\"tail\":[" << tail.str()
               << "]}";
    }
    o << ",\"arrivals\":[" << arrivals.str() << "]}";
    std::printf("%s\n", o.str().c_str());
    std::fflush(stdout);
  }
  return 0;
}
#endif
}  // namespace

// One line per region: id, min lat, min lon, max lat, max lon, outlines ("lat,lon lat,lon|...").
int DumpRegions(std::string const & path)
{
  auto const reader = storage::CountryInfoReader::CreateCountryInfoReader(GetPlatform());
  std::ofstream out(path);
  out << std::setprecision(7);
  auto const & countries = reader->GetCountries();
  for (size_t id = 0; id < countries.size(); ++id)
  {
    auto const & rect = countries[id].m_rect;
    auto const lb = mercator::ToLatLon(rect.LeftBottom());
    auto const rt = mercator::ToLatLon(rect.RightTop());
    out << countries[id].m_countryId << '\t' << lb.m_lat << '\t' << lb.m_lon << '\t' << rt.m_lat << '\t' << rt.m_lon
        << '\t';
    bool firstRegion = true;
    for (auto const & region : reader->LoadRegionsFromDisk(id))
    {
      if (!firstRegion)
        out << '|';
      firstRegion = false;
      bool firstPoint = true;
      region.ForEachPoint([&](m2::PointD const & pt)
      {
        auto const ll = mercator::ToLatLon(pt);
        out << (firstPoint ? "" : " ") << ll.m_lat << ',' << ll.m_lon;
        firstPoint = false;
      });
    }
    out << '\n';
  }
  return 0;
}

int main(int argc, char ** argv)
{
  gflags::ParseCommandLineFlags(&argc, &argv, true);
  if (!FLAGS_data_path.empty())
    GetPlatform().SetWritableDirForTests(FLAGS_data_path);
  if (!FLAGS_resources_path.empty())
    GetPlatform().SetResourceDir(FLAGS_resources_path);
  if (!FLAGS_dump_regions.empty())
    return DumpRegions(FLAGS_dump_regions);
  CHECK(!FLAGS_scenarios.empty() || !FLAGS_reach.empty(), ("--scenarios or --reach is required"));

#ifndef VOLT_BASELINE
  auto const profile = volt::NavigationProfileFromString(FLAGS_profile);
  CHECK(profile, ("Unknown profile", FLAGS_profile));
  volt::SaveNavigationProfileToSettings(*profile);
  std::string const engine = FLAGS_label.empty() ? "volt-" + FLAGS_profile : FLAGS_label;
#else
  std::string const engine = FLAGS_label.empty() ? "baseline" : FLAGS_label;
#endif

  Bench bench;
#ifndef VOLT_BASELINE
  if (!FLAGS_reach.empty())
    return RunReach(bench);
#endif
  for (auto const & sc : LoadScenarios(FLAGS_scenarios))
  {
    if (!FLAGS_only.empty() && sc.m_id != FLAGS_only)
      continue;
    long const rssBefore = MaxRssKb();
    auto const tollAllowed = Run(bench, sc, false /* avoidToll */);
    RunResult tollFree;
    bool const car = sc.m_vehicle == "car";
    if (car)
      tollFree = Run(bench, sc, true /* avoidToll */);

    std::ostringstream o;
    o << "{\"engine\":\"" << engine << "\",\"id\":\"" << Escape(sc.m_id) << "\",\"category\":\""
      << Escape(sc.m_category) << "\",\"vehicle\":\"" << sc.m_vehicle
      << "\",\"tolls_allowed\":" << RunJson(tollAllowed);
    if (car)
    {
      o << ",\"tolls_avoided\":" << RunJson(tollFree);
#ifndef VOLT_BASELINE
      o << ",\"choice\":" << ChoiceJson(tollFree, tollAllowed);
#endif
    }
    o << ",\"max_rss_kb\":" << MaxRssKb() << ",\"rss_growth_kb\":" << MaxRssKb() - rssBefore << "}";
    std::printf("%s\n", o.str().c_str());
    std::fflush(stdout);
  }
  return 0;
}
