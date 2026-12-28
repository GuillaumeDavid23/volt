package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.location.Location;
import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnScreenResultListener;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Distance;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.model.Destination;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.Step;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.navigation.model.Trip;
import androidx.car.app.testing.TestAppManager;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.testing.navigation.TestNavigationManager;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.core.graphics.drawable.IconCompat;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.search.SearchScreen;
import app.organicmaps.car.screens.search.SearchScreenTest;
import app.organicmaps.car.screens.settings.SettingsScreen;
import app.organicmaps.car.util.SuggestionsHelpers;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.RoutingHelpers;
import app.organicmaps.sdk.car.RoutingUtils;
import app.organicmaps.sdk.car.renderer.CardsPlace;
import app.organicmaps.sdk.car.renderer.DrawnTrip;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.routing.ResultCodes;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.log.Logger;
import java.lang.reflect.Field;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/// Volt: whole trips through the real screens, one after the other, with the engine and the drawing replaced.
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(shadows = {SearchScreenTest.Engine.class, SearchScreenTest.Recents.class,
                                              VoltCarVehicleScreenTest.Sdk.class, VoltPlaceScreenStartTest.Core.class})
public class VoltCarJourneyTest
{
  /// What RoutingController tells its screens, without the engine.
  private final class Routing
  {
    final RoutingController controller = mock(RoutingController.class);
    RoutingController.Container container;
    MapObject end;
    boolean planning;
    boolean built;
    boolean navigating;

    Routing()
    {
      doAnswer(call -> container = call.getArgument(0)).when(controller).attach(any());
      doAnswer(call -> container = null).when(controller).detach(any());
      when(controller.isPlanning()).thenAnswer(call -> planning);
      when(controller.isBuilt()).thenAnswer(call -> built);
      when(controller.isNavigating()).thenAnswer(call -> navigating);
      when(controller.getEndPoint()).thenAnswer(call -> end);
      when(controller.getStartPoint()).thenReturn(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 3, 4));
      when(controller.getLastRouterType()).thenReturn(PlaceScreen.ROUTER);
      doAnswer(call -> {
        planning = true;
        end = call.getArgument(1);
        return null;
      })
          .when(controller)
          .prepare(any(), any());
      doAnswer(call -> {
        planning = false;
        navigating = true;
        container.showNavigation(true);
        return null;
      })
          .when(controller)
          .start();
      when(controller.cancel()).thenAnswer(call -> {
        final boolean guided = navigating;
        planning = built = navigating = false;
        if (guided)
          container.onNavigationCancelled();
        else
          container.onPlanningCancelled();
        return true;
      });
    }

