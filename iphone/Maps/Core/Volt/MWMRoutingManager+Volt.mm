#import "MWMRoutingManager+Volt.h"

#include <CoreApi/Framework.h>

#include "map/traffic_event_mark.hpp"

#include "routing/route_speed_cameras.hpp"
#include "routing/routing_options.hpp"
#include "routing/volt_closures.hpp"
#include "routing/volt_route_profile.hpp"
#include "routing/volt_stops.hpp"
#include "routing/volt_weighting.hpp"

#include "storage/country_info_getter.hpp"

#include "geometry/mercator.hpp"

#include "platform/platform.hpp"
#include "platform/settings.hpp"

#include <ctime>
#include <limits>
#include <memory>
#include <optional>
#include <string>
#include <vector>

static_assert(static_cast<int>(df::VehicleEnergy::Electric) == VoltVehicleEnergyElectric);
static_assert(static_cast<int>(df::VehicleEnergy::Thermal) == VoltVehicleEnergyThermal);
static_assert(static_cast<int>(df::VehicleEnergy::Hybrid) == VoltVehicleEnergyHybrid);
static_assert(static_cast<int>(RoutingManager::VoltStopStatus::Building) == VoltStopStatusBuilding);
static_assert(static_cast<int>(RoutingManager::VoltStopStatus::Added) == VoltStopStatusAdded);
static_assert(static_cast<int>(RoutingManager::VoltStopStatus::Failed) == VoltStopStatusFailed);

namespace
{
RouteMarkData MakeStop(CLLocationCoordinate2D coordinate, NSString * title, NSString * subtitle)
{
  RouteMarkData point;
  point.m_pointType = RouteMarkType::Intermediate;
  point.m_position = mercator::FromLatLon(coordinate.latitude, coordinate.longitude);
  point.m_title = title.UTF8String;
  point.m_subTitle = subtitle.UTF8String;
  return point;
}

NSData * ToData(std::vector<double> const & values)
{
  return [NSData dataWithBytes:values.data() length:values.size() * sizeof(double)];
}

NSData * ToProfile(routing::Route const & route)
{
  auto const profile = routing::volt::GetRouteEnergyProfile(route);
  std::vector<double> values;
  values.reserve(profile.size() * 5);
  for (auto const & p : profile)
  {
    values.insert(values.end(), {p.m_latLon.m_lat, p.m_latLon.m_lon, p.m_distM, p.m_timeS,
                                 p.m_altM.value_or(std::numeric_limits<double>::quiet_NaN())});
  }
  return ToData(values);
}

void AddFigures(std::vector<double> & values, bool isActive, routing::volt::RouteSummary const & s)
{
  values.insert(values.end(), {isActive ? 1.0 : 0.0, s.m_distanceM, s.m_timeS, s.m_tollM, s.m_motorwayM});
}

/// As GetVoltVariants of the JNI: the routes of the trip, kept while VoltNav's chargers are on the way.
std::shared_ptr<routing::RoutesResult const> GetVariants()
{
  auto const & manager = GetFramework().GetRoutingManager();
  auto const & session = manager.RoutingSession();
  auto const shown = session.GetLastResult();
  if (!session.IsRouteValid() || !shown || !shown->IsValid())
    return nullptr;
  auto const trip = manager.GetTripVariants();
  return trip && trip->IsValid() ? trip : shown;
}

/// Index in the result of the |ordinal|-th valid route.
std::optional<size_t> VariantIndex(routing::RoutesResult const & result, NSInteger ordinal)
{
  for (size_t i = 0; i < result.m_routes.size(); ++i)
    if (result.m_routes[i].IsValid() && ordinal-- == 0)
      return i;
  return {};
}

NSArray<NSString *> * ToStrings(std::vector<std::string> const & values)
{
  NSMutableArray<NSString *> * strings = [NSMutableArray arrayWithCapacity:values.size()];
  for (auto const & value : values)
    if (NSString * string = @(value.c_str()))
      [strings addObject:string];
  return strings;
}
}  // namespace

