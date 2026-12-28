package app.organicmaps.car.screens;

import android.content.Context;
import android.text.TextUtils;
import android.text.format.DateFormat;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import app.organicmaps.car.R;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.car.renderer.ArrivalIcon;
import app.organicmaps.sdk.car.renderer.CardsPlace;
import app.organicmaps.sdk.car.renderer.DrawnTrip;
import app.organicmaps.sdk.car.renderer.TripBadge;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.ArrivalEstimate;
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

  /// What to show about the battery, in one place at most: on the host's trip card, or on ours.
  /// @param badges in the order of the road.
  record Shown(@Nullable VoltCarTripLine line, @NonNull List<TripBadge> badges)
  {
    static final Shown NOTHING = new Shown(null, List.of());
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
    return show(context, text, remainingKm, nextStop == null ? null : VoltCarTripSource.nextStop(info),
                VoltCarTripSource.arrivalAfterCharges(), place);
  }

  /// At the door, the level on arrival is the one the driver already sees in the action strip.
  /// @param place LEFT_COLUMN when VoltNav draws the trip card: the batteries go there, except one that runs out. On a
  /// shared screen the host's line continues the minutes: it only has room for a figure. Else the host's card has a
  /// row for the line.
  @VisibleForTesting
  @NonNull
  static Shown show(@NonNull CarContext context, @NonNull CarTripText text, double remainingKm, @Nullable NextStop next,
                    @Nullable Double afterCharges, @Nullable CardsPlace place)
  {
    if (text instanceof CarTripText.Arrival && remainingKm < ARRIVAL_USEFUL_KM)
      return Shown.NOTHING;
    if (!(text instanceof CarTripText.Shortfall))
    {
      if (place == CardsPlace.LEFT_COLUMN)
        return new Shown(null, toBadges(context, text, next, afterCharges, context.isDarkMode()));
      if (place == CardsPlace.BARS)
        return new Shown(toShortLine(context, text, next, afterCharges), List.of());
    }
    return new Shown(toLine(context, text, next, afterCharges), List.of());
  }

  /// "48 %" with the place and its gauge. With a charge ahead, its level and the one at the destination, each with its
  /// own words and icon.
  /// @param afterCharges level at the destination after the charges ahead, null when nothing is known of it.
  @VisibleForTesting
  @NonNull
  static List<TripBadge> toBadges(@NonNull Context context, @NonNull CarTripText text, @Nullable NextStop next,
                                  @Nullable Double afterCharges, boolean dark)
  {
    if (text instanceof CarTripText.Arrival arrival)
      return List.of(arrivalBadge(context, arrival, dark));
    final List<TripBadge> badges = new ArrayList<>();
    final CarTripText.ChargingStop stop = (CarTripText.ChargingStop) text;
    final Double level = levelAt(next);
    final String value = level == null ? figure(context, stop) : tag(stop) + VoltVehicle.percent(level);
    final String label = level == null || stop.getKm() == null
                           ? context.getString(R.string.volt_car_at_charger)
                           : context.getString(R.string.volt_car_charger_in, stop.getKm());
    final boolean critical = level != null && level < CRITICAL_PERCENT;
    badges.add(new TripBadge(TripBadge.Kind.CHARGING_STOP, 0, value, label, critical ? red(dark) : green(dark),
                             critical ? red(dark) : neutral(dark)));
    if (afterCharges != null)
      badges.add(arrivalBadge(context, afterCharges(stop, afterCharges), dark));
    return badges;
  }

  @NonNull
  private static TripBadge arrivalBadge(@NonNull Context context, @NonNull CarTripText.Arrival arrival, boolean dark)
  {
    final double level = arrival.getSocPercent();
    final int alert = level < CRITICAL_PERCENT ? red(dark) : dark ? 0xFFFFC83D : 0xFF8A5A00;
    return new TripBadge(TripBadge.Kind.ARRIVAL, (int) Math.round(level), figure(context, arrival),
                         context.getString(R.string.volt_car_on_arrival), arrival.getLow() ? alert : green(dark),
                         arrival.getLow() ? alert : neutral(dark));
  }

  @NonNull
  private static CarTripText.Arrival afterCharges(@NonNull CarTripText.ChargingStop stop, double level)
  {
    return new CarTripText.Arrival(level, level < ArrivalEstimate.Companion.getLOW_ARRIVAL_SOC_PERCENT(),
                                   stop.getOrigin());
  }

  @Nullable
  private static Double levelAt(@Nullable NextStop next)
  {
    return next == null ? null : next.getPlannedArrivalSocPercent();
  }

  private static int neutral(boolean dark)
  {
    return dark ? 0xFFFFFFFF : 0xFF12181F;
  }

  private static int green(boolean dark)
  {
    return dark ? 0xFF34D399 : 0xFF007D66;
  }

  private static int red(boolean dark)
  {
    return dark ? 0xFFFF7B72 : 0xFFC62828;
  }

  /// In place of the host's card: the hour of arrival, the time and distance left, and the batteries.
  /// @param line what the host would say on its own card.
  @VisibleForTesting
  @NonNull
  static DrawnTrip draw(@NonNull CarContext context, int seconds, @NonNull String distance,
                        @Nullable VoltCarTripLine line, @NonNull List<TripBadge> batteries)
  {
    final boolean dark = context.isDarkMode();
    final long minutes = Math.max(1, Math.round(seconds / 60.0));
    final String remaining = minutes < 60 ? context.getString(R.string.volt_car_minutes, minutes)
                                          : context.getString(R.string.volt_car_hours, minutes / 60, minutes % 60);
    final Date arrival = new Date(System.currentTimeMillis() + seconds * 1000L);
    final DrawnTrip.Notice notice =
        line == null ? null
                     : new DrawnTrip.Notice(line.shortest(), CarColor.RED.equals(line.tint()) ? red(dark)
                                                             : dark                           ? 0xFFFFC83D
                                                                                              : 0xFF8A5A00);
    return new DrawnTrip(notice, DateFormat.getTimeFormat(context).format(arrival), remaining + " · " + distance,
                         batteries, dark);
  }

  /// The host draws no icon of ours there: a place and a bolt it can write.
  @NonNull
  private static VoltCarTripLine toShortLine(@NonNull Context context, @NonNull CarTripText text,
                                             @Nullable NextStop next, @Nullable Double afterCharges)
  {
    if (text instanceof CarTripText.Arrival arrival)
      return VoltCarTripLine.of(arrivalIcon(context, arrival), color(arrival),
                                TextUtils.concat("📍 ", colored(context, arrival)));
    final CarTripText.ChargingStop stop = (CarTripText.ChargingStop) text;
    final List<CharSequence> variants = new ArrayList<>();
    final Double level = levelAt(next);
    if (level != null && afterCharges != null)
      variants.add(bothSigns(context, stop, level, afterCharges));
    variants.add("⚡ " + figure(context, stop));
    return VoltCarTripLine.of(null, CarColor.GREEN, variants.toArray(new CharSequence[0]));
  }

  /// "⚡ 15 % · 📍 42 %"
  @NonNull
  private static CharSequence bothSigns(@NonNull Context context, @NonNull CarTripText.ChargingStop stop, double level,
                                        double afterCharges)
  {
    return TextUtils.concat("⚡ ", colored(context, atStop(stop, level)), " · 📍 ",
                            colored(context, afterCharges(stop, afterCharges)));
  }

  @NonNull
  private static CharSequence colored(@NonNull Context context, @NonNull CarTripText.Arrival arrival)
  {
    return VoltCarTripLine.colored(figure(context, arrival), color(arrival));
  }

  @NonNull
  private static CarColor color(@NonNull CarTripText.Arrival arrival)
  {
    if (arrival.getSocPercent() < CRITICAL_PERCENT)
      return CarColor.RED;
    return arrival.getLow() ? CarColor.YELLOW : CarColor.GREEN;
  }

  @NonNull
  private static CarIcon arrivalIcon(@NonNull Context context, @NonNull CarTripText.Arrival arrival)
  {
    return VoltCarIcons.tinted(new ArrivalIcon(context, arrival.getSocPercent()), color(arrival));
  }

  /// A charger is reached with little battery on purpose: only a critical level is told apart.
  @NonNull
  private static CarTripText.Arrival atStop(@NonNull CarTripText.ChargingStop stop, double level)
  {
    return new CarTripText.Arrival(level, /* low */ false, stop.getOrigin());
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

  /// The row of the host's trip card.
  /// @param next the phone's view of the next charging stop: with it, the long text is the same step line as the
  /// phone panel and notification (name, distance, planned level).
  /// @param afterCharges with the level at the stop too, the line says both, each with its place.
  @VisibleForTesting
  @NonNull
  static VoltCarTripLine toLine(@NonNull Context context, @NonNull CarTripText text, @Nullable NextStop next,
                                @Nullable Double afterCharges)
  {
    if (text instanceof CarTripText.Arrival arrival)
    {
      final CharSequence figure = colored(context, arrival);
      return VoltCarTripLine.of(arrivalIcon(context, arrival), color(arrival),
                                TextUtils.concat(figure, " ", context.getString(R.string.volt_car_line_arrival)),
                                TextUtils.concat("📍 ", figure));
    }
    final String tag = tag(text);
    if (text instanceof CarTripText.Shortfall)
      return VoltCarTripLine.of(
          VoltCarIcons.tinted(context, R.drawable.ic_volt_car_battery_quarter, CarColor.RED), CarColor.RED,
          VoltCarTripLine.colored(tag + context.getString(R.string.volt_car_arrival_insufficient), CarColor.RED),
          VoltCarTripLine.colored(tag + context.getString(R.string.volt_car_arrival_insufficient_short), CarColor.RED));

    final CarTripText.ChargingStop stop = (CarTripText.ChargingStop) text;
    final Double level = levelAt(next);
    if (level != null && afterCharges != null)
      return VoltCarTripLine.of(null, CarColor.GREEN,
                                TextUtils.concat(colored(context, atStop(stop, level)), " ",
                                                 context.getString(R.string.volt_car_line_charger), " · ",
                                                 colored(context, afterCharges(stop, afterCharges)), " ",
                                                 context.getString(R.string.volt_car_line_arrival)),
                                bothSigns(context, stop, level, afterCharges));

    final Long km = stop.getKm();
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
    return VoltCarTripLine.of(VoltCarIcons.tinted(context, R.drawable.ic_volt_car_bolt, CarColor.GREEN), CarColor.GREEN,
                              variants.toArray(new CharSequence[0]));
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
