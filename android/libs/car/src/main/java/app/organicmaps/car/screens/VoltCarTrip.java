package app.organicmaps.car.screens;

import android.content.Context;
import android.text.format.DateFormat;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarColor;
import app.organicmaps.car.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.car.renderer.CardsPlace;
import app.organicmaps.sdk.car.renderer.DrawnTrip;
import app.organicmaps.sdk.car.renderer.TripBadge;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/// Volt text next to the arrival time in the Android Auto navigation template (TravelEstimate trip text):
/// the next charging stop planned by Volt, or the estimated battery at the destination. Reads VoltVehicle, the same
/// battery state as the phone.
final class VoltCarTrip
{
  private static final double ARRIVAL_USEFUL_KM = 0.5;
  private static final double CRITICAL_PERCENT = 5;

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

  /// What to show about the battery, in one place at most: on the host's trip card, or beside it.
  record Shown(@Nullable VoltCarTripLine line, @Nullable TripBadge badge)
  {
    static final Shown NOTHING = new Shown(null, null);
  }

  /// Nothing without fresh battery data, so nothing estimated is ever shown as current.
  @NonNull
  Shown show(@NonNull CarContext context, @Nullable RoutingInfo info, @Nullable CardsPlace place)
  {
    if (info == null || info.distToTarget == null || !info.distToTarget.isValid() || !VoltCarVehicle.hasBattery())
      return Shown.NOTHING;
    // Precise distance (the displayed one is rounded to the km): the arrival must not jump every kilometre.
    final double remainingKm = VoltVehicle.remainingKm(VoltCarUi.toKm(info.distToTarget), info.completionPercent);
    final RouteMarkData nextStop = nextChargingStop();
    // One battery reading for the estimate and its origin tag.
    final VehicleTelemetry telemetry = VoltVehicle.snapshot(remainingKm, (double) info.totalTimeInSeconds,
                                                            nextStop != null, System.currentTimeMillis());
    final CarTripText text =
        CarTripText.fromTelemetry(telemetry, () -> nextStop == null ? null : kmTo(nextStop, remainingKm));
    if (text == null)
      return Shown.NOTHING;
    return show(context, text, remainingKm, nextStop == null ? null : VoltCarTripSource.nextStop(info), place);
  }

  /// On the full screen the host gives its line a whole large row: only a battery that runs out is worth it, VoltNav
  /// draws the rest. On a shared screen the line continues the minutes. At the door, the level on arrival is the
  /// one the driver already sees in the action strip.
  @VisibleForTesting
  @NonNull
  static Shown show(@NonNull CarContext context, @NonNull CarTripText text, double remainingKm, @Nullable NextStop next,
                    @Nullable CardsPlace place)
  {
    if (text instanceof CarTripText.Arrival && remainingKm < ARRIVAL_USEFUL_KM)
      return Shown.NOTHING;
    if (!(text instanceof CarTripText.Shortfall))
    {
      if (place == CardsPlace.LEFT_COLUMN)
        return new Shown(null, toBadge(context, text, context.isDarkMode()));
      if (place == CardsPlace.BARS)
        return new Shown(toShortLine(context, text), null);
      if (text instanceof CarTripText.Arrival arrival && !arrival.getLow())
        return Shown.NOTHING;
    }
    return new Shown(toLine(context, text, next), null);
  }

  /// Beside the time left: "48 %" with the place and its gauge, or "85 km" with a bolt.
  @VisibleForTesting
  @NonNull
  static TripBadge toBadge(@NonNull Context context, @NonNull CarTripText text, boolean dark)
  {
    final int neutral = dark ? 0xFFFFFFFF : 0xFF12181F;
    final int green = dark ? 0xFF34D399 : 0xFF007D66;
    if (text instanceof CarTripText.Arrival arrival)
    {
      final double level = arrival.getSocPercent();
      final int yellow = dark ? 0xFFFFC83D : 0xFF8A5A00;
      final int red = dark ? 0xFFFF7B72 : 0xFFC62828;
      final int alert = level < CRITICAL_PERCENT ? red : yellow;
      return new TripBadge(TripBadge.Kind.ARRIVAL, (int) Math.round(level), figure(context, text),
                           arrival.getLow() ? alert : green, arrival.getLow() ? alert : neutral);
    }
    return new TripBadge(TripBadge.Kind.CHARGING_STOP, 0, figure(context, text), green, neutral);
  }

