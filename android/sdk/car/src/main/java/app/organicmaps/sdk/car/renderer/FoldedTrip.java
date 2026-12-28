package app.organicmaps.sdk.car.renderer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/// Volt: the line drawn on the map in place of the host's trip card.
/// @param battery null without a battery to tell about.
public record FoldedTrip(@NonNull String remaining, @NonNull String arrival, @Nullable TripBadge battery, boolean dark)
{
}