    void found()
    {
      built = true;
      VoltPlaceScreenStartTest.Core.sInfo = mock(RoutingInfo.class);
      container.onBuiltRoute();
    }
  }

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final List<MockedStatic<?>> mStatics = new ArrayList<>();
  private final LocationHelper mLocation = mock(LocationHelper.class);
  private final OrganicMaps mSdk = mock(OrganicMaps.class);
  private final Renderer mRenderer = mock(Renderer.class);
  private Routing mRouting;
  private VoltCarHost mHost;
  private MapScreen mHome;
  private int mTrips;
  private Trip mTrip = new Trip.Builder().setLoading(true).build();

  private <T> MockedStatic<T> fake(Class<T> type)
  {
    final MockedStatic<T> fake = mockStatic(type);
    mStatics.add(fake);
    return fake;
  }

  @Before
  public void openTheApp()
  {
    SearchScreenTest.resetEngine();
    fake(Logger.class);
    fake(Config.class);
    fake(ThemeUtils.class);
    fake(SuggestionsHelpers.class);
    final CarIcon icon =
        new CarIcon.Builder(IconCompat.createWithResource(mContext, android.R.drawable.ic_menu_manage)).build();
    final Action settings = new Action.Builder().setIcon(icon).setOnClickListener(() -> {}).build();
    final MockedStatic<UiHelpers> helpers = fake(UiHelpers.class);
    helpers.when(() -> UiHelpers.createMapController(any(), any(), any()))
        .thenReturn(new MapController.Builder().build());
    helpers.when(() -> UiHelpers.createSettingsActionStrip(any(), any()))
        .thenReturn(new ActionStrip.Builder().addAction(settings).build());
    helpers.when(() -> UiHelpers.createMapActionStrip(any(), any(), any()))
        .thenReturn(new ActionStrip.Builder().addAction(Action.PAN).build());
    // The settings of the guidance, where the driver touches « Stop guidance » (SettingsScreenTest).
    helpers.when(() -> UiHelpers.createSettingsActionForResult(any(), any(), any())).thenAnswer(call -> {
      final OnScreenResultListener listener = call.getArgument(2);
      return new Action.Builder()
          .setIcon(icon)
          .setOnClickListener(() -> listener.onScreenResult(SettingsScreen.STOP_GUIDANCE))
          .build();
    });
    fake(TtsPlayer.class).when(TtsPlayer::getState).thenReturn(TtsPlayer.State.READY_ON);
    fake(RoutingHelpers.class)
        .when(() -> RoutingHelpers.createDistance(any()))
        .thenReturn(Distance.create(12, Distance.UNIT_KILOMETERS));
    fake(RoutingUtils.class)
        .when(() -> RoutingUtils.createTrip(any(), any(), any(), any(), any(), any(), anyInt()))
        .thenAnswer(call -> {
          ++mTrips;
          return mTrip;
        });
    mRouting = new Routing();
    fake(RoutingController.class).when(RoutingController::get).thenReturn(mRouting.controller);
    VoltPlaceScreenStartTest.Core.sInfo = null;
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    when(mSdk.getLocationHelper()).thenReturn(mLocation);

    mHost = new VoltCarHost(mContext);
    mHome = new MapScreen(mContext, mSdk, mRenderer);
    screens().push(mHome);
  }

  @After
  public void close()
  {
    NavigationScreen.sDrawsTrip = false;
    mContext.getLifecycleOwner().mRegistry.setCurrentState(androidx.lifecycle.Lifecycle.State.DESTROYED);
    mStatics.forEach(MockedStatic::close);
  }

  private ScreenManager screens()
  {
    return mContext.getCarService(ScreenManager.class);
  }

  /// The engine selects the touched place, and the session opens it, as CarAppSessionBase.showPendingPlace() does.
  private void select(String name)
  {
    final PlaceScreen screen = new PlaceScreen.Builder(mContext, mSdk, mRenderer)
                                   .setMapObject(MapObject.createMapObject(MapObject.POI, name, "", 1, 2))
                                   .build();
    VoltCarSteps.fromHome(screens(), () -> screens().push(screen));
    mHost.look();
  }

  private void searchAndSelect(String name)
  {
    mHost.touchTile(mContext.getString(R.string.search));
    mHost.type(name);
    final SearchScreen search = (SearchScreen) mHost.screen();
    search.onResultsUpdate(new SearchResult[] {SearchScreenTest.result(name)}, SearchScreenTest.timestamp());
    final SearchTemplate results = (SearchTemplate) mHost.look();
    assertEquals(name, ((Row) results.getItemList().getItems().get(0)).getTitle().toString());
    select(name);
  }

  private void startGuidance()
  {
    searchAndSelect("Amiens");
    mRouting.found();
    mHost.touchButton(mContext.getString(R.string.p2p_start));
    assertTrue(mHost.screen() instanceof NavigationScreen);
  }

  private LocationListener guidancePosition()
  {
    final ArgumentCaptor<LocationListener> listeners = ArgumentCaptor.forClass(LocationListener.class);
    verify(mLocation, atLeastOnce()).addListener(listeners.capture());
    return listeners.getValue();
  }

  private TestNavigationManager navigation()
  {
    return (TestNavigationManager) mContext.getCarService(NavigationManager.class);
  }

  private List<String> toasts()
  {
    return ((TestAppManager) mContext.getCarService(AppManager.class))
        .getToastsShown()
        .stream()
        .map(Object::toString)
        .toList();
  }

  @Test
  public void aSearchedPlaceIsDrivenToThenTheDriverEndsTheTrip()
  {
    startGuidance();
    assertEquals(1, navigation().getNavigationStartedCount());
    assertEquals(2, screens().getStackSize());

    mHost.touchStop();
    mHost.touchButton(mContext.getString(R.string.volt_aa_stop_continue));
    assertTrue(mHost.look() instanceof NavigationTemplate);
    assertEquals(0, navigation().getNavigationEndedCount());

    mHost.touchStop();
    mHost.touchButton(mContext.getString(R.string.volt_aa_stop_end));
    assertSame(mHome, mHost.screen());
    assertEquals(1, navigation().getNavigationEndedCount());
    // Stopped by the driver: not an arrival.
    assertEquals(List.of(), toasts());
  }

  private long crosses()
  {
    final ActionStrip strip = ((NavigationTemplate) mHost.look()).getActionStrip();
    return Objects.requireNonNull(strip)
        .getActions()
        .stream()
        .filter(action -> action.getIcon() != null && action.getIcon().getIcon().getResId() == R.drawable.ic_close)
        .count();
  }

  /// Android Auto has a cross on its trip card: ours comes with our card only, or there would be two, or none.
  @Test
  public void theDrawnTripReplacesTheCardOfTheHostWithItsCross() throws ReflectiveOperationException
  {
    final TravelEstimate estimate =
        new TravelEstimate.Builder(Distance.create(12, Distance.UNIT_KILOMETERS), ZonedDateTime.now()).build();
    mTrip = new Trip.Builder()
                .addDestination(new Destination.Builder().setName("Amiens").build(), estimate)
                .addStep(new Step.Builder("Amiens").build(), estimate)
                .build();
    startGuidance();
    final var left = new app.organicmaps.sdk.util.Distance(
        12, "12", (byte) app.organicmaps.sdk.util.Distance.Units.Kilometers.ordinal());
    VoltPlaceScreenStartTest.Core.sInfo = mock(RoutingInfo.class);
    final Field distance = RoutingInfo.class.getField("distToTarget");
    distance.setAccessible(true);
    distance.set(VoltPlaceScreenStartTest.Core.sInfo, left);
    assertNotNull(((NavigationTemplate) mHost.look()).getDestinationTravelEstimate());
    assertEquals(0, crosses());
    final ArgumentCaptor<Runnable> cards = ArgumentCaptor.forClass(Runnable.class);
    verify(mRenderer, atLeastOnce()).setHostCardsListener(cards.capture());

    // What Google reviews: its own card, whatever the screen.
    assertFalse(NavigationScreen.sDrawsTrip);
    when(mRenderer.getCardsPlace()).thenReturn(CardsPlace.LEFT_COLUMN);
    cards.getValue().run();
    assertNotNull(((NavigationTemplate) mHost.look()).getDestinationTravelEstimate());
    assertEquals(0, crosses());
    verify(mRenderer, never()).setDrawnTrip(notNull());

    NavigationScreen.sDrawsTrip = true;
    cards.getValue().run();
    assertNull(((NavigationTemplate) mHost.look()).getDestinationTravelEstimate());
    assertEquals(1, crosses());
    verify(mRenderer).setDrawnTrip(notNull());

    clearInvocations(mRenderer);
    when(mRenderer.getCardsPlace()).thenReturn(CardsPlace.BARS);
    cards.getValue().run();
    assertNotNull(((NavigationTemplate) mHost.look()).getDestinationTravelEstimate());
    assertEquals(0, crosses());
    verify(mRenderer).setDrawnTrip(null);

    // A lost position is said on our card, which stays where it is.
    when(mRenderer.getCardsPlace()).thenReturn(CardsPlace.LEFT_COLUMN);
    final ArgumentCaptor<DrawnTrip> drawn = ArgumentCaptor.forClass(DrawnTrip.class);
    guidancePosition().onLocationUpdateTimeout();
    assertNull(((NavigationTemplate) mHost.look()).getDestinationTravelEstimate());
    verify(mRenderer, atLeastOnce()).setDrawnTrip(drawn.capture());
    assertEquals(mContext.getString(R.string.volt_car_position_lost), drawn.getValue().notice().text());

    // Nothing stays over the map of another screen.
    guidancePosition().onLocationUpdated(new Location("gps"));
    clearInvocations(mRenderer);
    mHost.touchStop();
    verify(mRenderer, atLeastOnce()).setDrawnTrip(null);
    verify(mRenderer, never()).setDrawnTrip(notNull());
  }

  @Test
  public void anArrivalSaysSoAndComesBackHome()
  {
    startGuidance();
    mRouting.controller.cancel();
    assertSame(mHome, mHost.screen());
    assertEquals(List.of(mContext.getString(R.string.trip_finished)), toasts());
  }

  @Test
  public void aRecalculationKeepsTheGuidanceOnScreen()
  {
    startGuidance();
    final Screen guidance = mHost.screen();
    final LocationListener position = guidancePosition();
    // Off the route: no figures until the engine has another one.
    VoltPlaceScreenStartTest.Core.sInfo = null;
    position.onLocationUpdated(new Location("gps"));
    mHost.look();
    mRouting.found();
    final int before = mTrips;
    position.onLocationUpdated(new Location("gps"));
    assertSame(guidance, mHost.screen());
    assertTrue(mTrips > before);
    assertEquals(1, navigation().getNavigationStartedCount());
    assertEquals(0, navigation().getNavigationEndedCount());
  }

  @Test
  public void aLostPositionIsToldOnceAndTheGuidanceGoesOn()
  {
    startGuidance();
    final LocationListener position = guidancePosition();
    position.onLocationUpdateTimeout();
    position.onLocationUpdateTimeout();
    position.onLocationUpdated(new Location("gps"));
    assertTrue(mHost.screen() instanceof NavigationScreen);
    assertEquals(List.of(mContext.getString(R.string.volt_car_position_lost_toast)), toasts());
  }

  @Test
  public void aFailedRouteIsToldAndCanBeAskedAgain()
  {
    searchAndSelect("Amiens");
    when(mRouting.controller.isErrorEncountered()).thenReturn(true);
    mRouting.container.onCommonBuildError(ResultCodes.ROUTE_NOT_FOUND, new String[0]);
    mHost.touchButton(mContext.getString(R.string.downloader_retry));
    verify(mRouting.controller).checkAndBuildRoute();
    when(mRouting.controller.isErrorEncountered()).thenReturn(false);
    mRouting.found();
    mHost.touchButton(mContext.getString(R.string.p2p_start));
    assertTrue(mHost.screen() instanceof NavigationScreen);
  }

  /// The host counts the screens of a whole drive, not of one trip.
  @Test
  public void manyTripsInOneDriveNeverReachTheLimitOfTheHost()
  {
    for (int i = 0; i < 6; ++i)
    {
      searchAndSelect("Place " + i);
      if (i % 2 == 0)
      {
        // Given up before the start.
        mRouting.found();
        assertTrue(VoltCarHost.content(mHost.look()) instanceof PaneTemplate);
        mContext.getOnBackPressedDispatcher().onBackPressed();
        assertSame(mHome, mHost.screen());
        continue;
      }
      mRouting.found();
      mHost.touchButton(mContext.getString(R.string.p2p_start));
      mHost.touchStop();
      mHost.touchButton(mContext.getString(R.string.volt_aa_stop_end));
      assertSame(mHome, mHost.screen());
    }
    assertTrue(mHost.mostSteps() <= 4);
  }

  @Test
  public void everyTileOfTheHomeScreenOpensAndComesBack()
  {
    for (int title : new int[] {R.string.search, R.string.categories})
    {
      mHost.touchTile(mContext.getString(title));
      assertTrue(mHost.screen() != mHome);
      screens().pop();
      assertSame(mHome, mHost.screen());
    }
  }
}
