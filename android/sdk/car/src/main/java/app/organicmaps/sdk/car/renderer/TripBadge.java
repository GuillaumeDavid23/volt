package app.organicmaps.sdk.car.renderer;

import android.content.Context;
import android.graphics.drawable.Drawable;
import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import app.organicmaps.sdk.car.R;
import java.util.Objects;

/// Volt: what the drawn trip says of the battery at one place.
/// @param label which place it is.
/// @param levelPercent fills the gauge; ignored for a charging stop.
public record TripBadge(@NonNull Kind kind, int levelPercent, @NonNull String text, @NonNull String label,
                        @ColorInt int iconColor, @ColorInt int textColor)
{
  public enum Kind
  {
    /// The battery planned at the destination (ArrivalIcon).
    ARRIVAL,
    /// A bolt.
    CHARGING_STOP,
    /// The battery itself, without a level.
    BATTERY,
  }

  @NonNull
  Drawable icon(@NonNull Context context)
  {
    final Drawable icon = switch (kind)
    {
      case ARRIVAL -> new ArrivalIcon(context, levelPercent);
      case CHARGING_STOP -> drawable(context, R.drawable.ic_volt_badge_bolt);
      case BATTERY -> drawable(context, R.drawable.ic_volt_badge_battery);
    };
    icon.setTint(iconColor);
    return icon;
  }

  @NonNull
  private static Drawable drawable(@NonNull Context context, @DrawableRes int id)
  {
    return Objects.requireNonNull(ContextCompat.getDrawable(context, id)).mutate();
  }
}