@implementation VoltTrafficMark
{
@public
  TrafficEvent _event;
}

- (instancetype)initWithCoordinate:(CLLocationCoordinate2D)coordinate
                              kind:(NSInteger)kind
                             state:(NSInteger)state
                         isOnRoute:(BOOL)isOnRoute
                             title:(NSString *)title
                          subtitle:(NSString *)subtitle
{
  self = [super init];
  if (self)
  {
    _event = {mercator::FromLatLon(coordinate.latitude, coordinate.longitude),
              static_cast<TrafficEvent::Kind>(kind),
              static_cast<TrafficEvent::State>(state),
              static_cast<bool>(isOnRoute),
              title.UTF8String,
              subtitle.UTF8String};
  }
  return self;
}

@end

@implementation MWMRoutingManager (Volt)

- (NSData *)voltEnergyProfile
{
  auto const & rm = GetFramework().GetRoutingManager();
  auto const & session = rm.RoutingSession();
  if (rm.IsFollowingTrack() || rm.GetRouter() != routing::RouterType::Vehicle || !session.IsRouteValid())
    return nil;
  return ToProfile(*session.GetRoute());
}

- (NSData *)voltVariants
{
  auto const result = GetVariants();
  if (!result)
    return nil;
  std::vector<double> values;
  for (size_t i = 0; i < result->m_routes.size(); ++i)
    if (result->m_routes[i].IsValid())
      AddFigures(values, i == result->m_activeIdx, routing::volt::GetRouteSummary(result->m_routes[i]));
  return ToData(values);
}

- (NSData *)voltBuiltRoute
{
  auto const & session = GetFramework().GetRoutingManager().RoutingSession();
  if (!session.IsRouteValid())
    return nil;
  std::vector<double> values;
  AddFigures(values, true, routing::volt::GetRouteSummary(*session.GetRoute()));
  return ToData(values);
}

- (NSArray<NSArray<NSString *> *> *)voltVariantRoads
{
  auto const result = GetVariants();
  if (!result)
    return @[];
  std::vector<std::vector<routing::volt::RoadLength>> lengths;
  for (auto const & route : result->m_routes)
    if (route.IsValid())
      lengths.push_back(routing::volt::GetRoadLengths(route));
  NSMutableArray<NSArray<NSString *> *> * roads = [NSMutableArray array];
  for (auto const & names : routing::volt::GetTellingRoads(lengths))
  {
    NSMutableArray<NSString *> * telling = [NSMutableArray array];
    for (auto const & name : names)
      [telling addObject:@(name.c_str())];
    [roads addObject:telling];
  }
  return roads;
}

- (NSData *)voltVariantProfileAtIndex:(NSInteger)index
{
  auto const result = GetVariants();
  auto const i = result ? VariantIndex(*result, index) : std::nullopt;
  return i ? ToProfile(routing::Route(result->m_routes[*i])) : nil;
}

- (BOOL)selectVoltVariantAtIndex:(NSInteger)index
{
  auto const result = GetVariants();
  auto const i = result ? VariantIndex(*result, index) : std::nullopt;
  if (!i)
    return NO;
  auto & manager = GetFramework().GetRoutingManager();
  return result == manager.GetTripVariants() ? manager.SelectTripVariant(*i) : manager.SwapActiveAlternative(*i);
}

- (void)setOnVoltVariantsReady:(void (^)(void))callback
{
  GetFramework().GetRoutingManager().SetTripVariantsListener([callback](uint64_t, size_t) { callback(); });
}

- (VoltRemaining)voltRemaining
{
  routing::FollowingInfo info;
  GetFramework().GetRoutingManager().GetRouteFollowingInfo(info);
  if (!info.IsValid())
    return {};
  auto const km = info.m_distToTarget.To(platform::Distance::Units::Kilometers).GetDistance();
  // Of the current route: the percentage of the engine also counts what was driven before a reroute.
  auto const total = GetFramework().GetRoutingManager().RoutingSession().GetRoute()->GetTotalDistanceMeters();
  auto const percent = total > 0 ? 100.0 * self.voltPassedMeters / total : 0.0;
  return {km, static_cast<double>(info.m_time), percent};
}

