package app.organicmaps.car.screens;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.NavigationManagerCallback;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.Step;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.navigation.model.Trip;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.settings.DrivingOptionsScreen;
import app.organicmaps.car.screens.settings.SettingsScreen;
import app.organicmaps.car.util.Colors;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.routing.NavigationService;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.RoutingUtils;
import app.organicmaps.sdk.car.renderer.CardsPlace;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.location.LocationUtils;
import app.organicmaps.sdk.routing.JunctionInfo;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.sdk.util.StringUtils;
import app.organicmaps.sdk.util.log.Logger;
import java.util.List;
import java.util.Objects;

public class NavigationScreen extends BaseMapScreen implements RoutingController.Container, NavigationManagerCallback
{
  private static final String TAG = NavigationScreen.class.getSimpleName();

  public static final String MARKER = NavigationScreen.class.getSimpleName();

  private final boolean mIsDebug;
  @NonNull
  private final RoutingController mRoutingController;
  @NonNull
  private final NavigationManager mNavigationManager;
  @NonNull
  private final LocationListener mLocationListener = new LocationListener() {
    @Override
    public void onLocationUpdated(@NonNull Location location)
    {
      mPositionLost = false;
      updateTrip(location);
    }

    // Also when no provider is left.
    @Override
    public void onLocationUpdateTimeout()
    {
      onPositionLost();
    }

    @Override
    public void onLocationDisabled()
    {
      onPositionLost();
    }
  };
  // Volt: no position any more, so the figures on screen are those of the last one.
  private boolean mPositionLost;
  @NonNull
  private final Runnable mTtsStateListener = this::invalidate;

  @NonNull
  private Trip mTrip = new Trip.Builder().setLoading(true).build();
  @Nullable
  private RoutingInfo mLastRoutingInfo;
  private final VoltCarTrip mVoltTrip = new VoltCarTrip();
  @NonNull
  private VoltCarTrip.Shown mVoltShown = VoltCarTrip.Shown.NOTHING;
  /// Off, as Google asks: its car quality guideline NF-2 wants the hour of arrival on the host's card. On, VoltNav
  /// draws the whole card itself: an experiment, never for an open test nor a public release.
  @VisibleForTesting
  static boolean sDrawsTrip = false;
  private boolean mTripDrawn;
  private final VoltCarSpeedAssist mVoltSpeedAssist = new VoltCarSpeedAssist();
  private final VoltCarQuestion mVoltQuestion;
  private final VoltCarJunction mVoltJunction;

  // This value is used to decide whether to display the "trip finished" toast or not
  // False: trip is finished -> show toast
  // True: navigation is cancelled by the user or host -> don't show toast
  private boolean mNavigationCancelled = false;

  private boolean mRouteSimulationEnabled = false;
  private boolean mNavigationLifecycleStarted;
  // Volt: true between navigationStarted() and the host's onStopNavigation() or onDestroy().
  private boolean mHostNavigationActive;

  private NavigationScreen(@NonNull Builder builder)
  {
    super(builder.mCarContext, builder.mOrganicMapsContext, builder.mSurfaceRenderer);
    mIsDebug = builder.mIsDebug;
    mRoutingController = RoutingController.get();
    mNavigationManager = builder.mCarContext.getCarService(NavigationManager.class);
    setMarker(MARKER);
    mVoltQuestion = new VoltCarQuestion(
        getCarContext(), question -> VoltCarVehicleScreen.askLevel(this, getSurfaceRenderer(), question));
    mVoltJunction = new VoltCarJunction(getCarContext(), this::invalidate);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final NavigationTemplate.Builder builder = new NavigationTemplate.Builder();
    builder.setBackgroundColor(Colors.NAVIGATION_TEMPLATE_BACKGROUND);
    builder.setActionStrip(createActionStrip());
    builder.setMapActionStrip(
        UiHelpers.createMapActionStrip(getCarContext(), getSurfaceRenderer(), getLocationHelper()));

    final TravelEstimate destinationTravelEstimate = getDestinationTravelEstimate();
    // Volt: VoltNav draws its own, smaller.
    if (destinationTravelEstimate != null && !mTripDrawn)
      builder.setDestinationTravelEstimate(destinationTravelEstimate);

    builder.setNavigationInfo(getNavigationInfo());
    return builder.build();
  }

