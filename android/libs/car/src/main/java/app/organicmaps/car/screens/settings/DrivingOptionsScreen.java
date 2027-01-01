package app.organicmaps.car.screens.settings;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.VoltCarAvoids;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.Router;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.routing.RoutingOptions;
import app.organicmaps.sdk.settings.RoadType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class DrivingOptionsScreen extends BaseMapScreen
{
  public static final Object DRIVING_OPTIONS_RESULT_CHANGED = 0x1;

  /// Volt: one list of the router's road types and of VoltNav's own choices, both shared with the phone.
  private record
      DrivingOption(@NonNull String title, @NonNull BooleanSupplier isOn, @NonNull Consumer<Boolean> set, boolean wasOn)
  {
  }

  @NonNull
  private final List<DrivingOption> mDrivingOptions = new ArrayList<>();

  public DrivingOptionsScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                              @NonNull Renderer surfaceRenderer)
  {
    super(carContext, organicMapsContext, surfaceRenderer);

    addRoadType(RoadType.Toll, R.string.avoid_tolls);
    addRoadType(RoadType.Motorway, R.string.avoid_motorways);
    addVoltAvoids();
    addRoadType(RoadType.Ferry, R.string.avoid_ferry);
    addRoadType(RoadType.Dirty, R.string.avoid_unpaved);
    keepWithinHostLimit();
  }

  private void addRoadType(@NonNull RoadType roadType, @StringRes int title)
  {
    addOption(getCarContext().getString(title), () -> RoutingOptions.hasOption(Router.Vehicle, roadType), on -> {
      if (on)
        RoutingOptions.addOption(Router.Vehicle, roadType);
      else
        RoutingOptions.removeOption(Router.Vehicle, roadType);
    });
  }

  private void addVoltAvoids()
  {
    final VoltCarAvoids.Source source = VoltCarAvoids.get();
    if (source == null)
      return;
    for (VoltCarAvoids.Item avoid : source.items())
      addOption(avoid.title(),
                ()
                    -> source.items().stream().anyMatch(item -> item.id().equals(avoid.id()) && item.on()),
                on -> source.set(avoid.id(), on));
  }

  private void addOption(@NonNull String title, @NonNull BooleanSupplier isOn, @NonNull Consumer<Boolean> set)
  {
    mDrivingOptions.add(new DrivingOption(title, isOn, set, isOn.getAsBoolean()));
  }

  /// The rows are chosen once, as the host counts other rows as another screen. An option that is on is never hidden
  /// before one that is off: the driver must see what shapes the route.
  private void keepWithinHostLimit()
  {
    final int limit = getCarContext()
                          .getCarService(ConstraintManager.class)
                          .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
    for (int i = mDrivingOptions.size() - 1; i >= 0 && mDrivingOptions.size() > limit; i--)
      if (!mDrivingOptions.get(i).wasOn())
        mDrivingOptions.remove(i);
    while (mDrivingOptions.size() > limit)
      mDrivingOptions.remove(mDrivingOptions.size() - 1);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final MapWithContentTemplate.Builder builder = new MapWithContentTemplate.Builder();
    builder.setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()));
    builder.setContentTemplate(createDrivingOptionsListTemplate());
    return builder.build();
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    super.onStop(owner);
    for (final DrivingOption drivingOption : mDrivingOptions)
    {
      if (drivingOption.wasOn() != drivingOption.isOn().getAsBoolean())
      {
        setResult(DRIVING_OPTIONS_RESULT_CHANGED);
        return;
      }
    }
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(Action.BACK);
    builder.setTitle(getCarContext().getString(R.string.driving_options_title));
    return builder.build();
  }

  @NonNull
  private ListTemplate createDrivingOptionsListTemplate()
  {
    final ItemList.Builder builder = new ItemList.Builder();
    for (final DrivingOption drivingOption : mDrivingOptions)
      builder.addItem(createDrivingOptionsToggle(drivingOption));
    return new ListTemplate.Builder().setHeader(createHeader()).setSingleList(builder.build()).build();
  }

  @NonNull
  private Row createDrivingOptionsToggle(@NonNull DrivingOption option)
  {
    final Toggle.OnCheckedChangeListener listener = (isChecked) ->
    {
      option.set().accept(isChecked);
      invalidate();
    };
    return new Row.Builder()
        .setTitle(option.title())
        .setToggle(new Toggle.Builder(listener).setChecked(option.isOn().getAsBoolean()).build())
        .build();
  }
}