- (NSIndexSet *)voltPassedStops
{
  NSMutableIndexSet * passed = [NSMutableIndexSet indexSet];
  for (auto const & point : GetFramework().GetRoutingManager().GetRoutePoints())
    if (point.m_pointType == RouteMarkType::Intermediate && point.m_isPassed)
      [passed addIndex:point.m_intermediateIndex];
  return [passed copy];
}

- (void)removeVoltStopAtIndex:(NSInteger)index
{
  GetFramework().GetRoutingManager().RemoveRoutePoint(RouteMarkType::Intermediate, static_cast<size_t>(index));
}

- (void)addVoltStopAt:(CLLocationCoordinate2D)coordinate title:(NSString *)title subtitle:(NSString *)subtitle
{
  GetFramework().GetRoutingManager().AddRoutePoint(MakeStop(coordinate, title, subtitle),
                                                   routing::RoutingOptions::LoadRouteOptimizationFromSettings());
}

- (BOOL)addVoltStopWhileDrivingAt:(CLLocationCoordinate2D)coordinate
                            title:(NSString *)title
                         subtitle:(NSString *)subtitle
                            place:(NSInteger)place
{
  return GetFramework().GetRoutingManager().AddVoltStopWhileFollowing(MakeStop(coordinate, title, subtitle),
                                                                      static_cast<size_t>(place));
}

- (VoltStopStatus)voltStopStatus
{
  return static_cast<VoltStopStatus>(GetFramework().GetRoutingManager().GetVoltStopStatus());
}

+ (MWMRoutePoint *)voltDestinationAt:(CLLocationCoordinate2D)coordinate title:(NSString *)title
{
  auto const point = mercator::FromLatLon(coordinate.latitude, coordinate.longitude);
  return [[MWMRoutePoint alloc] initWithCGPoint:CGPointMake(point.x, point.y)
                                          title:title
                                       subtitle:nil
                                           type:MWMRoutePointTypeFinish
                              intermediateIndex:0];
}

+ (NSString *)voltAddressAt:(CLLocationCoordinate2D)coordinate
{
  auto const point = mercator::FromLatLon(coordinate.latitude, coordinate.longitude);
  auto const address = GetFramework().GetAddressAtPoint(point).FormatAddress();
  return address.empty() ? nil : @(address.c_str());
}

- (uint64_t)requestVoltAccess:(NSData *)points budget:(NSTimeInterval)seconds
{
  auto const values = static_cast<double const *>(points.bytes);
  size_t const count = points.length / sizeof(double) / 3;
  std::vector<RoutingManager::VoltAccessPoint> asked;
  asked.reserve(count);
  for (size_t i = 0; i < count; ++i)
    asked.push_back({ms::LatLon(values[3 * i], values[3 * i + 1]), values[3 * i + 2]});
  return GetFramework().GetRoutingManager().RequestVoltAccess(asked, seconds);
}

- (NSData *)takeVoltAccess:(uint64_t)request wait:(NSTimeInterval)seconds
{
  auto const results = GetFramework().GetRoutingManager().TakeVoltAccess(request, seconds);
  if (!results)
    return nil;
  std::vector<double> values;
  values.reserve(results->size() * 3);
  for (auto const & r : *results)
    values.insert(values.end(), {static_cast<double>(r.m_status), r.m_detourS, r.m_toM + r.m_backM - r.m_directM});
  return [NSData dataWithBytes:values.data() length:values.size() * sizeof(double)];
}

- (void)saveVoltRoute
{
  GetFramework().GetRoutingManager().SaveRoutePoints();
}

- (BOOL)loadVoltRoute
{
  return GetFramework().GetRoutingManager().LoadRoutePoints();
}

- (BOOL)hasVoltPosition
{
  return GetFramework().GetBookmarkManager().MyPositionMark().HasPosition();
}

