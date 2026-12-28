package app.organicmaps.car.screens;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import app.organicmaps.car.R;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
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

  /// @return an action titled "62 %" (or "62 % → 18 %", "→ ⚠ −12 %", "→ ⚡" on a route) that opens the vehicle
  /// screen. Without battery data: null on a route, else a title that invites to enter the level.
  /// @param withArrival false when the arrival is already shown elsewhere: the current level only.
  /// A vehicle without a battery to charge only gets its name's screen, away from guidance.
  @Nullable
  static Action createBatteryAction(@NonNull BaseMapScreen screen, @NonNull Renderer renderer,
                                    @Nullable RoutingInfo info, boolean withArrival)
  {
    final CarContext context = screen.getCarContext();
    final VoltCarVehicle.Source source = VoltCarVehicle.get();
    if (!VoltCarVehicle.hasBattery())
      return info == null ? openVehicle(screen, renderer, source, context.getString(R.string.volt_car_vehicle),
                                        R.drawable.ic_volt_car_vehicle)
                          : null;
    final boolean onRoute = withArrival && info != null && info.distToTarget != null && info.distToTarget.isValid();
    // One read of the vehicle state for the level, its tag and the arrival estimate.
    final VehicleTelemetry telemetry =
        onRoute
            ? VoltVehicle.snapshot(VoltVehicle.remainingKm(toKm(info.distToTarget), info.completionPercent),
                                   (double) info.totalTimeInSeconds, chargingStopsAhead(), System.currentTimeMillis())
            : VoltVehicle.snapshot();
    String label = VoltVehicle.shortLabel(telemetry);
    if (label == null && info == null && source != null)
      label = context.getString(R.string.volt_car_battery_unknown);
    if (label == null)
      return null;
    // During guidance the strip has four actions: with two figures in this title, no room for an icon.
    return openVehicle(screen, renderer, source, label,
                       info == null || !withArrival ? R.drawable.ic_volt_car_battery : 0);
  }

  @NonNull
  private static Action openVehicle(@NonNull BaseMapScreen screen, @NonNull Renderer renderer,
                                    @Nullable VoltCarVehicle.Source source, @NonNull String title,
                                    @DrawableRes int icon)
  {
    final CarContext context = screen.getCarContext();
    final Action.Builder action = new Action.Builder().setTitle(title);
    if (icon != 0)
      action.setIcon(VoltCarIcons.tinted(context, icon, CarColor.DEFAULT));
    return action
        .setOnClickListener(() -> {
          if (source == null)
            CarToast.makeText(context, rangeText(context), CarToast.LENGTH_LONG).show();
          else if (screen.getScreenManager().getTop() == screen) // Details in UiHelpers.createSettingsAction()
            screen.getScreenManager().push(
                new VoltCarVehicleScreen(context, screen.getOrganicMapsContext(), renderer, source));
        })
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
  static String rangeText(@NonNull CarContext context)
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
