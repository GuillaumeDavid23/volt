package app.organicmaps.car.util;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.Row;
import androidx.core.graphics.drawable.IconCompat;

/// Volt: how icons reach the host. Without a type and a tint it draws them as they are: our white line icons would
/// disappear on the light screens Android Auto shows by day.
public final class VoltCarIcons
{
  private VoltCarIcons() {}

  /// A line icon in the color of the host's own text.
  @NonNull
  public static Row.Builder setIcon(@NonNull Row.Builder row, @NonNull CarContext context, @DrawableRes int icon)
  {
    return setIcon(row, context, icon, CarColor.DEFAULT);
  }

  @NonNull
  public static Row.Builder setIcon(@NonNull Row.Builder row, @NonNull CarContext context, @DrawableRes int icon,
                                    @NonNull CarColor tint)
  {
    return row.setImage(tinted(context, icon, tint), Row.IMAGE_TYPE_ICON);
  }

  /// An ic_volt_tile_* drawable, which brings its own colors.
  @NonNull
  public static GridItem.Builder setTile(@NonNull GridItem.Builder item, @NonNull CarContext context,
                                         @DrawableRes int tile)
  {
    return item.setImage(new CarIcon.Builder(IconCompat.createWithResource(context, tile)).build(),
                         GridItem.IMAGE_TYPE_LARGE);
  }

  @NonNull
  public static CarIcon tinted(@NonNull CarContext context, @DrawableRes int icon, @NonNull CarColor tint)
  {
    return new CarIcon.Builder(IconCompat.createWithResource(context, icon)).setTint(tint).build();
  }
}
