#import "MWMRoutingManager+Volt.h"

#include <CoreApi/Framework.h>

#include "routing/volt_route_profile.hpp"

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

- (void)setVoltVehicleEnergy:(VoltVehicleEnergy)energy
{
  GetFramework().GetRoutingManager().SetVehicleEnergy(static_cast<df::VehicleEnergy>(energy));
}

@end
