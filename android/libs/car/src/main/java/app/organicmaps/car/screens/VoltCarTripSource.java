package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.nav.NavTripSummary;
import fr.hexoria.volt.ev.nav.NextStop;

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

    /// @return whether the battery level was lost on the road: the phone then says it instead of any level.
    default boolean levelLost(@NonNull RoutingInfo info)
    {
      return false;
    }

    /// @return the level at the destination after the charges ahead, worked out from the level now, or null.
    @Nullable
    default Double arrivalAfterCharges()
    {
      return null;
    }

    /// @return whether the battery is empty before one of the planned charges: the phone then asks for a charge.
    default boolean chargeOutOfReach()
    {
      return false;
    }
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

  static boolean levelLost(@NonNull RoutingInfo info)
  {
    final Source source = sSource;
    return source != null && source.levelLost(info);
  }

  @Nullable
  static Double arrivalAfterCharges()
  {
    final Source source = sSource;
    return source == null ? null : source.arrivalAfterCharges();
  }

  static boolean chargeOutOfReach()
  {
    final Source source = sSource;
    return source != null && source.chargeOutOfReach();
  }

  /// The next charging stop of the guidance under way, null without one.
  @Nullable
  static NextStop nextStop()
  {
    if (sSource == null || !RoutingController.get().isNavigating())
      return null;
    final RoutingInfo info = Framework.nativeGetRouteFollowingInfo();
    return info == null ? null : nextStop(info);
  }

  /// Alpha 4.5: the next charging stop as the phone panel sees it (name, distance, planned level), null without a
  /// source or a stop ahead.
  @Nullable
  static NextStop nextStop(@NonNull RoutingInfo info)
  {
    final Source source = sSource;
    final NavTripSummary summary = source == null ? null : source.summary(info);
    return summary == null ? null : summary.getNext();
  }
}
