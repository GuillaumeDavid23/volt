#import "MWMRoutingManager+Volt.h"

#include <CoreApi/Framework.h>

#include "routing/routing_options.hpp"
#include "routing/volt_route_profile.hpp"

#include "geometry/mercator.hpp"

#include <limits>
#include <vector>

static_assert(static_cast<int>(df::VehicleEnergy::Electric) == VoltVehicleEnergyElectric);
static_assert(static_cast<int>(df::VehicleEnergy::Thermal) == VoltVehicleEnergyThermal);
static_assert(static_cast<int>(df::VehicleEnergy::Hybrid) == VoltVehicleEnergyHybrid);

@implementation MWMRoutingManager (Volt)

- (NSData *)voltEnergyProfile
{
  auto const & rm = GetFramework().GetRoutingManager();
  auto const & session = rm.RoutingSession();
  if (rm.IsFollowingTrack() || rm.GetRouter() != routing::RouterType::Vehicle || !session.IsRouteValid())
    return nil;
  auto const profile = routing::volt::GetRouteEnergyProfile(*session.GetRoute());
  std::vector<double> values;
  values.reserve(profile.size() * 5);
  for (auto const & p : profile)
  {
    values.insert(values.end(), {p.m_latLon.m_lat, p.m_latLon.m_lon, p.m_distM, p.m_timeS,
                                 p.m_altM.value_or(std::numeric_limits<double>::quiet_NaN())});
  }
  return [NSData dataWithBytes:values.data() length:values.size() * sizeof(double)];
}

- (VoltRemaining)voltRemaining
{
  routing::FollowingInfo info;
  GetFramework().GetRoutingManager().GetRouteFollowingInfo(info);
  if (!info.IsValid())
    return {};
  auto const km = info.m_distToTarget.To(platform::Distance::Units::Kilometers).GetDistance();
  return {km, static_cast<double>(info.m_time), info.m_completionPercent};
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
  RouteMarkData point;
  point.m_pointType = RouteMarkType::Intermediate;
  point.m_position = mercator::FromLatLon(coordinate.latitude, coordinate.longitude);
  point.m_title = title.UTF8String;
  point.m_subTitle = subtitle.UTF8String;
  GetFramework().GetRoutingManager().AddRoutePoint(std::move(point),
                                                   routing::RoutingOptions::LoadRouteOptimizationFromSettings());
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

- (void)setVoltVehicleEnergy:(VoltVehicleEnergy)energy
{
  GetFramework().GetRoutingManager().SetVehicleEnergy(static_cast<df::VehicleEnergy>(energy));
}

@end
