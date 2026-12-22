package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import app.organicmaps.car.R;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import java.util.List;

/// Volt: the vehicle used for the trip and its battery level, with where the level comes from. Reading is always
/// possible; every change needs the car to be parked (the host refuses the tap otherwise).
public final class VoltCarVehicleScreen extends BaseMapScreen
{
  private enum Page
  {
    SUMMARY,
    VEHICLES,
    LEVEL
  }

  private static final int DEFAULT_LEVEL = 50;

  @NonNull
  private final VoltCarVehicle.Source mSource;
  @NonNull
  private final Page mPage;
  private int mLevel;

  public VoltCarVehicleScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                              @NonNull Renderer surfaceRenderer, @NonNull VoltCarVehicle.Source source)
  {
    this(carContext, organicMapsContext, surfaceRenderer, source, Page.SUMMARY);
  }

  private VoltCarVehicleScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                               @NonNull Renderer surfaceRenderer, @NonNull VoltCarVehicle.Source source,
                               @NonNull Page page)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
    mSource = source;
    mPage = page;
    final Integer known = source.battery().percent();
    mLevel = known == null ? DEFAULT_LEVEL : known;
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final ListTemplate.Builder list = new ListTemplate.Builder();
    switch (mPage)
    {
    case SUMMARY -> list.setHeader(header(R.string.volt_car_vehicle_title)).setSingleList(createSummary());
    case VEHICLES -> list.setHeader(header(R.string.volt_car_vehicle_choose)).setSingleList(createVehicles());
    case LEVEL -> list.setHeader(header(R.string.volt_car_battery_correct)).setSingleList(createLevel());
    }
    return new MapWithContentTemplate.Builder()
        .setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()))
        .setContentTemplate(list.build())
        .build();
  }

  @NonNull
  private Header header(@StringRes int title)
  {
    return new Header.Builder().setStartHeaderAction(Action.BACK).setTitle(getCarContext().getString(title)).build();
  }

  @NonNull
  private ItemList createSummary()
  {
    final ItemList.Builder rows = new ItemList.Builder();
    final List<VoltCarVehicle.Item> vehicles = mSource.vehicles();
    final Row.Builder vehicle = new Row.Builder().setTitle(getCarContext().getString(R.string.volt_car_vehicle));
    String name = getCarContext().getString(R.string.volt_car_vehicle_none);
    for (VoltCarVehicle.Item item : vehicles)
    {
      if (item.selected())
        name = item.name();
    }
    vehicle.addText(name);
    if (vehicles.size() > 1)
      vehicle.setBrowsable(true).setOnClickListener(whenParked(() -> open(Page.VEHICLES)));
    rows.addItem(vehicle.build());

    final VoltCarVehicle.Battery battery = mSource.battery();
    final Row.Builder level = new Row.Builder().setTitle(getCarContext().getString(R.string.volt_car_battery));
    if (battery.percent() != null)
      level.addText(percent(battery.percent()));
    level.addText(battery.stateText());
    rows.addItem(level.build());
    rows.addItem(new Row.Builder()
                     .setTitle(getCarContext().getString(R.string.volt_car_range))
                     .addText(VoltCarUi.rangeText(getCarContext()))
                     .build());

    if (!battery.measured())
      rows.addItem(row(R.string.volt_car_battery_correct, () -> open(Page.LEVEL)).setBrowsable(true).build());
    return rows.build();
  }

  @NonNull
  private ItemList createVehicles()
  {
    final int limit = getCarContext()
                          .getCarService(ConstraintManager.class)
                          .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
    final ItemList.Builder rows = new ItemList.Builder();
    mSource.vehicles().stream().limit(limit).forEach(item -> {
      final Row.Builder row = new Row.Builder().setTitle(item.name());
      if (item.selected())
        row.addText(getCarContext().getString(R.string.volt_car_vehicle_selected));
      rows.addItem(row.setOnClickListener(whenParked(() -> select(item))).build());
    });
    return rows.build();
  }

  /// The row titles never change: the host then counts a new level as a refresh, not as one more screen.
  @NonNull
  private ItemList createLevel()
  {
    return new ItemList.Builder()
        .addItem(row(R.string.volt_car_battery_save, this::save).addText(percent(mLevel)).build())
        .addItem(row(R.string.volt_car_battery_plus_10, () -> change(10)).build())
        .addItem(row(R.string.volt_car_battery_plus_1, () -> change(1)).build())
        .addItem(row(R.string.volt_car_battery_minus_1, () -> change(-1)).build())
        .addItem(row(R.string.volt_car_battery_minus_10, () -> change(-10)).build())
        .build();
  }

  @NonNull
  private Row.Builder row(@StringRes int title, @NonNull OnClickListener action)
  {
    return new Row.Builder().setTitle(getCarContext().getString(title)).setOnClickListener(whenParked(action));
  }

  @NonNull
  private static OnClickListener whenParked(@NonNull OnClickListener action)
  {
    return ParkedOnlyOnClickListener.create(action);
  }

  @NonNull
  private String percent(int level)
  {
    return getCarContext().getString(R.string.volt_car_battery_percent, level);
  }

  private void open(@NonNull Page page)
  {
    // Details in UiHelpers.createSettingsAction()
    if (getScreenManager().getTop() != this)
      return;
    getScreenManager().push(
        new VoltCarVehicleScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer(), mSource, page));
  }

  private void select(@NonNull VoltCarVehicle.Item item)
  {
    if (mSource.select(item.id()))
      finish();
    else
      CarToast.makeText(getCarContext(), R.string.volt_car_vehicle_locked, CarToast.LENGTH_LONG).show();
  }

  private void change(int points)
  {
    mLevel = Math.max(0, Math.min(100, mLevel + points));
    invalidate();
  }

  private void save()
  {
    mSource.enterLevel(mLevel);
    finish();
  }
}
