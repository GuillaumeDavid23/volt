package app.organicmaps.sdk.car.renderer;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;

/// Volt: the few words drawn on the map beside the host's trip card, which takes no picture of ours on its own line.
/// @param levelPercent fills the battery; ignored for a charging stop.
/// @param dark as the host's cards.
public record TripBadge(@NonNull Kind kind, int levelPercent, @NonNull String text, @ColorInt int iconColor,
                        @ColorInt int textColor, boolean dark)
{
  public enum Kind
  {
    /// A battery with a finish flag.
    ARRIVAL,
    /// A bolt.
    CHARGING_STOP,
  }
}
