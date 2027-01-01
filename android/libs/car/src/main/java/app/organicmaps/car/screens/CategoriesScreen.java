package app.organicmaps.car.screens;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.search.SearchOnMapScreen;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CategoriesScreen extends BaseMapScreen
{
  /// @param labelResId what the tile shows: the names, which the search needs whole, are cut there.
  private record CategoryData(@StringRes int nameResId, @StringRes int labelResId, @DrawableRes int iconResId)
  {
  }

  private static final CategoryData CHARGING = new CategoryData(
      R.string.volt_car_category_charging, R.string.volt_car_tile_charging, R.drawable.ic_volt_tile_charging);
  private static final CategoryData FUEL =
      new CategoryData(R.string.category_fuel, R.string.category_fuel, R.drawable.ic_volt_tile_fuel);
  private static final List<CategoryData> OTHERS = Arrays.asList(
      new CategoryData(R.string.category_parking, R.string.category_parking, R.drawable.ic_volt_tile_parking),
      new CategoryData(R.string.category_eat, R.string.volt_car_tile_eat, R.drawable.ic_volt_tile_eat),
      new CategoryData(R.string.category_food, R.string.category_food, R.drawable.ic_volt_tile_shop),
      new CategoryData(R.string.category_hotel, R.string.category_hotel, R.drawable.ic_volt_tile_hotel),
      new CategoryData(R.string.category_toilet, R.string.category_toilet, R.drawable.ic_volt_tile_toilet),
      new CategoryData(R.string.category_rv, R.string.volt_car_tile_rv, R.drawable.ic_volt_tile_rv));

  private final int MAX_CATEGORIES_SIZE;

  public CategoriesScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                          @NonNull Renderer surfaceRenderer)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
    final ConstraintManager constraintManager = getCarContext().getCarService(ConstraintManager.class);
    MAX_CATEGORIES_SIZE = constraintManager.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final MapWithContentTemplate.Builder builder = new MapWithContentTemplate.Builder();
    builder.setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()));
    builder.setContentTemplate(createCategoriesListTemplate());
    return builder.build();
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(Action.BACK);
    builder.setTitle(getCarContext().getString(R.string.categories));
    return builder.build();
  }

  @NonNull
  private GridTemplate createCategoriesListTemplate()
  {
    final ItemList.Builder builder = new ItemList.Builder();
    // Volt: what the selected vehicle runs on, both for a plug-in hybrid or while no vehicle is chosen.
    final boolean chosen = VoltCarVehicle.isChosen();
    final List<CategoryData> categories = new ArrayList<>();
    if (!chosen || VoltCarVehicle.hasBattery())
      categories.add(CHARGING);
    if (!chosen || VoltCarVehicle.burnsFuel())
      categories.add(FUEL);
    categories.addAll(OTHERS);
    final int categoriesSize = Math.min(categories.size(), MAX_CATEGORIES_SIZE);
    for (int i = 0; i < categoriesSize; ++i)
    {
      final GridItem.Builder itemBuilder = new GridItem.Builder();
      final String title = getCarContext().getString(categories.get(i).nameResId);
      @DrawableRes
      final int iconResId = categories.get(i).iconResId;

      itemBuilder.setTitle(getCarContext().getString(categories.get(i).labelResId));
      VoltCarIcons.setTile(itemBuilder, getCarContext(), iconResId);
      itemBuilder.setOnClickListener(
          ()
              -> getScreenManager().push(
                  new SearchOnMapScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                      .setCategory(title)
                      .build()));
      builder.addItem(itemBuilder.build());
    }
    return new GridTemplate.Builder().setHeader(createHeader()).setSingleList(builder.build()).build();
  }
}
