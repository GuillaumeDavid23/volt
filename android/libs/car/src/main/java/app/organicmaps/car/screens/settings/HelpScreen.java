package app.organicmaps.car.screens.settings;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.Item;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.search.SearchScreen;
import app.organicmaps.car.screens.search.VoltCarSearchDiagnostics;
import app.organicmaps.car.screens.search.VoltCarVoice;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.util.DateUtils;

public class HelpScreen extends BaseMapScreen
{
  @NonNull
  private final VoltCarDataProbe mCarData;
  @NonNull
  private final VoltCarVoice mVoice;

  public HelpScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                    @NonNull Renderer surfaceRenderer)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
    mCarData = new VoltCarDataProbe(carContext, this::invalidate);
    mVoice = new VoltCarVoice(carContext, this::onVoiceText);
  }

  @Override
  public void onCreate(@NonNull LifecycleOwner owner)
  {
    super.onCreate(owner);
    if (VoltCarDataProbe.isAvailable(getCarContext()))
      mCarData.start();
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    mVoice.cancel();
    super.onStop(owner);
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    mCarData.stop();
    super.onDestroy(owner);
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

  /// Volt: the text heard by the diagnostic microphone goes through the same search as Android Auto's.
  private void onVoiceText(@NonNull String text)
  {
    if (getScreenManager().getTop() == this)
      getScreenManager().push(new SearchScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                                  .setQuery(text)
                                  .build());
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(Action.BACK);
    builder.setTitle(getCarContext().getString(R.string.help));
    return builder.build();
  }

  @NonNull
  private ListTemplate createSettingsListTemplate()
  {
    final ItemList.Builder builder = new ItemList.Builder();
    builder.addItem(createVersionInfo());
    builder.addItem(createDataVersionInfo());
    // Volt: what the car reports through Android Auto, to check on a road test whether it exposes its battery.
    if (VoltCarDataProbe.isAvailable(getCarContext()))
    {
      builder.addItem(new Row.Builder()
                          .setTitle(getCarContext().getString(R.string.volt_car_data_title))
                          .addText(mCarData.modelText())
                          .addText(mCarData.energyText())
                          .build());
    }
    // Volt: how far the last car search went, to tell a dictation Android Auto never delivered from an empty search.
    builder.addItem(new Row.Builder()
                        .setTitle(getCarContext().getString(R.string.volt_car_search_diag_title))
                        .addText(VoltCarSearchDiagnostics.lastSearchText(getCarContext()))
                        .addText(getCarContext().getString(R.string.volt_car_search_diag_installed_by,
                                                           VoltCarSearchDiagnostics.installSource(getCarContext())))
                        .build());
    if (VoltCarVoice.isAvailable(getCarContext()))
    {
      builder.addItem(new Row.Builder()
                          .setTitle(getCarContext().getString(R.string.volt_car_voice_test))
                          .addText(getCarContext().getString(R.string.volt_car_voice_test_text))
                          .setOnClickListener(ParkedOnlyOnClickListener.create(mVoice::onTap))
                          .build());
    }
    return new ListTemplate.Builder().setHeader(createHeader()).setSingleList(builder.build()).build();
  }

  @NonNull
  private Item createVersionInfo()
  {
    return new Row.Builder()
        .setTitle(getCarContext().getString(app.organicmaps.branding.R.string.app_name))
        .addText(getOrganicMapsContext().getVersionName())
        .build();
  }

  @NonNull
  private Item createDataVersionInfo()
  {
    return new Row.Builder()
        .setTitle(getCarContext().getString(R.string.data_version, ""))
        .addText(DateUtils.getShortDateFormatter().format(Framework.getDataVersion()))
        .build();
  }
}
