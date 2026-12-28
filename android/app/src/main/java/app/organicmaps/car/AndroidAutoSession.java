package app.organicmaps.car;

import android.app.KeyguardManager;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.car.app.Screen;
import androidx.car.app.SessionInfo;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.R;
import app.organicmaps.car.screens.ErrorScreen;
import app.organicmaps.car.screens.MapPlaceholderScreen;
import app.organicmaps.car.screens.MapScreen;
import app.organicmaps.car.screens.NavigationScreen;
import app.organicmaps.car.screens.PlaceScreen;
import app.organicmaps.car.screens.VoltCarAvoids;
import app.organicmaps.car.screens.VoltCarChargers;
import app.organicmaps.car.screens.VoltCarPreparation;
import app.organicmaps.car.screens.VoltCarQuestion;
import app.organicmaps.car.screens.VoltCarRoadEvents;
import app.organicmaps.car.screens.VoltCarTripSource;
import app.organicmaps.car.screens.VoltCarVehicle;
import app.organicmaps.car.screens.download.DownloadMapsScreenBuilder;
import app.organicmaps.car.screens.download.DownloaderHelpers;
import app.organicmaps.car.screens.permissions.RequestPermissionsScreenBuilder;
import app.organicmaps.car.util.UserActionRequired;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.display.DisplayChangedListener;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.display.DisplayType;
import app.organicmaps.sdk.location.LocationUtils;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.app.VoltLifecycle;
import java.util.ArrayList;
import java.util.List;

public final class AndroidAutoSession extends CarAppSessionBase implements DisplayChangedListener
{
  private static final String TAG = AndroidAutoSession.class.getSimpleName();

  private final boolean mInitFailed;
  // Volt: « Start the prepared trip » was touched, the trip is still on the phone.
  private boolean mStartsPreparedTrip;
  // Volt: the link with the car was lost while the car guided, and the phone took the map on its own. Only until that
  // guidance ends.
  private static boolean sGuidedWhenLost;
  private static final RoutingController.NavigationStateListener LOST_GUIDANCE = active ->
  {
    if (!active)
      forgetLostGuidance();
  };
  @NonNull
  private final RoutingController.NavigationStateListener mNavigationListener = this::onNavigationStateChanged;

  public AndroidAutoSession(@NonNull OrganicMaps organicMapsContext, @NonNull DisplayManager displayManager,
                            @NonNull SessionInfo sessionInfo, boolean isDebug, boolean initFailed)
  {
    super(organicMapsContext, displayManager, sessionInfo, isDebug);
    mInitFailed = initFailed;
  }

  @Override
  public void onCreate(@NonNull LifecycleOwner owner)
  {
    super.onCreate(owner);
    mDisplayManager.addListener(DisplayType.Car, this);
    RoutingController.get().addNavigationStateListener(mNavigationListener);
    fr.hexoria.volt.app.VoltLifecycle.onCarSession(true);
    app.organicmaps.sdk.util.log.DiagnosticSink.state("aa.session", "started");
    // Volt: Android Auto shows the phone's arrival, charging included (application context: process-wide).
    final Context appContext = getCarContext().getApplicationContext();
    VoltCarVehicle.set(new fr.hexoria.volt.app.VoltCarVehicleSource(appContext));
    VoltCarPreparation.set(new fr.hexoria.volt.app.VoltCarPreparationSource(appContext));
    VoltCarAvoids.set(new fr.hexoria.volt.app.VoltCarAvoidsSource(appContext));
    VoltCarChargers.set(new fr.hexoria.volt.app.search.VoltCarChargersSource(appContext));
    VoltCarQuestion.setWords(new fr.hexoria.volt.app.VoltCarWords(appContext));
    VoltCarRoadEvents.setWords(new fr.hexoria.volt.app.traffic.VoltRoadEventText(appContext));
    VoltCarTripSource.set(new fr.hexoria.volt.app.VoltCarTripPlan(appContext));
  }

  /// Volt: VoltNav is opened in the car while nobody looks at it on the phone (locked, or behind another app): the car
  /// takes the trip as it is, prepared or guided, without asking. The same when the car that guided is back: nobody
  /// chose the phone.
  @Override
  public void onStart(@NonNull LifecycleOwner owner)
  {
    super.onStart(owner);
    if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
      return;
    final boolean back = sGuidedWhenLost && RoutingController.get().isNavigating();
    forgetLostGuidance();
    if (mDisplayManager.isDeviceDisplayUsed() && (back || !isPhoneInUse()))
      mDisplayManager.changeDisplay(DisplayType.Car);
  }

