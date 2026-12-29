package app.organicmaps.car.screens;

import static android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

import android.content.Intent;
import android.location.Location;
import android.net.Uri;
import android.text.SpannableString;
import android.text.TextUtils;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.DistanceSpan;
import androidx.car.app.model.DurationSpan;
import androidx.car.app.model.ForegroundCarColorSpan;
import androidx.car.app.model.Header;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.download.DownloadMapsScreenBuilder;
import app.organicmaps.car.screens.settings.DrivingOptionsScreen;
import app.organicmaps.car.util.Colors;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.routing.ResultCodesHelper;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.Router;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.bookmarks.data.Metadata;
import app.organicmaps.sdk.car.OnBackPressedCallback;
import app.organicmaps.sdk.car.RoutingHelpers;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.util.Config;
import java.util.Objects;
import java.util.function.Consumer;

public class PlaceScreen extends BaseMapScreen implements OnBackPressedCallback.Callback, RoutingController.Container
{
  private static final String FIGURES_SEPARATOR = " · ";

  public static final Router ROUTER = Router.Vehicle;

  @Nullable
  private MapObject mMapObject;

  @NonNull
  private final RoutingController mRoutingController;

  @NonNull
  private final OnBackPressedCallback mOnBackPressedCallback;

  private final boolean mIsDebug;

  // Volt: the state on screen. Each redraw counts for the host, so only a new state makes one.
  @NonNull
  private VoltCarPreparation.State mPreparation = VoltCarPreparation.State.NOTHING_TO_CHECK;
  @Nullable
  private VoltCarPreparation.Source mPreparationSource;
  private boolean mShowsPositionWait;
  private boolean mShowsTripDetails;
  @NonNull
  private final Runnable mPreparationListener = this::onPreparationChanged;
  @NonNull
  private final LocationListener mFirstPositionListener = this::onPosition;
  @NonNull
  private final VoltCarPlanningCamera mCamera;

