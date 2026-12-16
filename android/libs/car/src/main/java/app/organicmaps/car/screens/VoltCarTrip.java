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
import fr.hexoria.volt.ev.ArrivalEstimate;
import fr.hexoria.volt.ev.BatteryState;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.ChargingStopMarks;
import fr.hexoria.volt.ev.RouteCorridor;
import fr.hexoria.volt.ev.RouteProfileCache;
import fr.hexoria.volt.ev.VoltVehicle;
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
    if (info == null || info.distToTarget == null || !info.distToTarget.isValid())
      return null;
    final double remainingKm = VoltCarUi.toKm(info.distToTarget);
    final RouteMarkData nextStop = nextChargingStop();
    final ArrivalEstimate arrival = VoltVehicle.arrivalEstimate(remainingKm, info.totalTimeInSeconds, nextStop != null);
    final Double km =
        arrival instanceof ArrivalEstimate.ChargingPlanned && nextStop != null ? kmTo(nextStop, remainingKm) : null;
    final BatteryState battery = VoltVehicle.freshBattery();
    final CarTripText text = CarTripText.of(arrival, km, battery == null ? null : battery.getOrigin());
    return text == null ? null : toCarText(context, text);
  }

  @VisibleForTesting
  @NonNull
  static CarText toCarText(@NonNull Context context, @NonNull CarTripText text)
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
      longText = km == null ? context.getString(R.string.volt_car_charging_planned)
                            : context.getString(R.string.volt_car_next_charging_stop, km);
      shortText = km == null ? "⚡" : context.getString(R.string.volt_car_next_charging_stop_short, km);
    }
    return new CarText.Builder(tag + longText).addVariant(tag + shortText).build();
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
