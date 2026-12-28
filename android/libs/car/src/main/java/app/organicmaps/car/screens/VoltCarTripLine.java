package app.organicmaps.car.screens;

import android.text.SpannableString;
import android.text.Spanned;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.model.ForegroundCarColorSpan;
import java.util.List;

/// Volt: the one line that Android Auto lets an app add to its trip card (TravelEstimate trip text and icon): a text,
/// an icon and standard colors. The host chooses their size and place, and may leave out the icon and the colors: the
/// text must do without them.
/// @param icon null when the text has its own signs.
/// @param tint of the whole line, for the card VoltNav draws.
record VoltCarTripLine(@NonNull CarText text, @Nullable CarIcon icon, @NonNull CarColor tint)
{
  /// @param variants from the longest: the host shows the first that fits.
  @NonNull
  static VoltCarTripLine of(@Nullable CarIcon icon, @NonNull CarColor tint, @NonNull CharSequence... variants)
  {
    final CarText.Builder text = new CarText.Builder(variants[0]);
    for (int i = 1; i < variants.length; ++i)
      text.addVariant(variants[i]);
    return new VoltCarTripLine(text.build(), icon, tint);
  }

  /// The words that say the most with the least room.
  @NonNull
  String shortest()
  {
    final List<CharSequence> variants = text.getVariants();
    return variants.isEmpty() ? text.toString() : variants.get(variants.size() - 1).toString();
  }

  @NonNull
  static CharSequence colored(@NonNull String text, @NonNull CarColor color)
  {
    final SpannableString colored = new SpannableString(text);
    colored.setSpan(ForegroundCarColorSpan.create(color), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return colored;
  }
}
