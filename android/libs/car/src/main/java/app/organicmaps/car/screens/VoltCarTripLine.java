package app.organicmaps.car.screens;

import android.text.SpannableString;
import android.text.Spanned;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.model.ForegroundCarColorSpan;
import app.organicmaps.car.util.VoltCarIcons;

/// Volt: the one line that Android Auto lets an app add above the time and the distance left: a text, an icon and a
/// standard color. The host chooses their size and place, and may leave out the icon: the text must do without it.
record VoltCarTripLine(@NonNull CarText text, @DrawableRes int icon, @NonNull CarColor tint)
{
  /// @param color of the text, null for the host's own.
  /// @param variants from the longest: the host shows the first that fits.
  @NonNull
  static VoltCarTripLine of(@DrawableRes int icon, @NonNull CarColor tint, @Nullable CarColor color,
                            @NonNull String... variants)
  {
    final CarText.Builder text = new CarText.Builder(colored(variants[0], color));
    for (int i = 1; i < variants.length; ++i)
      text.addVariant(colored(variants[i], color));
    return new VoltCarTripLine(text.build(), icon, tint);
  }

  @NonNull
  CarIcon carIcon(@NonNull CarContext context)
  {
    return VoltCarIcons.tinted(context, icon, tint);
  }

  @NonNull
  private static CharSequence colored(@NonNull String text, @Nullable CarColor color)
  {
    if (color == null)
      return text;
    final SpannableString colored = new SpannableString(text);
    colored.setSpan(ForegroundCarColorSpan.create(color), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return colored;
  }
}
