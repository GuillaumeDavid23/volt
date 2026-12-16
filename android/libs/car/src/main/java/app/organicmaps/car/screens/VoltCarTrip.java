package app.organicmaps.car.screens;

import android.content.Context;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarText;
import app.organicmaps.car.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.ArrivalEstimate;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.ChargingStopMarks;
import fr.hexoria.volt.ev.RouteCorridor;
import fr.hexoria.volt.ev.VoltVehicle;

/// Volt text next to the arrival time in the Android Auto navigation template (TravelEstimate trip text):
/// the next charging stop planned by Volt, or the estimated battery at the destination.
final class VoltCarTrip
{
  // The route profile is a JNI copy of the whole route: refresh it at most this often (reroutes included).
  private static final long CORRIDOR_TTL_MS = 60_000;

  @Nullable
  private RouteCorridor mCorridor;
  private long mCorridorAtMs = Long.MIN_VALUE;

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
    final CarTripText text = CarTripText.of(
        arrival,
        arrival instanceof ArrivalEstimate.ChargingPlanned && nextStop != null ? kmTo(nextStop, remainingKm) : null);
    return text == null ? null : toCarText(context, text);
  }

  @VisibleForTesting
  @NonNull
  static CarText toCarText(@NonNull Context context, @NonNull CarTripText text)
  {
    final String tag = text.getSimulated() ? "SIM " : "";
    final String longText;
    final String shortText;
    if (text instanceof CarTripText.Arrival arrival)
    {
      final String soc = VoltVehicle.percent(arrival.getSocPercent());
      final String warn = arrival.getLow() ? "⚠ " : "";
      longText = warn + context.getString(R.string.volt_car_arrival_soc, soc);
      shortText = warn + soc;
    }
    else if (text instanceof CarTripText.Shortfall shortfall)
    {
      final String soc = VoltVehicle.percent(shortfall.getSocPercent());
      longText = "⚠ " + context.getString(R.string.volt_car_arrival_insufficient, soc);
      shortText = "⚠ " + soc;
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

  /// Drops the cached route profile, e.g. after a reroute.
  void reset()
  {
    mCorridor = null;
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
    final long now = SystemClock.elapsedRealtime();
    // A remaining distance longer than the cached route means a reroute since the last copy.
    if (mCorridor == null || now - mCorridorAtMs > CORRIDOR_TTL_MS || remainingKm > mCorridor.getLengthKm() + 1)
    {
      final double[] profile = Framework.nativeGetRouteEnergyProfile();
      mCorridor = profile == null ? null : RouteCorridor.fromFlat(profile);
      mCorridorAtMs = now;
    }
    return mCorridor == null ? null : mCorridor.kmAhead(stop.mLat, stop.mLon, remainingKm);
  }
}
