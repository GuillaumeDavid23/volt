package app.organicmaps.car;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.car.app.Screen;
import androidx.car.app.SessionInfo;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.R;
import app.organicmaps.car.screens.ErrorScreen;
import app.organicmaps.car.screens.MapPlaceholderScreen;
import app.organicmaps.car.screens.MapScreen;
import app.organicmaps.car.screens.VoltCarAvoids;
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
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.app.VoltNavTrip;
import java.util.ArrayList;
import java.util.List;

public final class AndroidAutoSession extends CarAppSessionBase implements DisplayChangedListener
{
  private static final String TAG = AndroidAutoSession.class.getSimpleName();

  private final boolean mInitFailed;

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
    fr.hexoria.volt.app.VoltLifecycle.onCarSession(true);
    app.organicmaps.sdk.util.log.DiagnosticSink.state("aa.session", "started");
    // Volt: Android Auto shows the phone's arrival, charging included (application context: process-wide).
    final Context appContext = getCarContext().getApplicationContext();
    VoltCarVehicle.set(new fr.hexoria.volt.app.VoltCarVehicleSource(appContext));
    VoltCarPreparation.set(new fr.hexoria.volt.app.VoltCarPreparationSource(appContext));
    VoltCarAvoids.set(new fr.hexoria.volt.app.VoltCarAvoidsSource(appContext));
    VoltCarQuestion.setWords(new fr.hexoria.volt.app.VoltCarWords(appContext));
    VoltCarRoadEvents.setWords(new fr.hexoria.volt.app.traffic.VoltRoadEventText(appContext));
    VoltCarTripSource.set(info -> VoltNavTrip.summary(appContext, info, System.currentTimeMillis()));
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    super.onDestroy(owner);
    mDisplayManager.removeListener(DisplayType.Car);
    fr.hexoria.volt.app.VoltLifecycle.onCarSession(false);
    app.organicmaps.sdk.util.log.DiagnosticSink.state("aa.session", "stopped");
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
      screensStack.add(new MapPlaceholderScreen(getCarContext(), mOrganicMapsContext));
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

    final MapPlaceholderScreen mapPlaceholderScreen = new MapPlaceholderScreen(getCarContext(), mOrganicMapsContext);
    if (topScreen instanceof UserActionRequired)
      mScreenManager.popToRoot();

    mScreenManager.push(mapPlaceholderScreen);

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

    onTaskFinishedCallback.run();
  }
}
