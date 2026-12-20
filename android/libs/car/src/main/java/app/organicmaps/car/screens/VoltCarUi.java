package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.model.Action;
import app.organicmaps.car.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.util.Distance;
import fr.hexoria.volt.ev.ChargingStopMarks;
import fr.hexoria.volt.ev.VehicleTelemetry;
import fr.hexoria.volt.ev.VoltVehicle;

/// Volt battery information for Android Auto action strips.
final class VoltCarUi
{
  private VoltCarUi() {}

  /// @return an action titled "62 %" (or "62 % → 18 %", "→ ⚠ −12 %", "→ ⚡" on a route), null without battery data.
  @Nullable
  static Action createBatteryAction(@NonNull CarContext context, @Nullable RoutingInfo info)
  {
    final boolean onRoute = info != null && info.distToTarget != null && info.distToTarget.isValid();
    // One read of the vehicle state for the level, its tag and the arrival estimate.
    final VehicleTelemetry telemetry =
        onRoute ? VoltVehicle.snapshot(VoltVehicle.remainingKm(toKm(info.distToTarget), info.completionPercent),
                                       (double) info.totalTimeInSeconds, chargingStopsAhead(),
                                       System.currentTimeMillis())
                : VoltVehicle.snapshot();
    final String label = VoltVehicle.shortLabel(telemetry);
    if (label == null)
      return null;
    return new Action.Builder()
        .setTitle(label)
        .setOnClickListener(() -> CarToast.makeText(context, rangeText(context), CarToast.LENGTH_LONG).show())
        .build();
  }

  /// True while a charging stop added by Volt is still ahead: the arrival SoC then depends on charging.
  private static boolean chargingStopsAhead()
  {
    for (RouteMarkData point : Framework.nativeGetRoutePoints())
    {
      if (point.mPointType == RouteMarkType.Intermediate && !point.mIsPassed
          && ChargingStopMarks.isChargingStop(point.mTitle))
        return true;
    }
    return false;
  }

  @NonNull
  private static String rangeText(@NonNull CarContext context)
  {
    final Double range = VoltVehicle.snapshot().getRangeKm();
    if (range == null)
      return context.getString(R.string.volt_battery_data_unavailable);
    return context.getString(R.string.volt_estimated_range, Math.round(range));
  }

  @VisibleForTesting
  static double toKm(@NonNull Distance distance)
  {
    return switch (distance.mUnits)
    {
      case Meters -> distance.mDistance / 1000.0;
      case Kilometers -> distance.mDistance;
      case Feet -> distance.mDistance * 0.0003048;
      case Miles -> distance.mDistance * 1.609344;
    };
  }
}