  @Override
  public void onStopNavigation()
  {
    // The car host can deliver Stop after the phone has taken over routing.
    if (mRoutingController.isFollowingTrack())
    {
      mNavigationCancelled = true;
      finish();
      return;
    }
    getLocationHelper().removeListener(mLocationListener);
    // Volt: the host has ended navigation, so NavigationManager.updateTrip() would now throw "Navigation is not
    // started". The screen can outlive this call when the phone is the routing container (cancel() then never
    // reaches this screen), so the periodic battery refresh must stop here, not only in onDestroy().
    mHostNavigationActive = false;
    if (mBatteryRefreshHandler != null)
      mBatteryRefreshHandler.removeCallbacks(mBatteryRefresh);
    mNavigationCancelled = true;
    mRoutingController.cancel(false);
    updateSpeedLimit(null);
    updateTripDrawing();
  }

  /**
   * To verify your app's navigation functionality when you submit it to the Google Play Store, your app must implement
   * the NavigationManagerCallback.onAutoDriveEnabled callback. When this callback is called, your app must simulate
   * navigation to the chosen destination when the user begins navigation. Your app can exit this mode whenever
   * the lifecycle of the current Session reaches the Lifecycle.Event.ON_DESTROY state.
   * <a href="https://developer.android.com/training/cars/apps/navigation#simulating-navigation">More info</a>
   */
  @Override
  public void onAutoDriveEnabled()
  {
    // Clearing the host callback does not retract an already queued simulation request.
    if (mRoutingController.isFollowingTrack())
      return;
    Logger.i(TAG);
    if (mRouteSimulationEnabled)
      return;

    /// @todo Pass maxDistM from RouteSimulationProvider?
    /// Result speed between points will be in range (25, 50] km/h (for 1 second update interval).
    final double kMaxDistM = 13.9; // 13.9 m/s == 50 km/h
    final JunctionInfo[] points = Framework.nativeGetRouteJunctionPoints(kMaxDistM);
    if (points == null)
    {
      Logger.w(TAG, "Navigation has not started yet");
      return;
    }

    getLocationHelper().startNavigationSimulation(points);
    mRouteSimulationEnabled = true;
  }

  private void onAutodriveDisabled()
  {
    Logger.i(TAG);
    getLocationHelper().stopNavigationSimulation();
    mRouteSimulationEnabled = false;
  }

  @Override
  public void onNavigationCancelled()
  {
    if (!mNavigationCancelled)
      CarToast.makeText(getCarContext(), getCarContext().getString(R.string.trip_finished), CarToast.LENGTH_LONG)
          .show();
    finish();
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
    mNavigationLifecycleStarted = true;
    mRoutingController.attach(this);
    ThemeUtils.update(getCarContext(), getSurfaceRenderer().isRenderingActive());
    mNavigationManager.setNavigationManagerCallback(this);
    mNavigationManager.navigationStarted();
    mHostNavigationActive = true;

    updateSpeedLimitSignType();
    getLocationHelper().addListener(mLocationListener);
    TtsPlayer.addStateChangedListener(mTtsStateListener);
    if (LocationUtils.checkFineLocationPermission(getCarContext()))
      NavigationService.startForegroundService(getCarContext());
    updateTrip(/* location */ null);
    mBatteryRefreshHandler = new Handler(Looper.getMainLooper());
    mBatteryRefreshHandler.postDelayed(mBatteryRefresh, BATTERY_REFRESH_MS);
  }

  @Override
  public void onStart(@NonNull LifecycleOwner owner)
  {
    super.onStart(owner);
    mVoltQuestion.start();
    getSurfaceRenderer().setHostCardsListener(() -> updateTrip(/* location */ null));
    updateTripDrawing();
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    mVoltQuestion.stop();
    getSurfaceRenderer().setHostCardsListener(null);
    updateTripDrawing();
    super.onStop(owner);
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
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    super.onDestroy(owner);
    // Null when the screen is destroyed without having been created (rejected during phone takeover).
    if (mBatteryRefreshHandler != null)
      mBatteryRefreshHandler.removeCallbacks(mBatteryRefresh);
    if (mRouteSimulationEnabled)
      onAutodriveDisabled();
    getLocationHelper().removeListener(mLocationListener);
    TtsPlayer.removeStateChangedListener(mTtsStateListener);

    if (mRoutingController.isNavigating())
      mRoutingController.onSaveState(this);
    mRoutingController.detach(this);
    ThemeUtils.update(getCarContext(), getSurfaceRenderer().isRenderingActive());
    mHostNavigationActive = false;
    if (mNavigationLifecycleStarted)
    {
      mNavigationManager.navigationEnded();
      mNavigationManager.clearNavigationManagerCallback();
    }
    updateSpeedLimit(null);
  }