  /// In place of the host's card: the hour of arrival, the time and distance left, and the battery.
  @VisibleForTesting
  @NonNull
  static DrawnTrip draw(@NonNull CarContext context, int seconds, @NonNull String distance, @Nullable TripBadge battery)
  {
    final long minutes = Math.max(1, Math.round(seconds / 60.0));
    final String remaining = minutes < 60 ? context.getString(R.string.volt_car_minutes, minutes)
                                          : context.getString(R.string.volt_car_hours, minutes / 60, minutes % 60);
    final Date arrival = new Date(System.currentTimeMillis() + seconds * 1000L);
    final boolean charging = battery != null && battery.kind() == TripBadge.Kind.CHARGING_STOP;
    return new DrawnTrip(DateFormat.getTimeFormat(context).format(arrival), remaining + " · " + distance, battery,
                         context.getString(charging ? R.string.volt_car_next_charge : R.string.volt_car_on_arrival),
                         context.isDarkMode());
  }

  /// The host draws no icon of ours there: a place and a bolt it can write.
  @NonNull
  private static VoltCarTripLine toShortLine(@NonNull Context context, @NonNull CarTripText text)
  {
    if (text instanceof CarTripText.Arrival arrival)
      return VoltCarTripLine.of(batteryIcon(arrival.getSocPercent()),
                                arrival.getLow() ? CarColor.YELLOW : CarColor.GREEN,
                                arrival.getLow() ? CarColor.YELLOW : null, "📍 " + figure(context, text));
    return VoltCarTripLine.of(R.drawable.ic_volt_car_bolt, CarColor.GREEN, null, "⚡ " + figure(context, text));
  }

  @NonNull
  private static String figure(@NonNull Context context, @NonNull CarTripText text)
  {
    if (text instanceof CarTripText.Arrival arrival)
      return tag(text) + VoltVehicle.percent(arrival.getSocPercent());
    final Long km = ((CarTripText.ChargingStop) text).getKm();
    return tag(text)
  + (km == null ? context.getString(R.string.volt_car_charging_planned)
                : context.getString(R.string.volt_car_step_km, km));
  }

  @NonNull
  private static String tag(@NonNull CarTripText text)
  {
    return switch (text.getOrigin())
    {
      case MEASURED -> "";
      case SIMULATED -> "SIM ";
      // Same mark as the phone's manual battery entry.
      case NOT_MEASURED -> "✎ ";
    };
  }

  /// @param next the phone's view of the next charging stop: with it, the long text is the same step line as the
  /// phone panel and notification (name, distance, planned level).
  @VisibleForTesting
  @NonNull
  static VoltCarTripLine toLine(@NonNull Context context, @NonNull CarTripText text, @Nullable NextStop next)
  {
    final String tag = tag(text);
    if (text instanceof CarTripText.Arrival arrival)
    {
      final String soc = VoltVehicle.percent(arrival.getSocPercent());
      final int icon = batteryIcon(arrival.getSocPercent());
      return VoltCarTripLine.of(icon, CarColor.YELLOW, CarColor.YELLOW,
                                tag + context.getString(R.string.volt_car_arrival_low, soc),
                                tag + context.getString(R.string.volt_car_arrival_short, soc));
    }
    if (text instanceof CarTripText.Shortfall)
      return VoltCarTripLine.of(R.drawable.ic_volt_car_battery_quarter, CarColor.RED, CarColor.RED,
                                tag + context.getString(R.string.volt_car_arrival_insufficient),
                                tag + context.getString(R.string.volt_car_arrival_insufficient_short));

    final Long km = ((CarTripText.ChargingStop) text).getKm();
    final List<String> variants = new ArrayList<>();
    if (next != null)
      variants.add(
          tag
          + context.getString(R.string.volt_car_step_line, NavDisplay.stepLine(next, new StepLabels(context), false)));
    if (km == null)
      variants.add(tag + context.getString(R.string.volt_car_charging_planned));
    else
    {
      variants.add(tag + context.getString(R.string.volt_car_next_charging_stop, km));
      variants.add(tag + context.getString(R.string.volt_car_next_charging_stop_short, km));
    }
    return VoltCarTripLine.of(R.drawable.ic_volt_car_bolt, CarColor.GREEN, null, variants.toArray(new String[0]));
  }

  @DrawableRes
  private static int batteryIcon(double socPercent)
  {
    if (socPercent < 30)
      return R.drawable.ic_volt_car_battery_quarter;
    if (socPercent < 60)
      return R.drawable.ic_volt_car_battery_half;
    return socPercent < 85 ? R.drawable.ic_volt_car_battery_three_quarters : R.drawable.ic_volt_car_battery_full;
  }

  /// Step line words for Android Auto; the order is NavDisplay's.
  static final class StepLabels implements NavDisplay.StepLabels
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
