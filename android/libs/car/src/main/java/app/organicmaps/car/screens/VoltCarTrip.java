package app.organicmaps.car.screens;

import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarText;
import app.organicmaps.car.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.ArrivalEstimate;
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

  /// @return null without fresh battery data, so nothing estimated is ever shown as current.
  @Nullable
  CarText createTripText(@NonNull CarContext context, @Nullable RoutingInfo info)
  {
    if (info == null || info.distToTarget == null || !info.distToTarget.isValid())
      return null;
    final double remainingKm = VoltCarUi.toKm(info.distToTarget);
    final RouteMarkData nextStop = nextChargingStop();
    final ArrivalEstimate arrival = VoltVehicle.arrivalEstimate(remainingKm, info.totalTimeInSeconds, nextStop != null);
    if (arrival == null)
      return null;

    final String tag = arrival.getSimulated() ? "SIM " : "";
    final String text;
    if (arrival instanceof ArrivalEstimate.ChargingPlanned)
    {
      final Double km = nextStop == null ? null : kmTo(nextStop, remainingKm);
      text = km == null ? context.getString(R.string.volt_car_charging_planned)
                        : context.getString(R.string.volt_car_next_charging_stop, Math.round(km));
    }
    else if (arrival instanceof ArrivalEstimate.Ok ok)
      text = context.getString(R.string.volt_car_arrival_soc, VoltVehicle.percent(ok.getSocPercent()));
    else if (arrival instanceof ArrivalEstimate.Low low)
      text = "⚠ " + context.getString(R.string.volt_car_arrival_soc, VoltVehicle.percent(low.getSocPercent()));
    else if (arrival instanceof ArrivalEstimate.Insufficient insufficient)
      text = "⚠ "
           + context.getString(R.string.volt_car_arrival_insufficient,
                               VoltVehicle.percent(insufficient.getSocPercent()));
    else
      return null;
    return CarText.create(tag + text);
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