  // Volt (Alpha 5): as on the phone, Stop asks first; a touch on the car screen is easily a wrong one.
  private void askToStop()
  {
    // The trip can end, or the phone take over, before the question opens.
    if (!mRoutingController.isNavigating() || mRoutingController.isFollowingTrack())
      return;
    getScreenManager().push(new ErrorScreen.Builder(getCarContext(), getOrganicMapsContext())
                                .setTitle(R.string.volt_aa_stop_title)
                                .setErrorMessage(R.string.volt_aa_stop_message)
                                .setPositiveButton(R.string.volt_aa_stop_continue, null)
                                .setNegativeButton(R.string.volt_aa_stop_end, this::stopNavigationFromCar)
                                .build());
  }

  // After the confirmation screen has closed, so the end of the navigation pops this screen, not the dialog.
  private void stopNavigationFromCar()
  {
    new Handler(Looper.getMainLooper()).post(() -> {
      if (!mRoutingController.isNavigating())
        return;
      mNavigationCancelled = true;
      mRoutingController.cancel();
    });
  }

  @NonNull
  private ActionStrip createActionStrip()
  {
    final ActionStrip.Builder builder = new ActionStrip.Builder();
    // Volt: Android Auto draws a Stop on its trip card (onStopNavigation), so ours comes only without that card. It is
    // also the first row of the settings.
    final Action batteryAction = VoltCarUi.createBatteryAction(this, getSurfaceRenderer(), /* guiding */ true);
    if (batteryAction != null)
      builder.addAction(batteryAction);
    else if (mIsDebug)
      builder.addAction(createSimulateRouteAction());
    builder.addAction(createTtsAction());
    builder.addAction(UiHelpers.createSettingsActionForResult(this, getSurfaceRenderer(), this::onSettingsResult));
    if (mTripDrawn)
      builder.addAction(createStopAction());
    return builder.build();
  }

  @NonNull
  private Action createStopAction()
  {
    final IconCompat icon = IconCompat.createWithResource(getCarContext(), R.drawable.ic_close);
    return new Action.Builder().setIcon(new CarIcon.Builder(icon).build()).setOnClickListener(this::askToStop).build();
  }

  @Nullable
  private TravelEstimate getDestinationTravelEstimate()
  {
    if (mTrip.isLoading())
      return null;

    List<TravelEstimate> travelEstimates = mTrip.getDestinationTravelEstimates();
    if (travelEstimates.size() != 1)
      throw new RuntimeException("TravelEstimates size must be 1");

    return travelEstimates.get(0);
  }

  @NonNull
  private NavigationTemplate.NavigationInfo getNavigationInfo()
  {
    final androidx.car.app.navigation.model.RoutingInfo.Builder builder =
        new androidx.car.app.navigation.model.RoutingInfo.Builder();

    if (mTrip.isLoading())
    {
      builder.setLoading(true);
      return builder.build();
    }

    final List<Step> steps = mTrip.getSteps();
    final List<TravelEstimate> stepsEstimates = mTrip.getStepTravelEstimates();
    if (steps.isEmpty())
      throw new RuntimeException("Steps size must be at least 1");

    builder.setCurrentStep(steps.get(0), Objects.requireNonNull(stepsEstimates.get(0).getRemainingDistance()));
    if (steps.size() > 1)
      builder.setNextStep(steps.get(1));
    // Volt: only near a fork, since the host may hide the lanes and the next step to make room for it.
    final CarIcon junction = mVoltJunction.getImage();
    if (junction != null)
      builder.setJunctionImage(junction);

    return builder.build();
  }

