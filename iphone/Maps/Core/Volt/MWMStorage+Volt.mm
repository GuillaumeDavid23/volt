#import "MWMStorage+Volt.h"

#include <CoreApi/Framework.h>

#include "storage/country_info_getter.hpp"

#include "platform/http_client.hpp"

#include "geometry/mercator.hpp"

@implementation MWMStorage (Volt)

- (NSString *)voltMapIdAt:(CLLocationCoordinate2D)coordinate
{
  auto const region = GetFramework().GetCountryInfoGetter().GetRegionCountryId(
      mercator::FromLatLon(coordinate.latitude, coordinate.longitude));
  return GetFramework().GetStorage().IsNode(region) ? @(region.c_str()) : @"";
}

- (BOOL)hasVoltMap:(NSString *)countryId
{
  return GetFramework().GetStorage().IsNode(countryId.UTF8String);
}

- (NSArray<NSString *> *)voltInstalledMaps
{
  auto const & storage = GetFramework().GetStorage();
  NSMutableArray<NSString *> * ids = [NSMutableArray array];
  storage.ForEachCountry([&](platform::CountryFile const & file)
  {
    auto const & id = file.GetName();
    if (storage.IsNode(id) && storage.IsNodeDownloaded(id))
      [ids addObject:@(id.c_str())];
  });
  return ids;
}

- (NSArray<NSString *> *)voltNamesOutsideTheList
{
  auto const & storage = GetFramework().GetStorage();
  NSMutableArray<NSString *> * names = [NSMutableArray array];
  for (auto const & file : storage.GetLocalMapsOutsideTheList())
    [names addObject:@(storage.GetNodeLocalName(file.GetName()).c_str())];
  return names;
}

- (void)setVoltLogin:(NSString *)login key:(NSString *)key
{
  platform::HttpClient::SetServerAuthorization(VOLT_MAPS_BASE_URL, login ? login.UTF8String : "",
                                               key ? key.UTF8String : "");
}

@end