- (BOOL)isVoltRouteBuilding
{
  return GetFramework().GetRoutingManager().IsRouteBuilding();
}

- (void)setVoltVehicleEnergy:(VoltVehicleEnergy)energy
{
  GetFramework().GetRoutingManager().SetVehicleEnergy(static_cast<df::VehicleEnergy>(energy));
}

- (double)voltPassedMeters
{
  auto const & session = GetFramework().GetRoutingManager().RoutingSession();
  return session.IsRouteValid() ? session.GetRoute()->GetCurrentDistanceFromBeginMeters() : -1.0;
}

- (double)voltMetersToTurn
{
  routing::FollowingInfo info;
  GetFramework().GetRoutingManager().GetRouteFollowingInfo(info);
  return info.IsValid() ? info.m_distToTurn.To(platform::Distance::Units::Meters).GetDistance() : -1.0;
}

- (double)voltSpeedLimit
{
  routing::FollowingInfo info;
  GetFramework().GetRoutingManager().GetRouteFollowingInfo(info);
  return info.IsValid() ? info.m_speedLimitMps : -1.0;
}

- (NSData *)voltRouteCameras
{
  auto const & session = GetFramework().GetRoutingManager().RoutingSession();
  if (!session.IsRouteValid())
    return nil;
  std::vector<double> values;
  for (auto const & camera : routing::GetRouteSpeedCameras(*session.GetRoute(), std::time(nullptr)))
  {
    values.insert(values.end(),
                  {camera.m_distFromBeginM, camera.m_latLon.m_lat, camera.m_latLon.m_lon, camera.m_motorway ? 1.0 : 0.0,
                   camera.m_roadLimitKmH.value_or(std::numeric_limits<double>::quiet_NaN())});
  }
  return ToData(values);
}

- (NSString *)voltMapAt:(CLLocationCoordinate2D)coordinate
{
  auto const region = GetFramework().GetCountryInfoGetter().GetRegionCountryId(
      mercator::FromLatLon(coordinate.latitude, coordinate.longitude));
  return region.empty() ? nil : @(region.c_str());
}

- (void)showVoltTraffic:(NSArray<VoltTrafficMark *> *)marks
{
  std::vector<TrafficEvent> events;
  events.reserve(marks.count);
  for (VoltTrafficMark * mark in marks)
    events.push_back(mark->_event);
  GetFramework().SetTrafficEvents(std::move(events));
}

- (NSArray<NSString *> *)voltAvoidedClosures
{
  auto const & session = GetFramework().GetRoutingManager().RoutingSession();
  return session.IsRouteValid() ? ToStrings(session.GetRoute()->GetVoltAvoidedClosures()) : @[];
}

- (NSArray<NSString *> *)voltCarRoadsFrom:(CLLocationCoordinate2D)from
                                       to:(CLLocationCoordinate2D)to
                                   margin:(double)margin
{
  m2::RectD rect;
  rect.Add(mercator::FromLatLon(from.latitude, from.longitude));
  rect.Add(mercator::FromLatLon(to.latitude, to.longitude));
  rect.Inflate(mercator::MetersToMercator(margin), mercator::MetersToMercator(margin));
  std::vector<std::string> lines;
  routing::volt::ForEachCarRoadLine(GetFramework().GetDataSource(), rect,
                                    [&lines](std::string const & line) { lines.push_back(line); });
  return ToStrings(lines);
}

- (NSString *)voltWritableFolder
{
  return @(GetPlatform().WritableDir().c_str());
}

- (BOOL)avoidsVoltMinorRoads
{
  return routing::volt::LoadAvoidMinorRoadsFromSettings();
}

- (void)setAvoidsVoltMinorRoads:(BOOL)avoids
{
  settings::Set(routing::volt::kAvoidMinorRoadsSetting, static_cast<bool>(avoids));
}

- (CLLocationCoordinate2D)voltMapCenter
{
  auto const center = mercator::ToLatLon(GetFramework().GetViewportCenter());
  return CLLocationCoordinate2DMake(center.m_lat, center.m_lon);
}

@end
