package app.organicmaps.car.screens.settings;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.Item;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.VoltCarRoadEvents;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.Config;

public class SettingsScreen extends BaseMapScreen
{
  /// Volt: the result when the driver wants to stop the guidance; the guidance screen asks for a confirmation.
  public static final String STOP_GUIDANCE = "volt_stop_guidance";

  private interface PrefsGetter
  {
    boolean get();
  }

  private interface PrefsSetter
  {
    void set(boolean newValue);
  }

  public SettingsScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                        @NonNull Renderer surfaceRenderer)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final MapWithContentTemplate.Builder builder = new MapWithContentTemplate.Builder();
    builder.setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()));
    builder.setContentTemplate(createSettingsListTemplate());
    return builder.build();
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(Action.BACK);
    builder.setTitle(getCarContext().getString(R.string.settings));
    return builder.build();
  }

  @NonNull
  private ListTemplate createSettingsListTemplate()
  {
    final ItemList.Builder builder = new ItemList.Builder();
    // Volt: the host may allow no more than 6 rows, so what matters on the road takes the place of the transliteration,
    // then of the 3D buildings.
    final boolean events = VoltCarRoadEvents.hasEvents();
    final boolean guidance = RoutingController.get().isNavigating();
    if (guidance)
      builder.addItem(createStopItem());
    if (events)
      builder.addItem(createRoadEventsItem());
    builder.addItem(createThemeItem());
    builder.addItem(createRoutingOptionsItem());
    if (!events || !guidance)
      builder.addItem(create3dBuildingsItem());
    builder.addItem(createSharedPrefsToggle(R.string.volt_car_big_font, R.drawable.ic_volt_car_text,
                                            Config::isLargeFontsSize, Config::setLargeFontsSize));
    if (!events && !guidance)
      builder.addItem(createSharedPrefsToggle(R.string.transliteration_title, R.drawable.ic_volt_car_letters,
                                              Config::isTransliteration, Config::setTransliteration));
    builder.addItem(createHelpItem());
    return new ListTemplate.Builder().setHeader(createHeader()).setSingleList(builder.build()).build();
  }

  @NonNull
  private Item createStopItem()
  {
    return VoltCarIcons.setIcon(new Row.Builder(), getCarContext(), R.drawable.ic_close)
        .setTitle(getCarContext().getString(R.string.volt_car_stop_guidance))
        .setOnClickListener(() -> {
          setResult(STOP_GUIDANCE);
          finish();
        })
        .build();
  }

  @NonNull
  private Item createRoadEventsItem()
  {
    return VoltCarIcons.setIcon(new Row.Builder(), getCarContext(), R.drawable.ic_volt_warning)
        .setTitle(getCarContext().getString(R.string.volt_car_events))
        .setOnClickListener(()
                                -> getScreenManager().push(new VoltCarRoadEvents(
                                    getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())))
        .setBrowsable(true)
        .build();
  }

  @NonNull
  private Item createThemeItem()
  {
    final Row.Builder builder = new Row.Builder();
    builder.setTitle(getCarContext().getString(R.string.pref_map_style_title));
    VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_volt_car_night);
    builder.addText(getCarContext().getString(ThemeUtils.getThemeMode(getCarContext()).getTitleId()));
    builder.setOnClickListener(
        () -> getScreenManager().push(new ThemeScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())));
    builder.setBrowsable(true);
    return builder.build();
  }

  @NonNull
  private Item createRoutingOptionsItem()
  {
    final Row.Builder builder = new Row.Builder();
    builder.setTitle(getCarContext().getString(R.string.driving_options_title));
    VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_volt_car_options);
    builder.setOnClickListener(
        ()
            -> getScreenManager().pushForResult(
                new DrivingOptionsScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer()),
                this::setResult));
    builder.setBrowsable(true);
    return builder.build();
  }

  @NonNull
  private Item create3dBuildingsItem()
  {
    final Framework.Params3dMode _3d = new Framework.Params3dMode();
    Framework.nativeGet3dMode(_3d);

    final Toggle.OnCheckedChangeListener listener = (unused) ->
    {
      Framework.nativeSet3dMode(_3d.enabled, !_3d.buildings);
      invalidate();
    };
    final Row.Builder toggle = new Row.Builder();
    toggle.setTitle(getCarContext().getString(R.string.pref_map_3d_buildings_title));
    VoltCarIcons.setIcon(toggle, getCarContext(), R.drawable.ic_volt_car_buildings);
    toggle.setToggle(new Toggle.Builder(listener).setChecked(_3d.buildings).build());
    return toggle.build();
  }

  @NonNull
  private Item createHelpItem()
  {
    final Row.Builder builder = new Row.Builder();
    builder.setTitle(getCarContext().getString(R.string.help));
    VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_volt_car_help);
    builder.setOnClickListener(
        () -> getScreenManager().push(new HelpScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())));
    builder.setBrowsable(true);
    return builder.build();
  }

  @NonNull
  private Row createSharedPrefsToggle(@StringRes int titleRes, @DrawableRes int icon, @NonNull PrefsGetter getter,
                                      @NonNull PrefsSetter setter)
  {
    final boolean enabled = getter.get();
    final Toggle.OnCheckedChangeListener listener = (unused) ->
    {
      setter.set(!enabled);
      invalidate();
    };
    final Row.Builder toggle = new Row.Builder();
    toggle.setTitle(getCarContext().getString(titleRes));
    VoltCarIcons.setIcon(toggle, getCarContext(), icon);
    toggle.setToggle(new Toggle.Builder(listener).setChecked(enabled).build());
    return toggle.build();
  }
}
