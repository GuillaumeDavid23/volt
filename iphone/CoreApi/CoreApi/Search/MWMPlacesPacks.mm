#import "MWMPlacesPacks.h"

#include "search/volt/addresses.hpp"
#include "search/volt/national_index.hpp"
#include "search/volt/places.hpp"

#include "base/logging.hpp"

#include <optional>
#include <string>

#include <sqlite3.h>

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

+ (void)reloadAll:(BOOL)all
{
  auto & places = search::volt::PlacesIndex::Instance();
  auto & addresses = search::volt::AddressIndex::Instance();
  auto & areas = search::volt::NationalIndex::Instance();
  places.Clear();
  addresses.Clear();
  areas.Clear();
  std::string const path = [self directory].path.UTF8String;
  auto count = areas.LoadDirectory(path);
  if (all)
    count += places.LoadDirectory(path) + addresses.LoadDirectory(path);
  LOG(LINFO, ("Offline search packs loaded:", count));
#ifdef DEBUG
  // The iOS workflow asks a few searches: opening a pack does not read its FTS5 tables, a search does.
  NSString * checks = NSProcessInfo.processInfo.environment[@"VOLT_SEARCH_CHECK"];
  for (NSString * query in [checks componentsSeparatedByString:@","])
    for (auto const & p : places.Search(query.UTF8String, std::nullopt, 1))
      LOG(LINFO, ("Search check:", query.UTF8String, "->", p.m_place.m_name));
#endif
}

+ (NSString *)describePackAtPath:(NSString *)path
{
  std::string const file = path.UTF8String;
  auto const describe = [&file](std::string const & region, size_t count, std::string const & date,
                                std::string const & attribution, std::string const & kind)
  {
    char constexpr kSep = '\x1f';
    return @(
        (region + kSep + std::to_string(count) + kSep + date + kSep + attribution + kSep + file + kSep + kind).c_str());
  };
  if (auto const p = search::volt::AddressPack::Open(file))
    return describe(p->GetRegion(), p->GetAddressesCount(), p->GetSourceDate(), p->GetAttribution(), "addresses");
  if (auto const index = search::volt::NationalIndex::Inspect(file))
    return describe(index->m_country, index->m_names, index->m_generated, index->m_attribution, "places-index");
  if (auto const p = search::volt::Pack::Open(file))
    return describe(p->GetRegion(), p->GetPlacesCount(), p->GetGenerated(), p->GetAttribution(), p->GetKind());
  return nil;
}

+ (NSString *)metaForKey:(NSString *)key ofPackAtPath:(NSString *)path
{
  sqlite3 * db = nullptr;
  sqlite3_stmt * row = nullptr;
  NSString * value = nil;
  if (sqlite3_open_v2(path.UTF8String, &db, SQLITE_OPEN_READONLY, nullptr) == SQLITE_OK &&
      sqlite3_prepare_v2(db, "SELECT value FROM meta WHERE key = ?", -1, &row, nullptr) == SQLITE_OK &&
      sqlite3_bind_text(row, 1, key.UTF8String, -1, SQLITE_TRANSIENT) == SQLITE_OK && sqlite3_step(row) == SQLITE_ROW)
  {
    if (auto const text = reinterpret_cast<char const *>(sqlite3_column_text(row, 0)))
      value = [@(text) stringByTrimmingCharactersInSet:[NSCharacterSet characterSetWithCharactersInString:@"\""]];
  }
  sqlite3_finalize(row);
  sqlite3_close(db);
  return value.length > 0 ? value : nil;
}

@end
