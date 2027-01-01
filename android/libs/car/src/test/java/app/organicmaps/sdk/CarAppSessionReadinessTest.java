package app.organicmaps.sdk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.content.res.Configuration;
import android.location.Location;
import android.net.Uri;
import androidx.car.app.CarContext;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.SessionInfo;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.testing.SessionController;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.CarAppSessionBase;
import app.organicmaps.car.screens.PlaceScreen;
import app.organicmaps.car.screens.download.DownloadMapsScreen;
import app.organicmaps.car.util.IntentUtils;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.CarSensorsManager;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.renderer.RendererFactory;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.downloader.CountryItem;
import app.organicmaps.sdk.downloader.MapManager;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.location.LocationState;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.StringUtils;
import app.organicmaps.sdk.util.log.Logger;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {CarAppSessionReadinessTest.Sdk.class, CarAppSessionReadinessTest.Formatting.class,
                   CarAppSessionReadinessTest.Position.class, CarAppSessionReadinessTest.NativeFramework.class,
                   CarAppSessionReadinessTest.MapStorage.class})
public class CarAppSessionReadinessTest
{
  private final MapsReadiness mReadiness = new MapsReadiness();
  private final List<String> mDelivered = new ArrayList<>();
  private final RoutingController mRouting = mock(RoutingController.class);
  private final DisplayManager mDisplay = mock(DisplayManager.class);
  private final LocationHelper mLocation = mock(LocationHelper.class);
  private final Renderer mRenderer = mock(Renderer.class);
  private MockedStatic<RoutingController> mController;
  private MockedStatic<RendererFactory> mRenderers;
  private MockedStatic<IntentUtils> mIntents;
  private MockedStatic<ThemeUtils> mTheme;
  private MockedStatic<Logger> mLogger;
  private MockedConstruction<CarSensorsManager> mSensors;
  private MockedConstruction<ScreenManager> mScreens;
  private Session mSession;
  private SessionController mLifecycle;
  private ScreenManager mManager;

  @Before
  public void createSession()
  {
    mController = mockStatic(RoutingController.class);
    mController.when(RoutingController::get).thenReturn(mRouting);
    mLogger = mockStatic(Logger.class);
    mTheme = mockStatic(ThemeUtils.class);
    mIntents = mockStatic(IntentUtils.class);
    mIntents.when(() -> IntentUtils.processIntent(any(), any(), any(), any(), any())).thenAnswer(call -> {
      final String data = ((Intent) call.getArgument(4)).getDataString();
      if (data != null)
        mDelivered.add(data);
      return null;
    });
    final TestCarContext context = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
    context.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(mLocation);
    when(sdk.getMapsReadiness()).thenReturn(mReadiness);
    when(mDisplay.isCarDisplayUsed()).thenReturn(true);
    mRenderers = mockStatic(RendererFactory.class);
    mRenderers.when(() -> RendererFactory.create(any(), any(), any(), any())).thenReturn(mRenderer);
    mSensors = mockConstruction(CarSensorsManager.class);
    mScreens = mockConstruction(ScreenManager.class);
    mSession = new Session(sdk, mDisplay);
    mManager = mScreens.constructed().get(0);
    when(mManager.getTop()).thenReturn(mock(Screen.class));
    mLifecycle = new SessionController(mSession, context, new Intent(Intent.ACTION_MAIN));
    mLifecycle.moveToState(Lifecycle.State.CREATED);
  }

  @After
  public void closeSession()
  {
    if (mLifecycle != null)
      mLifecycle.moveToState(Lifecycle.State.DESTROYED);
    mScreens.close();
    mSensors.close();
    mRenderers.close();
    mIntents.close();
    mTheme.close();
    mLogger.close();
    mController.close();
  }

