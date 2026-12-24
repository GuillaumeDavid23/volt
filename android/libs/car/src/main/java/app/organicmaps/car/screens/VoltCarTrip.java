package app.organicmaps.car.screens;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarText;
import app.organicmaps.car.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.ChargingStopMarks;
import fr.hexoria.volt.ev.RouteCorridor;
import fr.hexoria.volt.ev.RouteProfileCache;
import fr.hexoria.volt.ev.VehicleTelemetry;
import fr.hexoria.volt.ev.VoltVehicle;
import fr.hexoria.volt.ev.nav.NavDisplay;
import fr.hexoria.volt.ev.nav.NextStop;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/// Volt text next to the arrival time in the Android Auto navigation template (TravelEstimate trip text):
/// the next charging stop planned by Volt, or the estimated battery at the destination. Reads VoltVehicle, the same
/// battery state as the phone.
final class VoltCarTrip
{
  // Counts route builds (reroutes and added stops included), whichever screen owns the routing container.
  private static final AtomicInteger sRouteGeneration = new AtomicInteger();
  private static final AtomicBoolean sListening = new AtomicBoolean();

  private final RouteProfileCache mProfile = new RouteProfileCache();

  VoltCarTrip()
  {
    // Process-wide and never removed: one counter for the whole app, registered once.
    if (sListening.compareAndSet(false, true))
      RoutingController.get().addRouteBuiltListener(sRouteGeneration::incrementAndGet);
  }

  /// @return null without fresh battery data, so nothing estimated is ever shown as current. Long text first,
  /// then a short variant the host picks on narrow screens.
  @Nullable
  CarText createTripText(@NonNull CarContext context, @Nullable RoutingInfo info)
  {
    if (info == null || info.distToTarget == null || !info.distToTarget.isValid() || !VoltCarVehicle.hasBattery())
      return null;
    // Precise distance (the displayed one is rounded to the km): the arrival must not jump every kilometre.
    final double remainingKm = VoltVehicle.remainingKm(VoltCarUi.toKm(info.distToTarget), info.completionPercent);
    final RouteMarkData nextStop = nextChargingStop();
    // One battery reading for the estimate and its origin tag.
    final VehicleTelemetry telemetry = VoltVehicle.snapshot(remainingKm, (double) info.totalTimeInSeconds,
                                                            nextStop != null, System.currentTimeMillis());
    final CarTripText text =
        CarTripText.fromTelemetry(telemetry, () -> nextStop == null ? null : kmTo(nextStop, remainingKm));
    if (text == null)
      return null;
    return toCarText(context, text, nextStop == null ? null : VoltCarTripSource.nextStop(info));
  }

  @VisibleForTesting
  @NonNull
  static CarText toCarText(@NonNull Context context, @NonNull CarTripText text)
  {
    return toCarText(context, text, null);
  }

  /// @param next the phone's view of the next charging stop: with it, the long text is the same step line as the
  /// phone panel and notification (name, distance, planned level).
  @VisibleForTesting
  @NonNull
  static CarText toCarText(@NonNull Context context, @NonNull CarTripText text, @Nullable NextStop next)
  {
    final String tag = switch (text.getOrigin())
    {
      case MEASURED -> "";
      case SIMULATED -> "SIM ";
      // Same mark as the phone's manual battery entry.
      case NOT_MEASURED -> "✎ ";
    };
    final String longText;
    final String shortText;
    if (text instanceof CarTripText.Arrival arrival)
    {
      final String soc = VoltVehicle.percent(arrival.getSocPercent());
      final String warn = arrival.getLow() ? "⚠ " : "";
      longText = warn + context.getString(R.string.volt_car_arrival_soc, soc);
      shortText = warn + "≈ " + soc;
    }
    else if (text instanceof CarTripText.Shortfall shortfall)
    {
      final String soc = VoltVehicle.percent(shortfall.getSocPercent());
      longText = "⚠ " + context.getString(R.string.volt_car_arrival_insufficient, soc);
      shortText = "⚠ ≈ " + soc;
    }
    else
    {
      final Long km = ((CarTripText.ChargingStop) text).getKm();
      if (next != null)
        longText =
            context.getString(R.string.volt_car_step_line, NavDisplay.stepLine(next, new StepLabels(context), false));
      else
        longText = km == null ? context.getString(R.string.volt_car_charging_planned)
                              : context.getString(R.string.volt_car_next_charging_stop, km);
      shortText = km == null ? "⚡" : context.getString(R.string.volt_car_next_charging_stop_short, km);
    }
    return new CarText.Builder(tag + longText).addVariant(tag + shortText).build();
  }

  /// Step line words for Android Auto; the order is NavDisplay's.
  private static final class StepLabels implements NavDisplay.StepLabels
  {
    @NonNull
    private final Context mContext;

    StepLabels(@NonNull Context context)
    {
      mContext = context;
    }

    @NonNull
    @Override
    public String getUnnamed()
    {
      return mContext.getString(R.string.volt_car_step_unnamed);
    }

    @NonNull
    @Override
    public String km(int km)
    {
      return mContext.getString(R.string.volt_car_step_km, km);
    }

    @NonNull
    @Override
    public String plannedSoc(int percent)
    {
      return mContext.getString(R.string.volt_car_step_soc, percent);
    }

    // The car line is the short form: no arrival or charging time.
    @NonNull
    @Override
    public String arrival(long epochMs)
    {
      return "";
    }

    @NonNull
    @Override
    public String charge(long seconds)
    {
      return "";
    }
  }

  @Nullable
  private static RouteMarkData nextChargingStop()
  {
    for (RouteMarkData point : Framework.nativeGetRoutePoints())
    {
      if (point.mPointType == RouteMarkType.Intermediate && !point.mIsPassed
          && ChargingStopMarks.isChargingStop(point.mTitle))
        return point;
    }
    return null;
  }

  @Nullable
  private Double kmTo(@NonNull RouteMarkData stop, double remainingKm)
  {
    final RouteCorridor corridor = mProfile.corridor(sRouteGeneration.get(), remainingKm, () -> {
      final double[] profile = Framework.nativeGetRouteEnergyProfile();
      return profile == null ? null : RouteCorridor.fromFlat(profile);
    });
    return corridor == null ? null : corridor.kmAhead(stop.mLat, stop.mLon, remainingKm);
  }
}
