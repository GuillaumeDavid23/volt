package app.organicmaps.car.screens;

import android.location.Location;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.Row;
import androidx.car.app.versioning.CarAppApiLevels;
import app.organicmaps.car.R;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import fr.hexoria.volt.ev.places.PlaceShortcut;
import fr.hexoria.volt.ev.places.ShortcutDistance;
import fr.hexoria.volt.ev.places.ShortcutKind;

/// Volt Home and Work tiles of the Android Auto map screen: one tap opens route planning to the place.
/// The places are set on the phone only (no form in the car); they are read through PlaceShortcutProvider.
public final class VoltCarPlaces
{
  /// Grid size every host accepts (ConstraintManager guarantees at least 6 grid items).
  @VisibleForTesting
  static final int DEFAULT_GRID_LIMIT = 6;

  private VoltCarPlaces() {}

  static int gridLimit(@NonNull CarContext context)
  {
    if (context.getCarAppApiLevel() < CarAppApiLevels.LEVEL_2)
      return DEFAULT_GRID_LIMIT;
    final ConstraintManager constraints = context.getCarService(ConstraintManager.class);
    return constraints.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID);
  }

  /// A tile for Home or Work. Set: the approximate distance, a straight line (or the name), and a tap opens the route.
  /// Not set: "Set on phone" and a tap explains where to set it.
  @NonNull
  static GridItem createItem(@NonNull CarContext context, @NonNull ShortcutKind kind, @Nullable PlaceShortcut place,
                             @Nullable Location here, @NonNull Runnable openRoute)
  {
    final String title = context.getString(titleRes(kind));
    final GridItem.Builder builder = new GridItem.Builder();
    builder.setTitle(title);
    VoltCarIcons.setTile(builder, context, iconRes(kind));
    builder.setText(subtitle(context, place, here));
    builder.setOnClickListener(place == null ? () -> showHowToSet(context, kind) : openRoute::run);
    return builder.build();
  }

  /// The same place as a row, for a driver who says « emmène-moi à la maison » instead of a name.
  @NonNull
  public static Row createRow(@NonNull CarContext context, @NonNull ShortcutKind kind, @Nullable PlaceShortcut place,
                              @Nullable Location here, @NonNull Runnable openRoute)
  {
    return VoltCarIcons.setIcon(new Row.Builder(), context, R.drawable.ic_volt_car_pin)
        .setTitle(context.getString(titleRes(kind)))
        .addText(subtitle(context, place, here))
        .setOnClickListener(place == null ? () -> showHowToSet(context, kind) : openRoute::run)
        .build();
  }

  private static void showHowToSet(@NonNull CarContext context, @NonNull ShortcutKind kind)
  {
    CarToast
        .makeText(context, context.getString(R.string.volt_car_place_set_on_phone, context.getString(titleRes(kind))),
                  CarToast.LENGTH_LONG)
        .show();
  }

  @VisibleForTesting
  @NonNull
  static String subtitle(@NonNull CarContext context, @Nullable PlaceShortcut place, @Nullable Location here)
  {
    if (place == null)
      return context.getString(R.string.volt_car_place_not_set);
    final Double km = here == null ? null : place.straightLineKmFrom(here.getLatitude(), here.getLongitude());
    final String label = ShortcutDistance.INSTANCE.label(km, java.util.Locale.getDefault());
    return label != null ? context.getString(R.string.volt_car_place_distance, label) : place.getName();
  }

  /// The route target, named Home or Work as the phone does: the name kept is an address, or a date without one.
  @NonNull
  public static MapObject toMapObject(@NonNull CarContext context, @NonNull PlaceShortcut place)
  {
    return MapObject.createMapObject(MapObject.API_POINT, context.getString(titleRes(place.getKind())), "",
                                     place.getLat(), place.getLon());
  }

  @StringRes
  private static int titleRes(@NonNull ShortcutKind kind)
  {
    return kind == ShortcutKind.HOME ? R.string.volt_car_place_home : R.string.volt_car_place_work;
  }

  private static int iconRes(@NonNull ShortcutKind kind)
  {
    return kind == ShortcutKind.HOME ? R.drawable.ic_volt_tile_home : R.drawable.ic_volt_tile_work;
  }
}
