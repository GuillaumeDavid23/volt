#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/// VoltNav: offline Places and address packs and the national index, the same SQLite files as on Android, read by
/// the core (libs/search/volt) with its own SQLite. Counterpart of PlacesPacks.java: conversions only.
@interface MWMPlacesPacks : NSObject

/// Folder of the installed packs, in Application Support. Created when missing.
+ (NSURL *)directory;

/// Reads the packs of the folder again, or its national index alone. Off the main thread. Logs what is read.
+ (void)reloadAll:(BOOL)all NS_SWIFT_NAME(reload(all:));

/// What the core reads in this pack, as nativeInspect on Android: region, count, date, attribution, path and kind,
/// separated by U+001F. Nil when it cannot.
+ (nullable NSString *)describePackAtPath:(NSString *)path;

/// A value of the meta table of a pack, without the quotes of JSON.
+ (nullable NSString *)metaForKey:(NSString *)key ofPackAtPath:(NSString *)path;

@end

NS_ASSUME_NONNULL_END
