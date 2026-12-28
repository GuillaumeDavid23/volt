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
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.util.Distance;
import fr.hexoria.volt.ev.VehicleTelemetry;
import fr.hexoria.volt.ev.VoltVehicle;

/// Volt battery information for Android Auto action strips.
final class VoltCarUi
{
  private VoltCarUi() {}

  /// @return an action titled "62 %", the level now, that corrects it or opens the vehicle screen when it cannot.
  /// Without battery data, a title that invites to enter the level.
  /// A vehicle without a battery to charge only gets its name's screen, away from guidance.
  @Nullable
  static Action createBatteryAction(@NonNull BaseMapScreen screen, @NonNull Renderer renderer, boolean guiding)
  {
    final CarContext context = screen.getCarContext();
    final VoltCarVehicle.Source source = VoltCarVehicle.get();
    if (!VoltCarVehicle.hasBattery())
      return guiding ? null
                     : openVehicle(screen, renderer, source, context.getString(R.string.volt_car_vehicle),
                                   R.drawable.ic_volt_car_vehicle);
    final VehicleTelemetry telemetry = VoltVehicle.shown();
    String label = VoltVehicle.levelLabel(telemetry);
    // The pencil of a level typed or estimated is in the icon: the host draws « ✎ » as an emoji.
    final int icon = label == null || VoltVehicle.isMeasured(telemetry) ? R.drawable.ic_volt_car_battery
                                                                        : R.drawable.ic_volt_car_battery_typed;
    if (label == null && source != null)
      label = context.getString(R.string.volt_car_battery_unknown);
    return label == null ? null : openVehicle(screen, renderer, source, label, icon);
  }

  @NonNull
  private static Action openVehicle(@NonNull BaseMapScreen screen, @NonNull Renderer renderer,
                                    @Nullable VoltCarVehicle.Source source, @NonNull String title,
                                    @DrawableRes int icon)
  {
    final CarContext context = screen.getCarContext();
    return new Action.Builder()
        .setTitle(title)
        .setIcon(VoltCarIcons.tinted(context, icon, CarColor.DEFAULT))
        .setOnClickListener(() -> {
          if (source == null)
            CarToast.makeText(context, rangeText(context), CarToast.LENGTH_LONG).show();
          else if (screen.getScreenManager().getTop() == screen) // Details in UiHelpers.createSettingsAction()
            screen.getScreenManager().push(VoltCarVehicleScreen.fromBattery(screen, renderer, source));
        })
        .build();
  }

  @NonNull
  static String rangeText(@NonNull CarContext context)
  {
    final Double range = VoltVehicle.shown().getRangeKm();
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
