package app.organicmaps.car.screens;

import static android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

import android.text.SpannableString;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.ForegroundCarColorSpan;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.SectionedItemList;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import java.util.List;

/// Volt: the routes proposed for the trip being prepared and the charges planned on the shown one. The phone and the
/// car read the same trip: a route chosen on either is the one both show.
final class VoltCarRoutesScreen extends BaseMapScreen
{
  @NonNull
  private final VoltCarPreparation.Source mSource;
  // The last complete trip: while another one is prepared the list stays, and its routes can no longer be chosen.
  @NonNull
  private VoltCarPreparation.Trip mTrip = new VoltCarPreparation.Trip(List.of(), List.of());
  private boolean mIsShown;
  @NonNull
  private final Runnable mListener = this::onPreparationChanged;

  VoltCarRoutesScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                      @NonNull Renderer surfaceRenderer, @NonNull VoltCarPreparation.Source source)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
    mSource = source;
  }

  @Override
  public void onStart(@NonNull LifecycleOwner owner)
  {
    super.onStart(owner);
    mSource.addListener(mListener);
    onPreparationChanged();
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    mSource.removeListener(mListener);
    super.onStop(owner);
  }

  private void onPreparationChanged()
  {
    final VoltCarPreparation.Trip trip = mSource.trip();
    if (trip == null || trip.equals(mTrip))
      return;
    if (mIsShown && !rowTitles(trip).equals(rowTitles(mTrip)))
      leave();
    else
      invalidate();
  }

  /// The host counts a list with other rows as one more screen, and may have no room left for it: the driver opens it
  /// again from the trip.
  private void leave()
  {
    CarToast.makeText(getCarContext(), R.string.volt_car_routes_changed, CarToast.LENGTH_LONG).show();
    finish();
  }

  @NonNull
  private static List<List<String>> rowTitles(@NonNull VoltCarPreparation.Trip trip)
  {
    return List.of(trip.routes().stream().map(VoltCarPreparation.Route::title).toList(),
                   trip.stops().stream().map(VoltCarPreparation.Stop::name).toList());
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    mIsShown = true;
    final VoltCarPreparation.Trip trip = mSource.trip();
    if (trip != null)
      mTrip = trip;
    final ListTemplate.Builder list =
        new ListTemplate.Builder().setHeader(new Header.Builder()
                                                 .setStartHeaderAction(Action.BACK)
                                                 .setTitle(getCarContext().getString(R.string.volt_car_trip_details))
                                                 .build());
    if (mTrip.isEmpty())
      list.setSingleList(new ItemList.Builder()
                             .setNoItemsMessage(getCarContext().getString(R.string.volt_car_trip_no_details))
                             .build());
    if (!mTrip.routes().isEmpty())
      list.addSectionedList(
          SectionedItemList.create(createRoutes(), getCarContext().getString(R.string.volt_car_routes)));
    if (!mTrip.stops().isEmpty())
      list.addSectionedList(
          SectionedItemList.create(createStops(), getCarContext().getString(R.string.volt_car_planned_charges)));
    return new MapWithContentTemplate.Builder()
        .setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()))
        .setContentTemplate(list.build())
        .build();
  }

  @NonNull
  private ItemList createRoutes()
  {
    final ItemList.Builder rows = new ItemList.Builder();
    mTrip.routes().stream().limit(limit()).forEach(route -> rows.addItem(createRoute(route)));
    return rows.build();
  }

  @NonNull
  private Row createRoute(@NonNull VoltCarPreparation.Route route)
  {
    final Row.Builder row =
        VoltCarIcons.setIcon(new Row.Builder(), getCarContext(),
                             route.shown() ? R.drawable.ic_radio_button_checked : R.drawable.ic_radio_button_unchecked);
    row.setTitle(route.title()).addText(route.road());
    if (route.energy() != null)
    {
      final SpannableString energy = new SpannableString(route.energy());
      if (route.warning())
        energy.setSpan(ForegroundCarColorSpan.create(CarColor.YELLOW), 0, energy.length(), SPAN_EXCLUSIVE_EXCLUSIVE);
      row.addText(energy);
    }
    return row.setOnClickListener(() -> choose(route)).build();
  }

  /// Every charge counts: those the host has no room for are at least announced.
  @NonNull
  private ItemList createStops()
  {
    final ItemList.Builder rows = new ItemList.Builder();
    final int total = mTrip.stops().size();
    final int room = Math.max(1, limit() - mTrip.routes().size());
    final int shown = total <= room ? total : room - 1;
    for (VoltCarPreparation.Stop stop : mTrip.stops().subList(0, shown))
      rows.addItem(VoltCarIcons.setIcon(new Row.Builder(), getCarContext(), R.drawable.ic_volt_car_battery)
                       .setTitle(stop.name())
                       .addText(stop.detail())
                       .build());
    if (shown < total)
      rows.addItem(new Row.Builder()
                       .setTitle(getCarContext().getResources().getQuantityString(R.plurals.volt_car_more_charges,
                                                                                  total - shown, total - shown))
                       .build());
    return rows.build();
  }

  private int limit()
  {
    return getCarContext()
        .getCarService(ConstraintManager.class)
        .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
  }

  /// The trip screen below shows what the choice gives: the charges are planned again on the new route.
  private void choose(@NonNull VoltCarPreparation.Route route)
  {
    if (route.shown() || mSource.choose(route))
      finish();
    else
      leave();
  }
}
