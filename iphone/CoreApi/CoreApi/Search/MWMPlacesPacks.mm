#import "MWMPlacesPacks.h"

#include "search/volt/addresses.hpp"
#include "search/volt/national_index.hpp"
#include "search/volt/places.hpp"

#include "base/logging.hpp"

#include <optional>
#include <string>

@implementation MWMPlacesPacks

+ (NSURL *)directory
{
  NSFileManager * files = NSFileManager.defaultManager;
  NSURL * support = [files URLsForDirectory:NSApplicationSupportDirectory inDomains:NSUserDomainMask].firstObject;
  NSURL * directory = [support URLByAppendingPathComponent:@"places" isDirectory:YES];
  NSError * error = nil;
  if (![files createDirectoryAtURL:directory withIntermediateDirectories:YES attributes:nil error:&error])
    LOG(LWARNING, ("Cannot create the packs folder:", error.localizedDescription.UTF8String));
  // Packs are downloaded again, never restored from a backup.
  [directory setResourceValue:@YES forKey:NSURLIsExcludedFromBackupKey error:nil];
  return directory;
}

+ (void)loadInBackground
{
  dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
    std::string const path = [self directory].path.UTF8String;
    auto const count = search::volt::PlacesIndex::Instance().LoadDirectory(path) +
                       search::volt::AddressIndex::Instance().LoadDirectory(path) +
                       search::volt::NationalIndex::Instance().LoadDirectory(path);
    LOG(LINFO, ("Offline search packs loaded:", count));
#ifdef DEBUG
    // The iOS workflow asks a few searches: opening a pack does not read its FTS5 tables, a search does.
    NSString * checks = NSProcessInfo.processInfo.environment[@"VOLT_SEARCH_CHECK"];
    for (NSString * query in [checks componentsSeparatedByString:@","])
      for (auto const & p : search::volt::PlacesIndex::Instance().Search(query.UTF8String, std::nullopt, 1))
        LOG(LINFO, ("Search check:", query.UTF8String, "->", p.m_place.m_name));
#endif
  });
}

+ (BOOL)isReadablePackAtPath:(NSString *)path
{
  std::string const file = path.UTF8String;
  return search::volt::Pack::Open(file) != nullptr || search::volt::AddressPack::Open(file) != nullptr ||
         search::volt::NationalIndex::Inspect(file).has_value();
}

@end
