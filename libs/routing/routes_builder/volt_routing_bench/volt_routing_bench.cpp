// VoltNav routing benchmark: builds a fixed list of routes with the offline engine and writes one JSON
// line per route with its time, distance, road mix, turns, elevation, model energy, alternatives and
// build cost. See docs/volt/ROUTING_ENGINE_REVIEW.md and tools/volt/routing_bench/.
//
// Built with -DVOLT_BASELINE against an unmodified Organic Maps tree, it measures the reference engine.

#include "routing/checkpoints.hpp"
#include "routing/index_router.hpp"
#include "routing/route.hpp"
#include "routing/router_delegate.hpp"
#include "routing/routing_options.hpp"
#include "routing/turns.hpp"
#ifndef VOLT_BASELINE
#include "routing/volt_access.hpp"
#include "routing/volt_avoid.hpp"
#include "routing/volt_closures.hpp"
#include "routing/volt_eta.hpp"
#include "routing/volt_route_choice.hpp"
#include "routing/volt_route_profile.hpp"
#include "routing/volt_weighting.hpp"
#endif

#include "routing_common/num_mwm_id.hpp"

#include "traffic/traffic_cache.hpp"

#include "storage/country_info_getter.hpp"
#include "storage/country_parent_getter.hpp"
#include "storage/routing_helpers.hpp"

#include "defines.hpp"

#include "indexer/classificator.hpp"
#include "indexer/classificator_loader.hpp"
#include "indexer/data_source.hpp"
#include "indexer/feature.hpp"

#include "platform/local_country_file_utils.hpp"
#include "platform/platform.hpp"

#include "geometry/mercator.hpp"

#include "base/logging.hpp"
#include "base/timer.hpp"

#include <sys/resource.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iomanip>
#include <iterator>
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
DEFINE_string(closures, "", "volt_closures.tsv to avoid (whatever its validity), see docs/volt/traffic/CLOSURES.md.");
DEFINE_double(access_budget_s, -1, "--access: deadline of the whole batch in seconds (< 0 = none), as the app sets it");
DEFINE_double(access_leg_timeout_s, 2.0, "--access: timeout of each leg in seconds");
DEFINE_string(access, "",
              "Charging stations \"lat,lon;lat,lon\": access legs from/to the active route (tolls allowed).");
DEFINE_bool(stop_check, false,
            "Car: also replay the app adding a stop at mid-route, then picking variant 1 (trip variants check).");
