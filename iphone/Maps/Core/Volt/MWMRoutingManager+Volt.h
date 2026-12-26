#import "MWMRoutingManager.h"

#import <CoreLocation/CoreLocation.h>

NS_ASSUME_NONNULL_BEGIN

/// What is left of the guidance: kilometres as displayed, which the shared code refines with the share driven.
typedef struct
{
  double km;
  double seconds;
  double completionPercent;
} VoltRemaining;

/// What the marker of the vehicle can fill up with: same order as df::VehicleEnergy.
typedef NS_ENUM(NSInteger, VoltVehicleEnergy) {
  VoltVehicleEnergyUnknown,
  VoltVehicleEnergyElectric,
  VoltVehicleEnergyThermal,
  VoltVehicleEnergyHybrid
};

/// VoltNav: conversions only, as the JNI of Android.
@interface MWMRoutingManager (Volt)

/// Doubles: latitude, longitude, distance (m), time (s) and altitude (m, NaN when unknown) of each point of the car
/// route shown or followed. Nil without one.
@property(nonatomic, readonly, nullable) NSData * voltEnergyProfile;
/// Zeros without guidance.
@property(nonatomic, readonly) VoltRemaining voltRemaining;

/// Numbers of the intermediate points already passed.
@property(nonatomic, readonly) NSIndexSet * voltPassedStops;

- (void)removeVoltStopAtIndex:(NSInteger)index;
/// Shown as any other stop, its name and its charge beside it.
- (void)addVoltStopAt:(CLLocationCoordinate2D)coordinate title:(NSString *)title subtitle:(NSString *)subtitle;

/// Real road access from the route to chargers: |points| are doubles, latitude, longitude and distance on the route (m)
/// of each. Zero without a car route. The answer is taken with takeVoltAccess:.
- (uint64_t)requestVoltAccess:(NSData *)points budget:(NSTimeInterval)seconds;
/// Doubles: status, detour (s) and detour (m) of each charger. Nil when the router has not answered within |seconds|.
/// Not on the main thread, which it would block.
- (nullable NSData *)takeVoltAccess:(uint64_t)request wait:(NSTimeInterval)seconds;

/// The destination of a route to a place known by its coordinates.
+ (MWMRoutePoint *)voltDestinationAt:(CLLocationCoordinate2D)coordinate title:(NSString *)title;
/// Nil without an address there on the maps of the phone.
+ (nullable NSString *)voltAddressAt:(CLLocationCoordinate2D)coordinate NS_SWIFT_NAME(voltAddress(at:));

/// The routes proposed for the car trip: see PhoneMap.kt for the figures and the order. Nil without a route.
@property(nonatomic, readonly, nullable) NSData * voltVariants;
/// The same figures for the route built, through its stops.
@property(nonatomic, readonly, nullable) NSData * voltBuiltRoute;
@property(nonatomic, readonly) NSArray<NSArray<NSString *> *> * voltVariantRoads;
/// As voltEnergyProfile.
- (nullable NSData *)voltVariantProfileAtIndex:(NSInteger)index;
- (BOOL)selectVoltVariantAtIndex:(NSInteger)index;
/// Called on the main thread when the search of other routes is over.
- (void)setOnVoltVariantsReady:(void (^)(void))callback;

/// The points of the route on disk, whatever its state.
- (void)saveVoltRoute;
/// Puts them back, without building. No when there is nothing to put back.
- (BOOL)loadVoltRoute;
/// Whether the map knows the position, without which no route is built from it.
@property(nonatomic, readonly) BOOL hasVoltPosition;
@property(nonatomic, readonly) BOOL isVoltRouteBuilding;

- (void)setVoltVehicleEnergy:(VoltVehicleEnergy)energy;

@end

NS_ASSUME_NONNULL_END