  private PlaceScreen(@NonNull Builder builder)
  {
    super(builder.mCarContext, builder.mOrganicMapsContext, builder.mSurfaceRenderer);
    mMapObject = builder.mMapObject;
    mRoutingController = RoutingController.get();
    mOnBackPressedCallback = new OnBackPressedCallback(getCarContext(), this);
    mIsDebug = builder.mIsDebug;
    mCamera = new VoltCarPlanningCamera(builder.mSurfaceRenderer);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final MapWithContentTemplate.Builder builder = new MapWithContentTemplate.Builder();
    builder.setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()));
    builder.setActionStrip(UiHelpers.createSettingsActionStrip(this, getSurfaceRenderer()));
    builder.setContentTemplate(createPaneTemplate());
    return builder.build();
  }

  @Override
  public void onCreate(@NonNull LifecycleOwner owner)
  {
    super.onCreate(owner);
    if (mRoutingController.isFollowingTrack())
    {
      finish();
      return;
    }
    if (mRoutingController.isNavigating() && mRoutingController.getLastRouterType() == ROUTER)
    {
      showNavigation(true);
      return;
    }

    mRoutingController.attach(this);
    mPreparationSource = VoltCarPreparation.get();
    if (mPreparationSource != null)
      mPreparationSource.addListener(mPreparationListener);
    // Volt: without a place, the session restored a trip, which may still wait for its first position.
    if (mMapObject != null)
    {
      final boolean isPlanningMode = mRoutingController.isPlanning();
      final boolean hasIncorrectEndPoint =
          isPlanningMode && (!MapObject.same(mMapObject, mRoutingController.getEndPoint()));
      final boolean hasIncorrectRouterType = mRoutingController.getLastRouterType() != ROUTER;
      if (hasIncorrectRouterType)
      {
        mRoutingController.setRouterType(ROUTER);
        if (isPlanningMode)
          mRoutingController.rebuildLastRoute();
        else
          mRoutingController.prepare(getLocationHelper().getMyPosition(), mMapObject);
      }
      else if (hasIncorrectEndPoint || !isPlanningMode)
      {
        mRoutingController.prepare(getLocationHelper().getMyPosition(), mMapObject);
      }
    }
    getLocationHelper().addListener(mFirstPositionListener);
    mCamera.open();
  }

  private void onPreparationChanged()
  {
    if (!mPreparation.equals(VoltCarPreparation.state()) || mShowsTripDetails != hasTripDetails())
      invalidate();
  }

  private boolean hasTripDetails()
  {
    return mRoutingController.isBuilt() && VoltCarPreparation.hasDetails();
  }

  /// Volt: a destination chosen before the first position has no route until its start is known.
  private void onPosition(@NonNull Location location)
  {
    final MapObject position = getLocationHelper().getMyPosition();
    if (position == null)
      return;
    if (mRoutingController.isPlanning() && waitsForStartPoint())
      mRoutingController.setStartPoint(position);
    if (mShowsPositionWait)
      invalidate();
  }

  private boolean waitsForStartPoint()
  {
    if (mRoutingController.isFollowingTrack())
      return false;
    if (!mRoutingController.isPlanning())
      return mMapObject == null && getLocationHelper().getMyPosition() == null;
    return mRoutingController.getStartPoint() == null;
  }

  @Override
  public void onResume(@NonNull LifecycleOwner owner)
  {
    super.onResume(owner);
    if (mRoutingController.isFollowingTrack())
    {
      finish();
      return;
    }
    mRoutingController.attach(this);
    mRoutingController.restore();
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    super.onDestroy(owner);
    getLocationHelper().removeListener(mFirstPositionListener);
    mCamera.close();
    if (mPreparationSource != null)
      mPreparationSource.removeListener(mPreparationListener);
    if (mRoutingController.isPlanning())
      mRoutingController.onSaveState(this);
    mRoutingController.detach(this);
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(Action.BACK);
    // The same title for every state: the host then counts a new one as a refresh.
    builder.setTitle(getCarContext().getString(R.string.volt_car_trip));
    getCarContext().getOnBackPressedDispatcher().addCallback(this, mOnBackPressedCallback);
    mShowsTripDetails = hasTripDetails();
    if (mShowsTripDetails)
      builder.addEndHeaderAction(createTripDetailsAction());
    builder.addEndHeaderAction(createDrivingOptionsAction());
    return builder.build();
  }

  @NonNull
  private Action createTripDetailsAction()
  {
    return new Action.Builder()
        .setIcon(VoltCarIcons.tinted(getCarContext(), R.drawable.ic_volt_car_route, CarColor.DEFAULT))
        .setOnClickListener(() -> {
          final VoltCarPreparation.Source source = mPreparationSource;
          if (source != null && getScreenManager().getTop() == this)
            withRoomFor(1,
                        place
                        -> place.getScreenManager().push(new VoltCarRoutesScreen(
                            getCarContext(), getOrganicMapsContext(), getSurfaceRenderer(), source)));
        })
        .build();
  }

  @NonNull
  private PaneTemplate createPaneTemplate()
  {
    final PaneTemplate.Builder builder = new PaneTemplate.Builder(createPane());
    builder.setHeader(createHeader());
    return builder.build();
  }

  @NonNull
  private Pane createPane()
  {
    final Pane.Builder builder = new Pane.Builder();
    final RoutingInfo routingInfo = Framework.nativeGetRouteFollowingInfo();
    mPreparation = VoltCarPreparation.state();

    mShowsPositionWait = routingInfo == null && waitsForStartPoint();
    if (mShowsPositionWait)
    {
      if (mMapObject != null)
        builder.addRow(getPlaceDescription());
      builder.addRow(routeRow(R.drawable.ic_location_off)
                         .addText(getCarContext().getString(R.string.volt_car_position_waiting))
                         .addText(getCarContext().getString(R.string.volt_car_position_check))
                         .build());
      if (mMapObject != null)
        addOpeningHours(builder);
      return builder.build();
    }

    final boolean failed = mRoutingController.isErrorEncountered();
    // Volt: the place is known before its route, which may take long: a spinner alone would not say what is awaited.
    if (mMapObject == null)
      mMapObject = mRoutingController.getEndPoint();
    if (mMapObject == null)
    {
      builder.setLoading(true);
      return builder.build();
    }

    builder.addRow(getPlaceDescription());
    if (routingInfo != null)
      builder.addRow(getPlaceRouteInfo(routingInfo));
    else if (failed)
      builder.addRow(routeRow(R.drawable.ic_volt_warning)
                         .addText(getCarContext().getString(R.string.unable_to_calc_alert_title))
                         .build());
    else
      builder.addRow(routeRow(R.drawable.ic_volt_car_route)
                         .addText(getCarContext().getString(R.string.volt_car_route_computing))
                         .build());
    addOpeningHours(builder);

    createPaneActions(builder);

    return builder.build();
  }

  /// One title whatever its state: the host then takes a new state as a refresh.
  @NonNull
  private Row.Builder routeRow(@DrawableRes int icon)
  {
    return VoltCarIcons.setIcon(new Row.Builder(), getCarContext(), icon)
        .setTitle(getCarContext().getString(R.string.volt_car_route_row));
  }

  private void addOpeningHours(@NonNull Pane.Builder builder)
  {
    final Row placeOpeningHours =
        UiHelpers.getPlaceOpeningHoursRow(Objects.requireNonNull(mMapObject), getCarContext());
    if (placeOpeningHours != null)
      builder.addRow(placeOpeningHours);
  }

  @NonNull
  private Row getPlaceDescription()
  {
    Objects.requireNonNull(mMapObject);

    final Row.Builder builder = new Row.Builder();
    VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_volt_car_pin);
    builder.setTitle(mMapObject.getTitle());
    if (!mMapObject.getPreviewSubtitle().isEmpty())
      builder.addText(mMapObject.getPreviewSubtitle());
    String address = mMapObject.getAddress();
    if (address.isEmpty())
      address = Framework.nativeGetAddress(mMapObject.getLat(), mMapObject.getLon());
    if (!address.isEmpty())
      builder.addText(address);
    return builder.build();
  }

  @NonNull
  private Row getPlaceRouteInfo(@NonNull RoutingInfo routingInfo)
  {
    final Row.Builder builder = routeRow(R.drawable.ic_volt_car_route);

    // Duration, then distance: each blank is replaced by the host's own wording.
    final SpannableString figures = new SpannableString(" " + FIGURES_SEPARATOR + " ");
    final int last = figures.length() - 1;
    figures.setSpan(DurationSpan.create(VoltCarTripSource.destinationSeconds(routingInfo)), 0, 1,
                    SPAN_EXCLUSIVE_EXCLUSIVE);
    figures.setSpan(DistanceSpan.create(RoutingHelpers.createDistance(routingInfo.distToTarget)), last, last + 1,
                    SPAN_EXCLUSIVE_EXCLUSIVE);
    figures.setSpan(ForegroundCarColorSpan.create(Colors.DISTANCE), last, last + 1, SPAN_EXCLUSIVE_EXCLUSIVE);
    builder.addText(figures);
    // In this row, not one of its own: the host only takes a redraw as a refresh when the rows stay the same.
    if (mPreparation.text() != null)
    {
      final SpannableString text = new SpannableString(mPreparation.text());
      if (mPreparation.warning())
        text.setSpan(ForegroundCarColorSpan.create(CarColor.YELLOW), 0, text.length(), SPAN_EXCLUSIVE_EXCLUSIVE);
      builder.addText(text);
    }
    if (mPreparation.warning())
      VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_volt_warning, CarColor.YELLOW);

    return builder.build();
  }

  private void createPaneActions(@NonNull Pane.Builder builder)
  {
    Objects.requireNonNull(mMapObject);

    final String phones = mMapObject.getMetadata(Metadata.MetadataType.FMD_PHONE_NUMBER);
    if (!TextUtils.isEmpty(phones))
    {
      final String phoneNumber = phones.split(";", 2)[0].trim();
      final Action.Builder openDialBuilder = new Action.Builder();
      openDialBuilder.setIcon(
          new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_phone)).build());
      openDialBuilder.setOnClickListener(
          () -> getCarContext().startCarApp(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phoneNumber))));
      builder.addAction(openDialBuilder.build());
    }

    if (!mRoutingController.isBuilt())
    {
      if (mRoutingController.isErrorEncountered())
        builder.addAction(new Action.Builder()
                              .setTitle(getCarContext().getString(R.string.downloader_retry))
                              .setOnClickListener(this::retryRoute)
                              .build());
      return;
    }
    if (mPreparation.asksLevel())
      addLevelAction(builder);
    if (!mPreparation.canStart())
      return;

    final int preparedGeneration = mPreparation.generation();
    final Action.Builder startRouteBuilder = new Action.Builder();
    startRouteBuilder.setBackgroundColor(Colors.START_NAVIGATION);
    // Volt: no FLAG_DEFAULT, Google's host presses such a button by itself after a few seconds.
    startRouteBuilder.setTitle(
        getCarContext().getString(mPreparation.warning() ? R.string.volt_car_start_anyway : R.string.p2p_start));
    startRouteBuilder.setIcon(
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_follow_and_rotate)).build());
    startRouteBuilder.setOnClickListener(() -> {
      // The host can deliver a cached road Start after the phone has opened a track preview.
      if (mRoutingController.isFollowingTrack())
        return;
      // Volt: nor launch another result than the one on screen when it was pressed.
      final VoltCarPreparation.State now = VoltCarPreparation.state();
      if (!now.canStart() || now.generation() != preparedGeneration)
      {
        CarToast.makeText(getCarContext(), R.string.volt_car_trip_changed, CarToast.LENGTH_LONG).show();
        invalidate();
        return;
      }
      start();
    });

    builder.addAction(startRouteBuilder.build());
  }

  /// Volt: whether the prepared trip misses nothing: neither its route, nor the level, nor enough reach.
  public static boolean canStartAtOnce()
  {
    final RoutingController routing = RoutingController.get();
    final VoltCarPreparation.State now = VoltCarPreparation.state();
    return routing.isPlanning() && routing.isBuilt() && !routing.isFollowingTrack() && now.canStart() && !now.warning()
 && !now.asksLevel();
  }

  /// Volt: the driver asked for this trip's start on another screen. When it changed since, this one says why.
  public void startIfReady()
  {
    if (canStartAtOnce())
      start();
  }

  private void start()
  {
    Config.acceptRoutingDisclaimer();
    if (mPreparation.warning() && mPreparationSource != null)
      mPreparationSource.onStartAnyway();
    mRoutingController.start();
    if (mRoutingController.isNavigating() || mPreparationSource == null)
      return;
    // The phone says why too, but nobody looks at it: the position is awaited, or the trip is worked out again for now.
    CarToast
        .makeText(
            getCarContext(),
            mPreparationSource.waitsForPosition() ? R.string.volt_car_start_waiting : R.string.volt_car_trip_changed,
            CarToast.LENGTH_LONG)
        .show();
  }

  private void retryRoute()
  {
    if (mRoutingController.isFollowingTrack())
      return;
    mRoutingController.checkAndBuildRoute();
    invalidate();
  }

  private void addLevelAction(@NonNull Pane.Builder builder)
  {
    final VoltCarVehicle.Source vehicle = VoltCarVehicle.get();
    if (vehicle == null)
      return;
    builder.addAction(new Action.Builder()
                          .setTitle(getCarContext().getString(R.string.volt_car_level_enter))
                          .setOnClickListener(()
                                              // Its level page comes on top.
                                              -> withRoomFor(2,
                                                             place
                                                             -> place.getScreenManager().push(new VoltCarVehicleScreen(
                                                                 getCarContext(), getOrganicMapsContext(),
                                                                 getSurfaceRenderer(), vehicle))))
                          .build());
  }

  @NonNull
  private Action createDrivingOptionsAction()
  {
    return new Action.Builder()
        .setIcon(VoltCarIcons.tinted(getCarContext(), R.drawable.ic_volt_car_options, CarColor.DEFAULT))
        .setOnClickListener(()
                                -> withRoomFor(1,
                                               place
                                               -> place.getScreenManager().pushForResult(
                                                   new DrivingOptionsScreen(getCarContext(), getOrganicMapsContext(),
                                                                            getSurfaceRenderer()),
                                                   place::onDrivingOptionsResult)))
        .build();
  }

  private void onDrivingOptionsResult(@Nullable Object result)
  {
    if (result == null || result != DrivingOptionsScreen.DRIVING_OPTIONS_RESULT_CHANGED)
      return;

    // Driving Options changed. Let's rebuild the route
    mRoutingController.rebuildLastRoute();
  }

  @Override
  public void onBackPressed()
  {
    // Back can arrive while this screen is being removed for a phone track.
    if (mRoutingController.isFollowingTrack())
    {
      finish();
      return;
    }
    mRoutingController.cancel();
    mCamera.backToTheCar();
    if (mPreparationSource != null)
      mPreparationSource.onPlanningClosed();
  }

  @Override
  public void showNavigation(boolean show)
  {
    // A routing callback can reach the previous container before its lifecycle ends.
    if (show && !mRoutingController.isFollowingTrack())
    {
      getScreenManager().popToRoot();
      getScreenManager().push(
          new NavigationScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
              .setDebugMode(mIsDebug)
              .build());
    }
  }

  @Override
  public void onBuiltRoute()
  {
    Framework.nativeDeactivateMapSelectionCircle(true);
    // Volt: the place opened here knows its address and hours, the route's end point may not.
    final MapObject end = mRoutingController.getEndPoint();
    if (mMapObject == null || !MapObject.same(mMapObject, end))
      mMapObject = end;
    mCamera.onRoute();
    invalidate();
  }

  @Override
  public void onPlanningCancelled()
  {
    Framework.nativeDeactivateMapSelectionCircle(true);
  }

  @Override
  public void onCommonBuildError(int lastResultCode, @NonNull String[] lastMissingMaps)
  {
    // Saved route points are loaded after this screen is created.
    if (mMapObject == null)
      mMapObject = Objects.requireNonNull(mRoutingController.getEndPoint());
    if (ResultCodesHelper.isMoreMapsNeeded(lastResultCode) && mRoutingController.isBuilt())
    {
      // Volt: the trip is there, more maps could only improve it. The driver came for the trip.
      CarToast.makeText(getCarContext(), R.string.volt_car_maps_optional, CarToast.LENGTH_LONG).show();
      invalidate();
    }
    else if (ResultCodesHelper.isDownloadable(lastResultCode, lastMissingMaps.length))
      // The download, then its possible failure, come on top.
      withRoomFor(2, place -> place.offerMaps(lastResultCode, lastMissingMaps));
    else
    {
      CarToast.makeText(getCarContext(), R.string.unable_to_calc_alert_title, CarToast.LENGTH_LONG).show();
      invalidate();
    }
  }

  private void offerMaps(int resultCode, @NonNull String[] missingMaps)
  {
    getScreenManager().pushForResult(
        new DownloadMapsScreenBuilder(getCarContext(), getOrganicMapsContext())
            .setDownloaderType(DownloadMapsScreenBuilder.DownloaderType.BuildRoute)
            .setMissingMaps(missingMaps)
            .setResultCode(resultCode)
            .build(),
        (result) -> {
          if (Boolean.FALSE.equals(result))
            CarToast.makeText(getCarContext(), R.string.unable_to_calc_alert_title, CarToast.LENGTH_LONG).show();
          else
            mRoutingController.checkAndBuildRoute();
          invalidate();
        });
  }

  /// Volt: opens screens over this one, or over the same trip reopened from home when the host would refuse them.
  private void withRoomFor(int next, @NonNull Consumer<PlaceScreen> open)
  {
    if (VoltCarSteps.hasRoomFor(getScreenManager(), next))
    {
      open.accept(this);
      return;
    }
    final MapObject place = mMapObject;
    VoltCarSteps.fromHome(getScreenManager(), () -> {
      final PlaceScreen copy = new Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                                   .setMapObject(place)
                                   .setDebugMode(mIsDebug)
                                   .build();
      copy.getScreenManager().push(copy);
      open.accept(copy);
    });
  }

  @Override
  public void onDrivingOptionsBuildError()
  {
    onCommonBuildError(-1, new String[0]);
  }

  /**
   * A builder of {@link PlaceScreen}.
   */
  public static final class Builder
  {
    @NonNull
    private final CarContext mCarContext;
    @NonNull
    private final OrganicMaps mOrganicMapsContext;
    @NonNull
    private final Renderer mSurfaceRenderer;
    @Nullable
    private MapObject mMapObject;
    private boolean mIsDebug;

    public Builder(@NonNull final CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                   @NonNull final Renderer surfaceRenderer)
    {
      mCarContext = carContext;
      mOrganicMapsContext = organicMapsContext;
      mSurfaceRenderer = surfaceRenderer;
    }

    @NonNull
    public Builder setMapObject(@Nullable MapObject mapObject)
    {
      mMapObject = mapObject;
      return this;
    }

    @NonNull
    public Builder setDebugMode(boolean isDebug)
    {
      mIsDebug = isDebug;
      return this;
    }

    @NonNull
    public PlaceScreen build()
    {
      return new PlaceScreen(this);
    }
  }
}
