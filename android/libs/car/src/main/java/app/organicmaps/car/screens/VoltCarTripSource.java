package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.nav.NavTripSummary;

/// The trip figures of the phone's navigation panel and notification, for Android Auto. The router alone gives the
/// driving time: Android Auto showed an arrival without the planned charging time while the phone counted it.
/// The app sets the source (it reads the Volt plan); without one, the router's time is shown.
public final class VoltCarTripSource
{
  public interface Source
  {
    /// @return null when the plan gives nothing usable, the router's figures are then kept.
    @Nullable
    NavTripSummary summary(@NonNull RoutingInfo info);
  }

  @Nullable
  private static volatile Source sSource;

  private VoltCarTripSource() {}

  public static void set(@Nullable Source source)
  {
    sSource = source;
  }

  /// Remaining time to the destination, charging included when the phone counts it.
  static int destinationSeconds(@NonNull RoutingInfo info)
  {
    final Source source = sSource;
    final NavTripSummary summary = source == null ? null : source.summary(info);
    if (summary == null)
      return info.totalTimeInSeconds;
    return (int) Math.min(Integer.MAX_VALUE, summary.getTimes().getTotalSeconds());
  }
}
