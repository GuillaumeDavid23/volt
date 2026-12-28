package app.organicmaps.sdk.car.renderer;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.List;

/// Volt: the trip card drawn on the map in place of the host's. The hour of arrival never moves on the screen: a notice
/// is added above it, and the batteries at its right.
/// @param notice null without anything to say ("Position lost").
/// @param arrival hour, "10:52".
/// @param left time and distance, "32 min · 24 km".
/// @param batteries in the order of the road: the next charge, then the destination. Empty for a combustion car.
public record DrawnTrip(@Nullable Notice notice, @NonNull String arrival, @NonNull String left,
                        @NonNull List<TripBadge> batteries, boolean dark)
{
  public record Notice(@NonNull String text, @ColorInt int color)
  {
  }
}