  @Test
  public void nightSaidByTheCarIsKeptForTheWholeSession()
  {
    mTheme.verify(() -> ThemeUtils.setCarConfiguration(null));
    final Configuration night = new Configuration();
    night.uiMode = Configuration.UI_MODE_TYPE_CAR | Configuration.UI_MODE_NIGHT_YES;
    mSession.onCarConfigurationChanged(night);
    mTheme.verify(() -> ThemeUtils.setCarConfiguration(night));
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mTheme.verify(() -> ThemeUtils.setCarConfiguration(null), times(1));
  }

  @Test
  public void speedIsUnknownOnceThePositionIsLost()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    final ArgumentCaptor<LocationListener> listener = ArgumentCaptor.forClass(LocationListener.class);
    verify(mLocation).addListener(listener.capture());
    clearInvocations(mRenderer);
    listener.getValue().onLocationUpdated(new Location("gps"));
    verify(mRenderer, never()).setCurrentSpeed(eq(Renderer.UNKNOWN_SPEED), any());
    listener.getValue().onLocationUpdateTimeout();
    listener.getValue().onLocationDisabled();
    verify(mRenderer, times(2)).setCurrentSpeed(eq(Renderer.UNKNOWN_SPEED), any());
  }

  @Test
  public void newIntentsWaitForReadinessAndKeepTheirDeliveryOrder()
  {
    mSession.onNewIntent(intent("first"));
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onNewIntent(intent("second"));
    assertEquals(List.of(), mDelivered);
    mReadiness.complete();
    assertEquals(List.of("geo:1,2?q=first", "geo:1,2?q=second"), mDelivered);
  }

  @Test
  public void stoppedSessionWaitsUntilRestartedBeforeDeliveringItsIntents()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onNewIntent(intent("first"));
    mLifecycle.moveToState(Lifecycle.State.CREATED);
    mSession.onNewIntent(intent("second"));
    mReadiness.complete();
    assertEquals(List.of(), mDelivered);
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    assertEquals(List.of("geo:1,2?q=first", "geo:1,2?q=second"), mDelivered);
  }

  @Test
  public void displayHandoffWhileMapsLoadStillDeliversQueuedIntents()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onNewIntent(intent("first"));
    // The phone takes the display while the car host keeps the Session started.
    when(mDisplay.isCarDisplayUsed()).thenReturn(false);
    mSession.onStop(mSession);
    mReadiness.complete();
    assertEquals(List.of("geo:1,2?q=first"), mDelivered);
  }

  @Test
  public void stoppedSessionRestoresTheRouteOnlyAfterRestart()
  {
    mSession.mSavedTrip = true;
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mLifecycle.moveToState(Lifecycle.State.CREATED);
    // A display handoff can call onStart without starting the AndroidX Session.
    mSession.onStart(mSession);
    mReadiness.complete();
    verify(mManager, never()).push(any());

    mLifecycle.moveToState(Lifecycle.State.STARTED);
    verify(mManager).push(any(PlaceScreen.class));
  }

  @Test
  public void phoneTrackSessionDismissesOnlyRouteScreens()
  {
    when(mRouting.isFollowingTrack()).thenReturn(true);
    // A permission request above the map screen has no road route to dismiss.
    when(mManager.getScreenStack()).thenReturn(List.of(mock(Screen.class), mock(Screen.class)));
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mReadiness.complete();
    verify(mManager, never()).popToRoot();

    when(mManager.getScreenStack()).thenReturn(List.of(mock(Screen.class), mock(PlaceScreen.class)));
    mLifecycle.moveToState(Lifecycle.State.CREATED);
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    verify(mManager).popToRoot();
  }

  @Test
  public void placeScreenIsNotPushedUntilRoutingIsReady()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onPlacePageActivated(MapObject.createMapObject(MapObject.POI, "Place", "", 1, 2));
    verify(mManager, never()).push(any());
    mReadiness.complete();
    verify(mManager).push(any(PlaceScreen.class));
  }

  @Test
  public void stoppedSessionDiscardsItsPendingPlacePage()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onPlacePageActivated(MapObject.createMapObject(MapObject.POI, "Place", "", 1, 2));
    mLifecycle.moveToState(Lifecycle.State.CREATED);
    mReadiness.complete();
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    verify(mManager, never()).push(any());
  }

  @Test
  public void aTouchOnTheMapDoesNotChangeTheDestinationOfAPreparedTrip()
  {
    when(mRouting.isPlanning()).thenReturn(true);
    when(mRenderer.takeMapTouch()).thenReturn(true);
    NativeFramework.sDeactivatedPopups = 0;
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mReadiness.complete();
    clearInvocations(mManager);
    mSession.onPlacePageActivated(MapObject.createMapObject(MapObject.POI, "Power line", "", 1, 2));
    verify(mManager, never()).push(any());
    assertEquals(1, NativeFramework.sDeactivatedPopups);

    // Asked by voice or by another app: this is a new destination.
    when(mRenderer.takeMapTouch()).thenReturn(false);
    mSession.onPlacePageActivated(MapObject.createMapObject(MapObject.POI, "Place", "", 1, 2));
    verify(mManager).push(any());
  }

  /// The engine tells that what was touched is closed: the car went back home while the trip was still prepared.
  @Test
  public void aTouchOnTheMapKeepsTheScreenOfAPreparedTrip()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mReadiness.complete();
    final PlaceScreen trip = mock(PlaceScreen.class);
    when(mManager.getTop()).thenReturn(trip);
    clearInvocations(mManager);
    when(mRouting.isPlanning()).thenReturn(true);
    mSession.onPlacePageDeactivated();
    verify(mManager, never()).popToRoot();

    when(mRouting.isPlanning()).thenReturn(false);
    mSession.onPlacePageDeactivated();
    verify(mManager).popToRoot();
  }

  @Test
  public void placeDuringAPhoneTrackSessionIsOnlyDeselected()
  {
    when(mRouting.isFollowingTrack()).thenReturn(true);
    when(mManager.getScreenStack()).thenReturn(List.of(mock(Screen.class)));
    NativeFramework.sDeactivatedPopups = 0;
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onPlacePageActivated(MapObject.createMapObject(MapObject.POI, "Place", "", 1, 2));
    mReadiness.complete();
    verify(mManager, never()).push(any());
    assertEquals(1, NativeFramework.sDeactivatedPopups);
  }

  @Test
  public void missingRegionPromptsOnlyInAStartedSessionWithLoadedMaps()
  {
    final ScreenManager screens = mSession.getCarContext().getCarService(ScreenManager.class);
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    MapStorage.reportCountry("Region");
    assertFalse(screens.getTop() instanceof DownloadMapsScreen);

    mLifecycle.moveToState(Lifecycle.State.CREATED);
    mReadiness.complete();
    MapStorage.reportCountry("Region");
    assertFalse(screens.getTop() instanceof DownloadMapsScreen);

    mLifecycle.moveToState(Lifecycle.State.STARTED);
    MapStorage.reportCountry("Region");
    assertTrue(screens.getTop() instanceof DownloadMapsScreen);
  }

  @Test
  public void anInterruptedTripIsRestoredOnlyByTheApp()
  {
    when(mRouting.hasSavedRoute()).thenReturn(true);
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mReadiness.complete();
    assertEquals(1, mSession.mRestored);
    verify(mManager, never()).push(any());
    verify(mRouting, never()).restoreRoute();
  }

  @Test
  public void aTripAlreadyThereIsNotRestoredAgain()
  {
    when(mRouting.isPlanning()).thenReturn(true);
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mReadiness.complete();
    assertEquals(0, mSession.mRestored);
    verify(mManager).push(any(PlaceScreen.class));
  }

  @Test
  public void routeIsNotRestoredAfterThePhoneTookTheDisplay()
  {
    mSession.mSavedTrip = true;
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    // The phone owns the display, but its posted handoff callback has not stopped the session yet.
    when(mDisplay.isCarDisplayUsed()).thenReturn(false);
    mReadiness.complete();
    verify(mManager, never()).push(any());
  }

  @Test
  public void pendingPlaceIsNotShownAfterThePhoneTookTheDisplay()
  {
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mSession.onPlacePageActivated(MapObject.createMapObject(MapObject.POI, "Place", "", 1, 2));
    // The phone owns the display, but its posted handoff callback has not stopped the session yet.
    when(mDisplay.isCarDisplayUsed()).thenReturn(false);
    mReadiness.complete();
    verify(mManager, never()).push(any());
  }

  /// Volt: "navigate to…" said while VoltNav is closed opens the session with it, and is not sent again.
  @Test
  public void aDestinationThatOpensTheSessionIsNotLost()
  {
    mSession.onCreateScreen(intent("first"));
    mSession.onCreateScreen(new Intent(Intent.ACTION_MAIN));
    assertEquals(List.of(), mDelivered);
    mLifecycle.moveToState(Lifecycle.State.STARTED);
    mReadiness.complete();
    assertEquals(List.of(intent("first").getDataString()), mDelivered);
  }

  private static Intent intent(String name)
  {
    return new Intent(CarContext.ACTION_NAVIGATE, Uri.parse("geo:1,2?q=" + name));
  }

  private static final class Session extends CarAppSessionBase
  {
    boolean mSavedTrip;
    int mRestored;

    @Override
    protected boolean restoreSavedTrip()
    {
      ++mRestored;
      return mSavedTrip;
    }

    Session(OrganicMaps sdk, DisplayManager display)
    {
      super(sdk, display, mock(SessionInfo.class), true);
    }

    @Override
    protected Screen prepareScreens()
    {
      return new Screen(getCarContext()) {
        @Override
        public Template onGetTemplate()
        {
          return new MessageTemplate.Builder("Root").build();
        }
      };
    }
  }

  @Implements(OrganicMaps.class)
  public static class Sdk
  {
    @Implementation
    protected static void __staticInitializer__()
    {}
  }

  @Implements(StringUtils.class)
  public static class Formatting
  {
    @Implementation
    protected static int nativeFormatSpeed(double speed)
    {
      return 0;
    }
    @Implementation
    protected static String nativeGetLocalizedSpeedUnits()
    {
      return "km/h";
    }
  }

  @Implements(LocationState.class)
  public static class Position
  {
    @Implementation
    protected static void nativeSetListener(LocationState.ModeChangeListener listener)
    {}
    @Implementation
    protected static void nativeRemoveListener()
    {}
  }

  @Implements(Framework.class)
  public static class NativeFramework
  {
    static int sDeactivatedPopups;

    @Implementation
    protected static boolean nativeDeactivatePopup()
    {
      ++sDeactivatedPopups;
      return true;
    }
    @Implementation
    protected static void nativePlacePageActivationListener(PlacePageActivationListener listener)
    {}
    @Implementation
    protected static void nativeRemovePlacePageActivationListener(PlacePageActivationListener listener)
    {}
  }

  @Implements(MapManager.class)
  public static class MapStorage
  {
    private static MapManager.CurrentCountryChangedListener sListener;

    static void reportCountry(String countryId)
    {
      if (sListener != null)
        sListener.onCurrentCountryChanged(countryId);
    }

    @Implementation
    protected static void nativeSubscribeOnCountryChanged(MapManager.CurrentCountryChangedListener listener)
    {
      sListener = listener;
    }

    @Implementation
    protected static void nativeUnsubscribeOnCountryChanged()
    {
      sListener = null;
    }

    @Implementation
    protected static void nativeGetAttributes(CountryItem country)
    {
      country.present = false;
    }

    @Implementation
    protected static String nativeGetRoot()
    {
      return "root";
    }
  }
}