  private void onSettingsResult(@Nullable Object result)
  {
    if (SettingsScreen.STOP_GUIDANCE.equals(result))
    {
      // Once the settings have closed, so the question opens above this screen.
      new Handler(Looper.getMainLooper()).post(this::askToStop);
      return;
    }
    if (result == null || result != DrivingOptionsScreen.DRIVING_OPTIONS_RESULT_CHANGED)
      return;

    // TODO (AndrewShkrob): Need to rebuild the route with updated driving options
    // Volt: until then the driver is told.
    CarToast.makeText(getCarContext(), R.string.volt_car_options_next_route, CarToast.LENGTH_LONG).show();
  }

  @NonNull
  private Action createTtsAction()
  {
    final TtsPlayer.State state = TtsPlayer.getState();

    @DrawableRes
    final int imgRes = state == TtsPlayer.State.READY_ON ? R.drawable.ic_voice_on : R.drawable.ic_voice_off;
    final CarIcon.Builder iconBuilder = new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), imgRes));
    if (!state.isReady())
      iconBuilder.setTint(CarColor.SECONDARY);

    return new Action.Builder().setIcon(iconBuilder.build()).setOnClickListener(this::onTtsActionClicked).build();
  }

  private void onTtsActionClicked()
  {
    switch (TtsPlayer.getState())
    {
    case READY_ON:
    case READY_OFF: TtsPlayer.setEnabled(!TtsPlayer.isEnabled()); return;
    case UNAVAILABLE:
    case NEEDS_LANGUAGE: showVoiceUnavailableToast(); return;
    default:
      // INITIALIZING — transient, silent.
    }
  }

  // The car can't open phone settings, so surface the recovery hint as a toast.
  private void showVoiceUnavailableToast()
  {
    CarToast.makeText(getCarContext(), R.string.pref_tts_unavailable, CarToast.LENGTH_SHORT).show();
  }

  @NonNull
  private Action createSimulateRouteAction()
  {
    final Action.Builder simulateRouteActionBuilder = new Action.Builder();
    simulateRouteActionBuilder.setTitle(mRouteSimulationEnabled ? "Stop simulation" : "Simulate Route");
    simulateRouteActionBuilder.setBackgroundColor(CarColor.RED);
    simulateRouteActionBuilder.setFlags(Action.FLAG_PRIMARY);
    simulateRouteActionBuilder.setOnClickListener(() -> {
      if (mRouteSimulationEnabled)
        onAutodriveDisabled();
      else
        onAutoDriveEnabled();
      invalidate();
    });
    return simulateRouteActionBuilder.build();
  }

  // Volt: rebuilds the trip and the action strip while no location arrives (car stopped, no GPS fix), so a stale
  // battery reading is marked and the arrival estimate next to the arrival time disappears.
  private static final long BATTERY_REFRESH_MS = 30_000;
  @Nullable
  private Handler mBatteryRefreshHandler;
  private final Runnable mBatteryRefresh = new Runnable() {
    @Override
    public void run()
    {
      updateTrip(/* location */ null);
      if (mBatteryRefreshHandler != null)
        mBatteryRefreshHandler.postDelayed(this, BATTERY_REFRESH_MS);
    }
  };

  @VisibleForTesting
  void onPositionLost()
  {
    if (mPositionLost || mRoutingController.isFollowingTrack())
      return;
    mPositionLost = true;
    CarToast.makeText(getCarContext(), R.string.volt_car_position_lost_toast, CarToast.LENGTH_LONG).show();
    updateTrip(/* location */ null);
  }

  /// Where the host's cards are, for the words about the battery: without our card, they go on a row of the host's.
  @NonNull
  private CardsPlace getCardsPlace()
  {
    final CardsPlace place = getSurfaceRenderer().getCardsPlace();
    return place == CardsPlace.LEFT_COLUMN && !sDrawsTrip ? CardsPlace.UNKNOWN : place;
  }

  // Not over the map of another screen. The image of a fork takes the place of our card: the host then has its own.
  private void updateTripDrawing()
  {
    final RoutingInfo info = mLastRoutingInfo;
    final boolean visible =
        mHostNavigationActive && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    mTripDrawn = visible && info != null && info.distToTarget != null && info.distToTarget.isValid()
              && !mTrip.isLoading() && getCardsPlace() == CardsPlace.LEFT_COLUMN && mVoltJunction.getImage() == null;
    getSurfaceRenderer().setDrawnTrip(
        mTripDrawn ? VoltCarTrip.draw(getCarContext(), VoltCarTripSource.destinationSeconds(info),
                                      info.distToTarget.toString(getCarContext()), tripLine(),
                                      mPositionLost ? List.of() : mVoltShown.badges())
                   : null);
  }

  /// @return the line next to the arrival time: a lost position, then a danger zone being crossed, then the battery.
  @Nullable
  private VoltCarTripLine tripLine()
  {
    if (mPositionLost)
      return VoltCarTripLine.of(VoltCarIcons.tinted(getCarContext(), R.drawable.ic_volt_warning, CarColor.YELLOW),
                                CarColor.YELLOW, getCarContext().getString(R.string.volt_car_position_lost));
    final VoltCarTripLine zone = VoltCarSpeedAssist.tripLine(getCarContext());
    return zone != null ? zone : mVoltShown.line();
  }

  private void updateTrip(@Nullable Location location)
  {
    // A location update queued before removeListener() can arrive after phone takeover.
    if (mRoutingController.isFollowingTrack())
      return;
    final RoutingInfo info = Framework.nativeGetRouteFollowingInfo();
    mLastRoutingInfo = info;
    // Volt: arrival and remaining time count the planned charging, like the phone panel and notification.
    mVoltShown = mVoltTrip.show(getCarContext(), info, getCardsPlace());
    final VoltCarTripLine line = tripLine();
    mTrip = RoutingUtils.createTrip(getCarContext(), info, RoutingController.get().getEndPoint(), Colors.DISTANCE,
                                    line == null ? null : line.text(), line == null ? null : line.icon(),
                                    info == null ? 0 : VoltCarTripSource.destinationSeconds(info));
    // Volt: an alert replaces the one on screen, and a question matters more.
    if (!mVoltQuestion.isVisible())
    {
      mVoltSpeedAssist.maybeAlert(getCarContext());
      VoltCarRoadEvents.maybeAlert(getCarContext());
    }
    if (mHostNavigationActive)
      mNavigationManager.updateTrip(mTrip);
    updateSpeedLimit(mPositionLost ? null : info);
    mVoltJunction.update(mPositionLost ? null : info);
    updateTripDrawing();
    invalidate();
  }

  private void updateSpeedLimit(@Nullable RoutingInfo info)
  {
    updateSpeedLimit(getSurfaceRenderer(), mRoutingController.isNavigating(), info);
  }

  private void updateSpeedLimitSignType()
  {
    final Location location = getLocationHelper().getSavedLocation();
    @Framework.SpeedLimitSignType
    int type = Framework.SpeedLimitSignType.VIENNA;
    if (location != null)
      type = Framework.nativeGetSpeedLimitSignType(location.getLatitude(), location.getLongitude());
    else
    {
      final MapObject startPoint = mRoutingController.getStartPoint();
      if (startPoint != null)
        type = Framework.nativeGetSpeedLimitSignType(startPoint.getLat(), startPoint.getLon());
    }
    getSurfaceRenderer().setSpeedLimitSignType(type);
  }

  @VisibleForTesting
  static void updateSpeedLimit(@NonNull Renderer renderer, boolean navigating, @Nullable RoutingInfo info)
  {
    renderer.setSpeedLimit(navigating && info != null && info.speedLimitMps > 0
                               ? StringUtils.nativeFormatSpeed(info.speedLimitMps)
                               : null);
    renderer.setAlertForced(navigating && info != null && info.isSpeedCamLimitExceeded());
  }

  /**
   * A builder of {@link NavigationScreen}.
   */
  public static final class Builder
  {
    @NonNull
    private final CarContext mCarContext;
    @NonNull
    private final OrganicMaps mOrganicMapsContext;
    @NonNull
    private final Renderer mSurfaceRenderer;
    private boolean mIsDebug;

    public Builder(@NonNull final CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                   @NonNull final Renderer surfaceRenderer)
    {
      mCarContext = carContext;
      mOrganicMapsContext = organicMapsContext;
      mSurfaceRenderer = surfaceRenderer;
    }

    @NonNull
    public Builder setDebugMode(boolean isDebug)
    {
      mIsDebug = isDebug;
      return this;
    }

    @NonNull
    public NavigationScreen build()
    {
      return new NavigationScreen(this);
    }
  }
}
