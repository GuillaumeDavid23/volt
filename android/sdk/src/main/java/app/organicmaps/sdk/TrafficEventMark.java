package app.organicmaps.sdk;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

/**
 * Volt: a road event of an official source, to be drawn on the map by {@link Framework#nativeSetTrafficEvents}.
 *
 * @param isOnRoute near the current route: such an event is visible from farther away.
 * @param title     localized description of the event.
 * @param subtitle  localized producer and time of the data. Its licence requires them, so an event without a subtitle
 *     is
 *                  not drawn.
 */
// Used by JNI.
@Keep
public record TrafficEventMark(double lat, double lon, int kind, int state, boolean isOnRoute, @NonNull String title,
                               @NonNull String subtitle)
{
  // In the order of TrafficEvent::Kind in traffic_event_mark.hpp.
  public static final int CLOSURE = 0;
  public static final int ACCIDENT = 1;
  public static final int CONGESTION = 2;
  public static final int ROADWORKS = 3;
  public static final int LANES = 4;
  public static final int HAZARD = 5;

  // In the order of TrafficEvent::State in traffic_event_mark.hpp.
  /** Active now, from a fresh source. */
  public static final int CONFIRMED = 0;
  /** The source itself is not certain. */
  public static final int UNCONFIRMED = 1;
  /** Announced for later. */
  public static final int PLANNED = 2;
  /** Not confirmed by the source for too long. */
  public static final int OUTDATED = 3;
}
