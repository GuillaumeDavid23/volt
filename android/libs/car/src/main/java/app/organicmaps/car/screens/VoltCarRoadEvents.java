package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Alert;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.core.graphics.drawable.IconCompat;
import app.organicmaps.car.R;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import fr.hexoria.volt.ev.traffic.RoadEventAhead;
import fr.hexoria.volt.ev.traffic.RoadEventsBoard;

/// Volt: the road events ahead, listed from the settings during guidance, and a short silent alert for a confirmed one
/// that can stop the driver (RoadEventAlert). Nothing is shown until the phone publishes events.
public final class VoltCarRoadEvents extends BaseMapScreen
{
  /// The phone's words.
  public interface Words
  {
    /// What and where: "Accident · A16".
    @NonNull
    String title(@NonNull RoadEventAhead ahead);

    /// How far and how sure.
    @NonNull
    String state(@NonNull RoadEventAhead ahead);

    /// Who reported it and when: the licence of the data requires it wherever an event is shown.
    @NonNull
    String attribution(@NonNull RoadEventAhead ahead);
  }

  private static final int ALERT_ID = 0x7a10;
  private static final long ALERT_DURATION_MS = 10_000;
  private static final long MS_PER_S = 1000;

  @Nullable
  private static volatile Words sWords;

  public VoltCarRoadEvents(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                           @NonNull Renderer surfaceRenderer)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
  }

  public static void setWords(@Nullable Words words)
  {
    sWords = words;
  }

  public static boolean hasEvents()
  {
    return sWords != null && !RoadEventsBoard.getCurrent().isEmpty();
  }

  /// Call on every trip update.
  static void maybeAlert(@NonNull CarContext context)
  {
    final Words words = sWords;
    if (words == null)
      return;
    final RoadEventAhead next =
        RoadEventsBoard.alert.next(RoadEventsBoard.getCurrent(), System.currentTimeMillis() / MS_PER_S);
    if (next == null)
      return;
    context.getCarService(AppManager.class)
        .showAlert(new Alert.Builder(ALERT_ID, CarText.create(words.title(next)), ALERT_DURATION_MS)
                       .setSubtitle(CarText.create(words.state(next) + "\n" + words.attribution(next)))
                       .setIcon(new CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.ic_volt_warning))
                                    .setTint(CarColor.YELLOW)
                                    .build())
                       .build());
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final ItemList.Builder rows = new ItemList.Builder();
    final Words words = sWords;
    if (words == null || !hasEvents())
      rows.setNoItemsMessage(getCarContext().getString(R.string.volt_car_events_none));
    else
    {
      final int limit = getCarContext()
                            .getCarService(ConstraintManager.class)
                            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
      RoadEventsBoard.getCurrent().stream().limit(limit).forEach(ahead
                                                                 -> rows.addItem(new Row.Builder()
                                                                                     .setTitle(words.title(ahead))
                                                                                     .addText(words.state(ahead))
                                                                                     .addText(words.attribution(ahead))
                                                                                     .build()));
    }
    final Header header = new Header.Builder()
                              .setStartHeaderAction(Action.BACK)
                              .setTitle(getCarContext().getString(R.string.volt_car_events))
                              .build();
    return new MapWithContentTemplate.Builder()
        .setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()))
        .setContentTemplate(new ListTemplate.Builder().setHeader(header).setSingleList(rows.build()).build())
        .build();
  }
}
