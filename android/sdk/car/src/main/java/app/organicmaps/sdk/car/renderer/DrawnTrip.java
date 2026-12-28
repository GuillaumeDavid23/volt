package app.organicmaps.sdk.car.renderer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/// Volt: the trip card drawn on the map in place of the host's.
/// @param arrival hour, "10:52".
/// @param left time and distance, "32 min · 24 km".
/// @param battery null without a battery to tell about.
/// @param batteryLabel under the figure of the battery.
public record DrawnTrip(@NonNull String arrival, @NonNull String left, @Nullable TripBadge battery,
                        @NonNull String batteryLabel, boolean dark)
{
}