DEFINE_bool(avoid_motorway, false, "Build every route with motorways avoided, as the app's \"no motorway\" option.");
DEFINE_string(geojson_dir, "", "If set, write each active route as <dir>/<label>_<id>[_notoll].geojson.");
DEFINE_bool(long_trips, false, "Look for the toll-free route of long trips too, as the smart planner does.");
DEFINE_string(
    variants_dir, "",
    "If set, write each proposed route as <dir>/<label>_<id>[_notoll]_<n>.tsv, as the app's planner reads it.");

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
    std::vector<platform::LocalCountryFile> localFiles;
    platform::FindAllLocalMapsAndCleanup(std::numeric_limits<int64_t>::max(), localFiles);
    for (auto const & localFile : localFiles)
    {
      auto const & countryFile = localFile.GetCountryFile();
      if (!m_cpg->GetStorageForTesting().IsLeaf(countryFile.GetName()))
        continue;
      // As the app (Storage::IsCountryLeaf): World* has no routing graph. Numbered, it would cover the whole tree
      // (GetLimitRectForLeaf) and every route between two maps would end in RouteNotFound.
      if (!countryFile.GetName().starts_with(WORLD_FILE_NAME))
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

  DataSource const & GetDataSource() const { return m_dataSource; }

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
  // ETA before the measured motorway speeds (volt_eta.hpp).
  double m_cruiseEtaS = 0;
  // Toll plazas counted in the ETA (volt::TollPlazaPassages).
  int m_tollPlazas = 0;
  int m_maneuvers = 0, m_sharpTurns = 0, m_pedestrianTurns = 0;
  std::map<std::string, double> m_byClass;
  // As the energy models see the route (volt::GetRouteEnergyProfile with the map reader).
  std::map<std::string, double> m_byKind;
  double m_cityM = 0;
  std::vector<std::string> m_avoidedClosures;
  routing::Route::VoltArrival m_arrival;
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
  st.m_avoidedClosures = route.GetVoltAvoidedClosures();
  st.m_arrival = route.GetVoltArrival();
  volt::AvoidAreas const zones(ParseAvoid(sc.m_avoid));
#endif
  {
    auto const profile = volt::GetRouteEnergyProfile(Route(route), volt::MakeRoadInfoFn(bench.GetDataSource()));
    for (size_t i = 1; i < profile.size(); ++i)
    {
      double const len = profile[i].m_distM - profile[i - 1].m_distM;
      st.m_byKind[DebugPrint(profile[i].m_road.m_kind)] += len;
      if (profile[i].m_road.m_inCity)
        st.m_cityM += len;
    }
  }
  auto const & segs = route.GetRouteSegments();
  double prevDist = 0, prevTime = 0;
  bool haveAlt = route.HaveAltitudes();
  std::optional<double> prevAlt;
  // The energy model sees the cruise time, as the app (volt_route_profile.cpp).
  auto const cruiseTimeS = [](RouteSegment const & s)
  {
#ifndef VOLT_BASELINE
    return s.GetTimeFromBeginningSec() - s.GetVoltEtaExtraSec();
#else
    return s.GetTimeFromBeginningSec();
#endif
  };
  for (auto const & s : segs)
  {
    double const len = s.GetDistFromBeginningMeters() - prevDist;
    double const dt = cruiseTimeS(s) - prevTime;
    prevDist = s.GetDistFromBeginningMeters();
    prevTime = cruiseTimeS(s);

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
  st.m_cruiseEtaS = segs.empty() ? 0.0 : cruiseTimeS(segs.back());
#ifndef VOLT_BASELINE
  st.m_tollPlazas = static_cast<int>(volt::TollPlazaPassages(segs).size());
#endif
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
  o << "{\"zone_m\":" << st.m_zoneM << ",\"eta_s\":" << st.m_etaS << ",\"cruise_eta_s\":" << st.m_cruiseEtaS
    << ",\"distance_m\":" << st.m_distanceM << ",\"toll_m\":" << st.m_tollM << ",\"toll_plazas\":" << st.m_tollPlazas
    << ",\"dirty_m\":" << st.m_dirtyM << ",\"minor_m\":" << st.m_minorM << ",\"ascent_m\":" << st.m_ascentM
    << ",\"descent_m\":" << st.m_descentM << ",\"model_kwh\":" << st.m_kwh << ",\"maneuvers\":" << st.m_maneuvers
    << ",\"sharp_turns\":" << st.m_sharpTurns << ",\"pedestrian_turns\":" << st.m_pedestrianTurns
    << ",\"by_class_m\":{";
  bool first = true;
  for (auto const & [cls, len] : st.m_byClass)
  {
    o << (first ? "" : ",") << "\"" << cls << "\":" << len;
    first = false;
  }
  o << "},\"city_m\":" << st.m_cityM << ",\"by_kind_m\":{";
  first = true;
  for (auto const & [kind, len] : st.m_byKind)
  {
    o << (first ? "" : ",") << "\"" << kind << "\":" << len;
    first = false;
  }
  o << "},\"avoided_closures\":[";
  for (size_t i = 0; i < st.m_avoidedClosures.size(); ++i)
    o << (i ? "," : "") << "\"" << st.m_avoidedClosures[i] << "\"";
  o << "],\"arrival_shift_m\":" << st.m_arrival.m_shiftM
    << ",\"arrival_closed_now\":" << (st.m_arrival.m_closedNow ? "true" : "false") << "}";
  return o.str();
}

struct RunResult
{
  RouterResultCode m_code = RouterResultCode::RouteNotFound;
  double m_buildS = 0;
  double m_firstS = 0;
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
#ifndef VOLT_BASELINE
        << R"(,"cruise_t":)" << s.GetTimeFromBeginningSec() - s.GetVoltEtaExtraSec()
#endif
        << R"(,"d":)" << s.GetDistFromBeginningMeters() << std::setprecision(6)
        << R"(},"geometry":{"type":"Point","coordinates":[)" << ll.m_lon << "," << ll.m_lat << "]}}";
  }
  out << "]}\n";
}

