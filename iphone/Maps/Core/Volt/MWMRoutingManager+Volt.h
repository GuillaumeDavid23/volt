#import "MWMRoutingManager.h"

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

- (void)setVoltVehicleEnergy:(VoltVehicleEnergy)energy;

@end

NS_ASSUME_NONNULL_END
