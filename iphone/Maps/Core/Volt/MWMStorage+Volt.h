#import <CoreApi/MWMStorage.h>

#import <CoreLocation/CoreLocation.h>

NS_ASSUME_NONNULL_BEGIN

/// VoltNav: conversions only, as the JNI of Android.
@interface MWMStorage (Volt)

/// The id of the map there, empty at sea or when the list does not have it.
- (NSString *)voltMapIdAt:(CLLocationCoordinate2D)coordinate NS_SWIFT_NAME(voltMapId(at:));
/// Whether the list has this map: attributesForCountry: only takes those.
- (BOOL)hasVoltMap:(NSString *)countryId;
/// Ids of the maps on the phone, without the map of the world.
@property(nonatomic, readonly) NSArray<NSString *> * voltInstalledMaps;
/// Names of the maps on the phone that the list no longer offers.
@property(nonatomic, readonly) NSArray<NSString *> * voltNamesOutsideTheList;
/// The access to the private files of the map server, sent to it alone. Nil for none.
- (void)setVoltLogin:(nullable NSString *)login key:(nullable NSString *)key;

@end

NS_ASSUME_NONNULL_END