#ifndef VOLT_BASELINE
// What the app's planner knows of a variant: the energy profile (docs/volt/BENCHMARK_PLANIFICATEUR.md), with the ETA
// and the toll and motorway lengths on the first line.
void WriteVariant(Bench & bench, RouteBase const & route, RouteStats const & st, std::string const & name)
{
  std::ofstream out(FLAGS_variants_dir + "/" + name + ".tsv");
  CHECK(out, ("Cannot write to", FLAGS_variants_dir));
  out << std::fixed << std::setprecision(1) << "#eta_s\t" << st.m_etaS << "\ttoll_m\t" << st.m_tollM << "\tturns\t"
      << st.m_maneuvers << "\n";
  for (auto const & p : volt::GetRouteEnergyProfile(Route(route), volt::MakeRoadInfoFn(bench.GetDataSource())))
  {
    out << std::setprecision(5) << p.m_latLon.m_lat << "\t" << p.m_latLon.m_lon << std::setprecision(1) << "\t"
        << p.m_distM << "\t" << p.m_timeS << "\t";
    if (p.m_altM)
      out << *p.m_altM;
    out << "\t" << static_cast<int>(p.m_road.m_kind) << "\t" << (p.m_road.m_inCity ? 1 : 0) << "\n";
  }
}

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
  volt::AccessParams params;
  params.m_queryTimeoutS = FLAGS_access_leg_timeout_s;
  if (FLAGS_access_budget_s >= 0)
    params.m_deadline =
        std::chrono::steady_clock::now() + std::chrono::duration_cast<std::chrono::steady_clock::duration>(
                                               std::chrono::duration<double>(FLAGS_access_budget_s));
  auto const results = volt::ComputeAccess(router, route, queries, params);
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
  if (FLAGS_avoid_motorway)
    options.Add(RoutingOptions::Road::Motorway);
  RouterDelegate delegate(options);
  delegate.SetTimeout(10 * 60);

