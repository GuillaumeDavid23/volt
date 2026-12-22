#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/// VoltNav: offline Places and address packs and the national index, the same SQLite files as on Android, read by
/// the core (libs/search/volt) with its own SQLite. Counterpart of PlacesPacks.java: conversions only.
@interface MWMPlacesPacks : NSObject

/// Folder of the installed packs, in Application Support. Created when missing.
+ (NSURL *)directory;

/// Loads every *.sqlite pack of the folder, off the main thread. Logs what is read and what is refused.
+ (void)loadInBackground;

/// Whether the core can read this file as a pack: the check asked by DataPackInstaller.
+ (BOOL)isReadablePackAtPath:(NSString *)path;

@end

NS_ASSUME_NONNULL_END
