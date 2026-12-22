package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.Header;
import androidx.car.app.model.Item;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.core.graphics.drawable.IconCompat;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.bookmarks.BookmarkCategoriesScreen;
import app.organicmaps.car.screens.search.SearchScreen;
import app.organicmaps.car.screens.settings.SettingsScreen;
import app.organicmaps.car.util.SuggestionsHelpers;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import fr.hexoria.volt.ev.places.CarHomeGrid;
import fr.hexoria.volt.ev.places.CarHomeTile;
import fr.hexoria.volt.ev.places.PlaceShortcut;
import fr.hexoria.volt.ev.places.PlaceShortcutProvider;
import fr.hexoria.volt.ev.places.ShortcutKind;

public class MapScreen extends BaseMapScreen
{
  public MapScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                   @NonNull Renderer surfaceRenderer)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    SuggestionsHelpers.updateSuggestions(getCarContext());

    final MapWithContentTemplate.Builder builder = new MapWithContentTemplate.Builder();
    builder.setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()));
    builder.setActionStrip(createActionStrip());
    builder.setContentTemplate(createGridTemplate());
    return builder.build();
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(new Action.Builder(Action.APP_ICON).build());
    builder.setTitle(getCarContext().getString(app.organicmaps.branding.R.string.app_name));
    return builder.build();
  }

  @NonNull
  private ActionStrip createActionStrip()
  {
    final Action.Builder freeDriveScreenBuilder = new Action.Builder();
    freeDriveScreenBuilder.setIcon(
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_steering_wheel)).build());
    freeDriveScreenBuilder.setOnClickListener(()
                                                  -> getScreenManager().push(new FreeDriveScreen(
                                                      getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())));

    final ActionStrip.Builder builder = new ActionStrip.Builder();
    final Action batteryAction = VoltCarUi.createBatteryAction(this, getSurfaceRenderer(), null);
    if (batteryAction != null)
      builder.addAction(batteryAction);
    builder.addAction(freeDriveScreenBuilder.build());
    return builder.build();
  }

  @NonNull
  private GridTemplate createGridTemplate()
  {
    final GridTemplate.Builder builder = new GridTemplate.Builder();

    final ItemList.Builder itemsBuilder = new ItemList.Builder();
    // Volt: Home and Work first (one tap to plan the route), within the host's grid limit.
    final PlaceShortcut home = PlaceShortcutProvider.get(ShortcutKind.HOME);
    final PlaceShortcut work = PlaceShortcutProvider.get(ShortcutKind.WORK);
    for (CarHomeTile tile :
         CarHomeGrid.INSTANCE.tiles(home != null, work != null, VoltCarPlaces.gridLimit(getCarContext())))
    {
      switch (tile)
      {
      case HOME -> itemsBuilder.addItem(createPlaceItem(ShortcutKind.HOME, home));
      case WORK -> itemsBuilder.addItem(createPlaceItem(ShortcutKind.WORK, work));
      case SEARCH -> itemsBuilder.addItem(createSearchItem());
      case CATEGORIES -> itemsBuilder.addItem(createCategoriesItem());
      case BOOKMARKS -> itemsBuilder.addItem(createBookmarksItem());
      case SETTINGS -> itemsBuilder.addItem(createSettingsItem());
      }
    }

    builder.setHeader(createHeader());
    builder.setSingleList(itemsBuilder.build());
    return builder.build();
  }

  @NonNull
  private Item createPlaceItem(@NonNull ShortcutKind kind, @Nullable PlaceShortcut place)
  {
    return VoltCarPlaces.createItem(getCarContext(), kind, place, getLocationHelper().getSavedLocation(),
                                    () -> openPlace(place));
  }

  @NonNull
  private Item createSearchItem()
  {
    final CarIcon iconSearch =
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_search)).build();

    final GridItem.Builder builder = new GridItem.Builder();
    builder.setTitle(getCarContext().getString(R.string.search));
    builder.setImage(iconSearch);
    builder.setOnClickListener(this::openSearch);
    return builder.build();
  }

  @NonNull
  private Item createCategoriesItem()
  {
    final CarIcon iconCategories =
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_address)).build();

    final GridItem.Builder builder = new GridItem.Builder();
    builder.setImage(iconCategories);
    builder.setTitle(getCarContext().getString(R.string.categories));
    builder.setOnClickListener(this::openCategories);
    return builder.build();
  }

  @NonNull
  private Item createBookmarksItem()
  {
    final CarIcon iconBookmarks =
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_bookmarks_and_tracks)).build();

    final GridItem.Builder builder = new GridItem.Builder();
    builder.setImage(iconBookmarks);
    builder.setTitle(getCarContext().getString(R.string.bookmarks));
    builder.setOnClickListener(this::openBookmarks);
    return builder.build();
  }

  @NonNull
  private Item createSettingsItem()
  {
    final CarIcon iconSettings =
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_settings)).build();

    final GridItem.Builder builder = new GridItem.Builder();
    builder.setImage(iconSettings);
    builder.setTitle(getCarContext().getString(R.string.settings));
    builder.setOnClickListener(this::openSettings);
    return builder.build();
  }

  private void openSearch()
  {
    // Details in UiHelpers.createSettingsAction()
    if (getScreenManager().getTop() != this)
      return;
    getScreenManager().push(
        new SearchScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer()).build());
  }

  private void openCategories()
  {
    // Details in UiHelpers.createSettingsAction()
    if (getScreenManager().getTop() != this)
      return;
    getScreenManager().push(new CategoriesScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer()));
  }

  private void openBookmarks()
  {
    // Details in UiHelpers.createSettingsAction()
    if (getScreenManager().getTop() != this)
      return;
    getScreenManager().push(
        new BookmarkCategoriesScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer()));
  }

  private void openPlace(@Nullable PlaceShortcut place)
  {
    // Details in UiHelpers.createSettingsAction()
    if (place == null || getScreenManager().getTop() != this)
      return;
    getScreenManager().push(new PlaceScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                                .setMapObject(VoltCarPlaces.toMapObject(place))
                                .build());
  }

  private void openSettings()
  {
    // Details in UiHelpers.createSettingsAction()
    if (getScreenManager().getTop() != this)
      return;
    getScreenManager().push(new SettingsScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer()));
  }
}