#ifndef VOLT_BASELINE
  bool const measureOnly = !sc.m_avoid.empty() && sc.m_avoid[0] == '!';
  router.SetVoltAvoidAreas(measureOnly ? std::vector<volt::AvoidArea>{} : ParseAvoid(sc.m_avoid));
  if (!FLAGS_closures.empty())
  {
    std::ifstream in(FLAGS_closures);
    std::string const text((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    auto file = volt::ParseClosures(text);
    CHECK(file, ("Not a closures file:", FLAGS_closures));
    router.SetVoltClosures(std::move(file->m_segments));
  }
#endif
  Checkpoints const checkpoints(mercator::FromLatLon(sc.m_from), mercator::FromLatLon(sc.m_to));
  std::vector<double> times, firstTimes;
  RunResult res;
#ifndef VOLT_BASELINE
  // As the app: the active route first, then the other ones (first_s = time until the first route).
  router.SetDeferAlternatives(true);
#endif
  for (int i = 0; i < std::max(1, FLAGS_launches); ++i)
  {
    RoutesResult routes("", 0);
    base::Timer timer;
    res.m_code = router.CalculateRoute(checkpoints, m2::PointD::Zero(), false /* adjust */, true /* needAlternatives */,
                                       delegate, routes);
    firstTimes.push_back(timer.ElapsedSeconds());
#ifndef VOLT_BASELINE
    if (routes.IsValid())
    {
      RoutesResult extra("", 0);
      router.CalculateAlternatives(delegate, extra);
      for (auto & r : extra.m_routes)
        routes.m_routes.push_back(std::move(r));
    }
#endif
    times.push_back(timer.ElapsedSeconds());
    if (i == 0 && routes.IsValid())
    {
      // Active route first, then the alternatives.
      res.m_routes.push_back(Analyze(bench, routes.GetActive(), sc));
      if (!FLAGS_geojson_dir.empty())
        WriteGeoJson(bench, routes.GetActive(), sc, avoidToll);
#ifndef VOLT_BASELINE
      if (!FLAGS_access.empty() && !avoidToll)
        res.m_accessJson = AccessJson(router, Route(routes.GetActive()));
#endif
      for (size_t r = 0; r < routes.m_routes.size(); ++r)
        if (r != routes.m_activeIdx)
          res.m_routes.push_back(Analyze(bench, routes.m_routes[r], sc));
#ifndef VOLT_BASELINE
      if (!FLAGS_variants_dir.empty())
      {
        auto const name = FLAGS_label + "_" + sc.m_id + (avoidToll ? "_notoll_" : "_");
        WriteVariant(bench, routes.GetActive(), res.m_routes[0], name + "0");
        for (size_t r = 0, n = 1; r < routes.m_routes.size(); ++r)
          if (r != routes.m_activeIdx)
          {
            WriteVariant(bench, routes.m_routes[r], res.m_routes[n], name + std::to_string(n));
            ++n;
          }
      }
#endif
    }
    if (res.m_code != RouterResultCode::NoError && res.m_code != RouterResultCode::HasWarnings)
      break;
  }
  std::sort(times.begin(), times.end());
  res.m_buildS = times[times.size() / 2];
  std::sort(firstTimes.begin(), firstTimes.end());
  res.m_firstS = firstTimes[firstTimes.size() / 2];
  return res;
}

#ifndef VOLT_BASELINE
// As the app with a charging stop: direct route, the same trip through a stop (its variants come after), then the
// variant 1 picked and the stop route built again.
std::string StopCheckJson(Bench & bench, Scenario const & sc)
{
  auto & router = bench.GetRouter(VehicleType::Car);
  router.SetDeferAlternatives(true);
  RouterDelegate delegate{RoutingOptions()};
  delegate.SetTimeout(10 * 60);
  auto const a = mercator::FromLatLon(sc.m_from);
  auto const b = mercator::FromLatLon(sc.m_to);
  RoutesResult direct("", 101);
  auto const code = router.CalculateRoute(Checkpoints(a, b), m2::PointD::Zero(), false, true, delegate, direct);
  if (code != RouterResultCode::NoError || !direct.IsValid())
    return "{\"code\":\"" + DebugPrint(code) + "\"}";
  auto const midOf = [](RouteBase const & r)
  {
    auto const & poly = Route(r).GetPoly();
    return poly.GetPoint(poly.GetSize() / 2);
  };
  RoutesResult stop("", 102);
  router.CalculateRoute(Checkpoints(CheckpointsGeometry{a, midOf(direct.GetActive()), b}), m2::PointD::Zero(), false,
                        true, delegate, stop);
  RoutesResult trip("", 102);
  router.CalculateAlternatives(delegate, trip);
  std::ostringstream o;
  o << "{\"stop_routes\":" << stop.m_routes.size() << ",\"trip_id\":" << trip.m_routesId
    << ",\"variants\":" << trip.m_routes.size();
  for (size_t i = 0; i < trip.m_routes.size(); ++i)
    o << ",\"v" << i << "_toll_m\":" << Analyze(bench, trip.m_routes[i], sc).m_tollM;
  if (trip.m_routes.size() > 1)
  {
    bool const picked = router.SelectTripVariant(trip.m_routesId, 1);
    RoutesResult again("", 103);
    router.CalculateRoute(Checkpoints(CheckpointsGeometry{a, midOf(trip.m_routes[1]), b}), m2::PointD::Zero(), false,
                          true, delegate, again);
    RoutesResult none("", 103);
    router.CalculateAlternatives(delegate, none);
    auto const v1 = Analyze(bench, trip.m_routes[1], sc);
    o << ",\"picked\":" << (picked ? "true" : "false")
      << ",\"picked_stop_toll_m\":" << (again.IsValid() ? Analyze(bench, again.GetActive(), sc).m_tollM : -1)
      << ",\"recomputed_variants\":" << none.m_routes.size() << ",\"v1_distance_m\":" << v1.m_distanceM;
    // The driver removes the stop: the direct route of the same trip must follow the picked variant again.
    RoutesResult removed("", 104);
    router.CalculateRoute(Checkpoints(a, b), m2::PointD::Zero(), false, true, delegate, removed);
    RoutesResult removedAlt("", 104);
    router.CalculateAlternatives(delegate, removedAlt);
    if (removed.IsValid())
    {
      auto const st = Analyze(bench, removed.GetActive(), sc);
      o << ",\"removed_toll_m\":" << st.m_tollM << ",\"removed_distance_m\":" << st.m_distanceM
        << ",\"removed_overlap_v1\":" << Overlap(st, v1);
    }
    // A stop off the picked variant: the middle of the active route of the trip (variant 0, other roads).
    RoutesResult off("", 105);
    auto const offCode = router.CalculateRoute(Checkpoints(CheckpointsGeometry{a, midOf(trip.m_routes[0]), b}),
                                               m2::PointD::Zero(), false, true, delegate, off);
    RoutesResult offAlt("", 105);
    router.CalculateAlternatives(delegate, offAlt);
    o << ",\"off_stop_code\":\"" << DebugPrint(offCode) << "\"";
    if (off.IsValid())
    {
      auto const st = Analyze(bench, off.GetActive(), sc);
      o << ",\"off_stop_toll_m\":" << st.m_tollM << ",\"off_stop_distance_m\":" << st.m_distanceM;
    }
    // Then removed again: still the picked variant.
    RoutesResult back("", 106);
    router.CalculateRoute(Checkpoints(a, b), m2::PointD::Zero(), false, true, delegate, back);
    RoutesResult backAlt("", 106);
    router.CalculateAlternatives(delegate, backAlt);
    if (back.IsValid())
    {
      auto const st = Analyze(bench, back.GetActive(), sc);
      o << ",\"back_toll_m\":" << st.m_tollM << ",\"back_overlap_v1\":" << Overlap(st, v1);
    }
  }
  o << "}";
  router.ClearState();
  return o.str();
}
#endif

std::string RunJson(RunResult const & r)
{
  std::ostringstream o;
  o.precision(6);
  o << "{\"code\":\"" << DebugPrint(r.m_code) << "\",\"build_s\":" << r.m_buildS << ",\"first_s\":" << r.m_firstS
    << ",\"routes\":[";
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
}  // namespace

int main(int argc, char ** argv)
{
  gflags::ParseCommandLineFlags(&argc, &argv, true);
  CHECK(!FLAGS_scenarios.empty(), ("--scenarios is required"));
  if (!FLAGS_data_path.empty())
    GetPlatform().SetWritableDirForTests(FLAGS_data_path);
  if (!FLAGS_resources_path.empty())
    GetPlatform().SetResourceDir(FLAGS_resources_path);

#ifndef VOLT_BASELINE
  volt::SetLongTripAlternatives(FLAGS_long_trips);
  auto const profile = volt::NavigationProfileFromString(FLAGS_profile);
  CHECK(profile, ("Unknown profile", FLAGS_profile));
  volt::SaveNavigationProfileToSettings(*profile);
  std::string const engine = FLAGS_label.empty() ? "volt-" + FLAGS_profile : FLAGS_label;
#else
  std::string const engine = FLAGS_label.empty() ? "baseline" : FLAGS_label;
#endif

  Bench bench;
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
      if (FLAGS_stop_check)
        o << ",\"stop_check\":" << StopCheckJson(bench, sc);
#endif
    }
    o << ",\"max_rss_kb\":" << MaxRssKb() << ",\"rss_growth_kb\":" << MaxRssKb() - rssBefore << "}";
    std::printf("%s\n", o.str().c_str());
    std::fflush(stdout);
  }
  return 0;
}