  /// VoltNav is drawn over the lock screen too, where nobody uses it.
  private boolean isPhoneInUse()
  {
    return VoltLifecycle.presence().getAppVisible()
 && !getCarContext().getSystemService(KeyguardManager.class).isKeyguardLocked();
  }

  private static void forgetLostGuidance()
  {
    sGuidedWhenLost = false;
    RoutingController.get().removeNavigationStateListener(LOST_GUIDANCE);
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    super.onDestroy(owner);
    RoutingController.get().removeNavigationStateListener(mNavigationListener);
    if (mDisplayManager.isCarDisplayUsed() && RoutingController.get().isNavigating())
    {
      sGuidedWhenLost = true;
      RoutingController.get().addNavigationStateListener(LOST_GUIDANCE);
    }
    mDisplayManager.removeListener(DisplayType.Car);
    fr.hexoria.volt.app.VoltLifecycle.onCarSession(false);
    app.organicmaps.sdk.util.log.DiagnosticSink.state("aa.session", "stopped");
  }

  /// Volt: the guidance ended on the phone. Its screen here is under the placeholder and is not told: left there, the
  /// car would still be told that VoltNav guides.
  private void onNavigationStateChanged(boolean active)
  {
    if (active || !mDisplayManager.isDeviceDisplayUsed())
      return;
    for (final Screen screen : List.copyOf(mScreenManager.getScreenStack()))
      if (NavigationScreen.MARKER.equals(screen.getMarker()))
        screen.finish();
  }

  @Override
  protected boolean restoreSavedTrip()
  {
    return fr.hexoria.volt.app.VoltTripResume.restoreInCar(getCarContext().getApplicationContext())
 != fr.hexoria.volt.app.VoltTripResume.CarRestore.NOTHING;
  }

  @NonNull
  protected Screen prepareScreens()
  {
    if (mInitFailed)
      return new ErrorScreen.Builder(getCarContext(), mOrganicMapsContext)
          .setErrorMessage(app.organicmaps.car.R.string.volt_car_error_storage_message)
          .build();

    final List<Screen> screensStack = new ArrayList<>();
    screensStack.add(new MapScreen(getCarContext(), mOrganicMapsContext, mSurfaceRenderer));

    if (DownloaderHelpers.isWorldMapsDownloadNeeded(mOrganicMapsContext.getFlavor()))
    {
      mScreenManager.push(new DownloadMapsScreenBuilder(getCarContext(), mOrganicMapsContext)
                              .setDownloaderType(DownloadMapsScreenBuilder.DownloaderType.FirstLaunch)
                              .build());
    }

    if (!LocationUtils.checkFineLocationPermission(getCarContext()))
      screensStack.add(
          RequestPermissionsScreenBuilder.build(getCarContext(), mOrganicMapsContext, mSensorsManager::onStart));

    if (mDisplayManager.isDeviceDisplayUsed())
    {
      mSurfaceRenderer.disable();
      onStop(this);
      screensStack.add(createPlaceholder());
    }

    for (int i = 0; i < screensStack.size() - 1; i++)
      mScreenManager.push(screensStack.get(i));

    return screensStack.get(screensStack.size() - 1);
  }

  @Override
  public void onDisplayChangedToDevice(@NonNull Runnable onTaskFinishedCallback)
  {
    Logger.d(TAG);
    final Screen topScreen = mScreenManager.getTop();
    onStop(this);
    mSurfaceRenderer.disable();

    if (topScreen instanceof UserActionRequired)
      mScreenManager.popToRoot();

    mScreenManager.push(createPlaceholder());

    onTaskFinishedCallback.run();
  }

  @Override
  public void onDisplayChangedToCar(@NonNull Runnable onTaskFinishedCallback)
  {
    Logger.d(TAG);
    onStart(this);
    mSurfaceRenderer.enable();

    if (mScreenManager.getTop() instanceof MapPlaceholderScreen)
      mScreenManager.pop();

    final boolean start = mStartsPreparedTrip;
    mStartsPreparedTrip = false;
    if (start && mScreenManager.getTop() instanceof PlaceScreen trip)
      trip.startIfReady();

    onTaskFinishedCallback.run();
  }

  @NonNull
  private Screen createPlaceholder()
  {
    return new MapPlaceholderScreen(getCarContext(), mOrganicMapsContext, startsTrip -> {
      mStartsPreparedTrip = startsTrip;
      mDisplayManager.changeDisplay(DisplayType.Car);
    });
  }
}
