package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.location.Location;
import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarText;
import androidx.car.app.model.Distance;
import androidx.car.app.model.DurationSpan;
import androidx.car.app.model.Header;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestAppManager;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.util.SuggestionsHelpers;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.RoutingHelpers;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.routing.ResultCodes;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.ev.nav.NavTripSummary;
import fr.hexoria.volt.ev.nav.StopAhead;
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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

/// Volt 6.1: Start in the car follows the phone's preparation, and a trip without a position says so.
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.
Config(shadows = {VoltCarVehicleScreenTest.Sdk.class, VoltPlaceScreenStartTest.Core.class,
                  VoltCarPlanningCameraTest.Engine.class, VoltCarPlanningCameraTest.Position.class})
public class VoltPlaceScreenStartTest
{
  private static final VoltCarPreparation.State BUSY = new VoltCarPreparation.State(0, false, false, false, "Checking");
  private static final VoltCarPreparation.State READY =
      new VoltCarPreparation.State(4, true, false, false, "2 charges");

  private static final class Preparation implements VoltCarPreparation.Source
  {
    VoltCarPreparation.State mState = BUSY;
    boolean mWaits;
    int mClosed;
    final List<Runnable> mListeners = new ArrayList<>();
    VoltCarPreparation.Trip mTrip = new VoltCarPreparation.Trip(List.of(), List.of());

    @Override
    public VoltCarPreparation.Trip trip()
    {
      return mTrip;
    }

    @Override
    public boolean choose(VoltCarPreparation.Route route)
    {
      return false;
    }

    @Override
    public VoltCarPreparation.State state()
    {
      return mState;
    }

    @Override
    public boolean waitsForPosition()
    {
      return mWaits;
    }

    @Override
    public void onPlanningClosed()
    {
      ++mClosed;
    }

    @Override
    public void addListener(Runnable listener)
    {
      mListeners.add(listener);
    }

    @Override
    public void removeListener(Runnable listener)
    {
      mListeners.remove(listener);
    }
  }

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final Preparation mPreparation = new Preparation();
  private final RoutingController mRouting = mock(RoutingController.class);
  private final LocationHelper mLocation = mock(LocationHelper.class);
  private final MapObject mPlace = MapObject.createMapObject(MapObject.POI, "Finish", "", 1, 2);
  private final List<MockedStatic<?>> mStatics = new ArrayList<>();
  private PlaceScreen mScreen;
  private ScreenController mController;

  private <T> MockedStatic<T> fake(Class<T> type)
  {
    final MockedStatic<T> fake = mockStatic(type);
    mStatics.add(fake);
    return fake;
  }

  @Before
  public void openScreen()
  {
    fake(Logger.class);
    fake(Config.class);
    fake(RoutingController.class).when(RoutingController::get).thenReturn(mRouting);
    final MockedStatic<UiHelpers> helpers = fake(UiHelpers.class);
    helpers.when(() -> UiHelpers.createMapController(any(), any(), any()))
        .thenReturn(new MapController.Builder().build());
    helpers.when(() -> UiHelpers.createSettingsActionStrip(any(), any()))
        .thenReturn(new ActionStrip.Builder().addAction(Action.PAN).build());
    fake(RoutingHelpers.class)
        .when(() -> RoutingHelpers.createDistance(any()))
        .thenReturn(Distance.create(12, Distance.UNIT_KILOMETERS));
    Core.sInfo = mock(RoutingInfo.class);
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));

    final MapObject start = MapObject.createMapObject(MapObject.POI, "Start", "", 3, 4);
    when(mRouting.getStartPoint()).thenReturn(start);
    when(mRouting.getEndPoint()).thenReturn(mPlace);
    when(mRouting.getLastRouterType()).thenReturn(PlaceScreen.ROUTER);
    when(mRouting.isPlanning()).thenReturn(true);
    when(mRouting.isBuilt()).thenReturn(true);
    VoltCarPreparation.set(mPreparation);
    open(mPlace);
  }

  private void open(MapObject place)
  {
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(mLocation);
    mScreen = new PlaceScreen.Builder(mContext, sdk, mock(Renderer.class)).setMapObject(place).build();
    mController = new ScreenController(mScreen);
    mController.moveToState(Lifecycle.State.RESUMED);
    mContext.getCarService(ScreenManager.class).push(mScreen);
  }

  @After
  public void close()
  {
    VoltCarPreparation.set(null);
    VoltCarVehicle.set(null);
    mStatics.forEach(MockedStatic::close);
  }

  @Test
  public void aRouteStillBeingPreparedCannotStart()
  {
    assertEquals(List.of(), titles(pane()));
    assertEquals("Checking", lastRow(pane()).getTexts().get(1).toString());
  }

  @Test
  public void aReadyTripStarts()
  {
    mPreparation.mState = READY;
    press(R.string.p2p_start);
    verify(mRouting).start();
  }

  /// Google's host presses a default action by itself, even « Start anyway » out of range.
  @Test
  public void onlyTheDriverStartsTheTrip()
  {
    mPreparation.mState = READY;
    assertEquals(0, action(pane(), R.string.p2p_start).getFlags() & Action.FLAG_DEFAULT);
    mPreparation.mState = new VoltCarPreparation.State(6, true, false, true, "Out of range");
    assertEquals(0, action(pane(), R.string.volt_car_start_anyway).getFlags() & Action.FLAG_DEFAULT);
  }

  @Test
  public void aStartAskedOnThePhonesPlaceholderNeedsATripThatMissesNothing()
  {
    mScreen.startIfReady();
    mPreparation.mState = new VoltCarPreparation.State(0, false, true, false, "Level?");
    mScreen.startIfReady();
    mPreparation.mState = new VoltCarPreparation.State(6, true, false, true, "Out of range");
    mScreen.startIfReady();
    verify(mRouting, never()).start();

    mPreparation.mState = READY;
    mScreen.startIfReady();
    verify(mRouting).start();
  }

  @Test
  public void withoutAPreparationTheRouterDecidesAlone()
  {
    VoltCarPreparation.set(null);
    press(R.string.p2p_start);
    verify(mRouting).start();
  }

  @Test
  public void anOldButtonNeverLaunchesAnotherResult()
  {
    mPreparation.mState = READY;
    final Action old = action(pane(), R.string.p2p_start);
    mPreparation.mState = BUSY;
    press(old);
    mPreparation.mState = new VoltCarPreparation.State(5, true, false, false, "2 charges");
    press(old);
    mPreparation.mState = new VoltCarPreparation.State(6, true, false, true, "Out of range");
    press(old);
    verify(mRouting, never()).start();
  }

  @Test
  public void aTripOutOfRangeSaysSoBeforeItStarts()
  {
    mPreparation.mState = new VoltCarPreparation.State(6, true, false, true, "Out of range");
    assertEquals(List.of(mContext.getString(R.string.volt_car_start_anyway)), titles(pane()));
    assertEquals("Out of range", lastRow(pane()).getTexts().get(1).toString());
    assertEquals(CarColor.YELLOW, Objects.requireNonNull(lastRow(pane()).getImage()).getTint());
  }

  @Test
  public void anUnknownLevelIsAskedForInsteadOfStart()
  {
    VoltCarVehicle.set(mock(VoltCarVehicle.Source.class));
    mPreparation.mState = new VoltCarPreparation.State(0, false, true, false, "Level?");
    assertEquals(List.of(mContext.getString(R.string.volt_car_level_enter)), titles(pane()));
  }

  @Test
  public void theHostSeesAsManyRowsInEachState()
  {
    final int busy = pane().getRows().size();
    mPreparation.mState = READY;
    assertEquals(busy, pane().getRows().size());
  }

  @Test
  public void theRoutesAndChargesOpenFromTheTripOnceThereAreSome()
  {
    mPreparation.mState = READY;
    assertEquals(1, header().getEndHeaderActions().size());
    mPreparation.mTrip =
        new VoltCarPreparation.Trip(List.of(), List.of(new VoltCarPreparation.Stop("Station", "9 km")));
    assertEquals(2, header().getEndHeaderActions().size());
    press(header().getEndHeaderActions().get(0));
    assertTrue(mContext.getCarService(ScreenManager.class).getTop() instanceof VoltCarRoutesScreen);
  }

  @Test
  public void mapsThatWouldOnlyImproveTheTripDoNotHideIt()
  {
    mScreen.onCommonBuildError(ResultCodes.NEED_MORE_MAPS, new String[] {"France_Upper Normandy"});
    assertEquals(mScreen, mContext.getCarService(ScreenManager.class).getTop());
  }

  @Test
  public void aFailedRouteCanBeAskedAgain()
  {
    Core.sInfo = null;
    when(mRouting.isBuilt()).thenReturn(false);
    when(mRouting.isErrorEncountered()).thenReturn(true);
    press(R.string.downloader_retry);
    verify(mRouting).checkAndBuildRoute();
  }

  @Test
  public void aTripWithoutAPositionSaysSoThenStartsFromTheFirstOne()
  {
    final ArgumentCaptor<LocationListener> listener = ArgumentCaptor.forClass(LocationListener.class);
    verify(mLocation).addListener(listener.capture());
    listener.getValue().onLocationUpdated(new Location("gps"));
    verify(mRouting, never()).setStartPoint(any());

    Core.sInfo = null;
    when(mRouting.isBuilt()).thenReturn(false);
    when(mRouting.getStartPoint()).thenReturn(null);
    assertEquals(mContext.getString(R.string.volt_car_position_waiting), lastRow(pane()).getTexts().get(0).toString());

    listener.getValue().onLocationUpdated(new Location("gps"));
    verify(mRouting, never()).setStartPoint(any());
    final MapObject here = MapObject.createMapObject(MapObject.MY_POSITION, "", "", 5, 6);
    when(mLocation.getMyPosition()).thenReturn(here);
    listener.getValue().onLocationUpdated(new Location("gps"));
    verify(mRouting, times(1)).setStartPoint(here);
  }

  @Test
  public void aRestoredTripMayWaitForItsFirstPositionWithoutAPlace()
  {
    Core.sInfo = null;
    when(mRouting.isPlanning()).thenReturn(false);
    when(mRouting.isBuilt()).thenReturn(false);
    when(mRouting.getEndPoint()).thenReturn(null);
    open(null);
    assertEquals(mContext.getString(R.string.volt_car_position_waiting), lastRow(pane()).getTexts().get(0).toString());
    verify(mRouting, never()).restoreRoute();

    when(mLocation.getMyPosition()).thenReturn(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 5, 6));
    assertEquals(true, pane().isLoading());

    // The route built from there brings the place.
    Core.sInfo = mock(RoutingInfo.class);
    when(mRouting.isPlanning()).thenReturn(true);
    when(mRouting.isBuilt()).thenReturn(true);
    when(mRouting.getEndPoint()).thenReturn(mPlace);
    mScreen.onBuiltRoute();
    assertEquals("Finish", pane().getRows().get(0).getTitle().toString());
  }

  @Test
  public void aStartRefusedForLackOfAPositionIsTold()
  {
    mPreparation.mState = READY;
    mPreparation.mWaits = true;
    press(R.string.p2p_start);
    verify(mRouting).start();
    assertEquals(List.of(mContext.getString(R.string.volt_car_start_waiting)), toasts());
  }

  /// A trip prepared for later is worked out again for now first: the phone alone said it.
  @Test
  public void aStartThatHasToWaitForANewRouteIsTold()
  {
    mPreparation.mState = READY;
    press(R.string.p2p_start);
    assertEquals(List.of(mContext.getString(R.string.volt_car_trip_changed)), toasts());
  }

  @Test
  public void aStartThatWorksSaysNothing()
  {
    mPreparation.mState = READY;
    doAnswer(call -> when(mRouting.isNavigating()).thenReturn(true)).when(mRouting).start();
    press(R.string.p2p_start);
    assertEquals(List.of(), toasts());
  }

  private List<String> toasts()
  {
    return ((TestAppManager) mContext.getCarService(AppManager.class))
        .getToastsShown()
        .stream()
        .map(Object::toString)
        .toList();
  }

  /// As on the phone and during the guidance.
  @Test
  public void theDurationCountsThePlannedCharging()
  {
    final NavTripSummary summary =
        NavTripSummary.Companion.compute(0L, 3600L, 250.0, List.of(new StopAhead("A", 100.0, 20.0, 1800L)), null);
    VoltCarTripSource.set(info -> summary);
    try
    {
      final CarText figures = lastRow(pane()).getTexts().get(0);
      final DurationSpan span = (DurationSpan) figures.getSpans().get(0).getCarSpan();
      assertEquals(5400, span.getDurationSeconds());
    }
    finally
    {
      VoltCarTripSource.set(null);
    }
  }

  /// Another number of rows, another title or a new spinner counts as one more screen, and the fifth closes VoltNav.
  @Test
  public void everyStateOfTheTripIsARefreshForTheHost()
  {
    final RoutingInfo route = Core.sInfo;
    final List<String> rows = rowTitles(pane());
    when(mRouting.isBuilt()).thenReturn(false);
    Core.sInfo = null;
    assertEquals(rows, rowTitles(pane()));
    assertEquals(mContext.getString(R.string.volt_car_route_computing), lastRow(pane()).getTexts().get(0).toString());
    when(mRouting.isErrorEncountered()).thenReturn(true);
    assertEquals(rows, rowTitles(pane()));
    assertEquals(mContext.getString(R.string.unable_to_calc_alert_title), lastRow(pane()).getTexts().get(0).toString());
    when(mRouting.isErrorEncountered()).thenReturn(false);
    when(mRouting.getStartPoint()).thenReturn(null);
    assertEquals(rows, rowTitles(pane()));
    Core.sInfo = route;
    assertEquals(rows, rowTitles(pane()));
  }

  /// A long computation never leaves a spinner alone, even when the screen was opened without the place.
  @Test
  public void aTripBeingComputedSaysWhereAndWhat()
  {
    Core.sInfo = null;
    when(mRouting.isBuilt()).thenReturn(false);
    when(mRouting.getEndPoint()).thenReturn(mPlace);
    open(null);
    assertEquals(false, pane().isLoading());
    assertEquals("Finish", rowTitles(pane()).get(0));
    assertEquals(mContext.getString(R.string.volt_car_route_computing), lastRow(pane()).getTexts().get(0).toString());
  }

  private static List<String> rowTitles(Pane pane)
  {
    return pane.getRows().stream().map(row -> Objects.requireNonNull(row.getTitle()).toString()).toList();
  }

  /// Home, categories, results, trip: a list on top would be the fifth screen, which the host refuses.
  @Test
  public void aDeepTripReopensFromHomeBeforeItsRoutes()
  {
    fake(SuggestionsHelpers.class);
    fake(VoltCarUi.class);
    final ScreenManager manager = mContext.getCarService(ScreenManager.class);
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(mLocation);
    final MapScreen home = new MapScreen(mContext, sdk, mock(Renderer.class));
    push(home);
    manager.remove(mScreen);
    push(new ErrorScreen.Builder(mContext, sdk).setErrorMessage(R.string.search).build());
    push(new ErrorScreen.Builder(mContext, sdk).setErrorMessage(R.string.search).build());
    open(mPlace);
    mPreparation.mState = READY;
    mPreparation.mTrip = new VoltCarPreparation.Trip(List.of(), List.of(new VoltCarPreparation.Stop("A", "20 min")));

    assertEquals(4, manager.getStackSize());
    press(header().getEndHeaderActions().get(0));
    assertSame(home, manager.getTop());
    assertEquals(1, manager.getStackSize());

    // The host shows the home screen: it counts from there again.
    home.onGetTemplate();
    ShadowLooper.idleMainLooper();
    assertEquals(3, manager.getStackSize());
    assertTrue(manager.getTop() instanceof VoltCarRoutesScreen);
    verify(mRouting, never()).cancel();
  }

  private void push(Screen screen)
  {
    new ScreenController(screen).moveToState(Lifecycle.State.RESUMED);
    mContext.getCarService(ScreenManager.class).push(screen);
  }

  @Test
  public void leavingTheTripEndsItForGood()
  {
    mScreen.onBackPressed();
    verify(mRouting).cancel();
    assertEquals(1, mPreparation.mClosed);
  }

  @Test
  public void nothingListensOnceTheScreenIsClosed()
  {
    assertEquals(1, mPreparation.mListeners.size());
    mController.moveToState(Lifecycle.State.DESTROYED);
    assertEquals(0, mPreparation.mListeners.size());
    verify(mLocation).removeListener(any());
  }

  private Header header()
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) mScreen.onGetTemplate();
    return Objects.requireNonNull(((PaneTemplate) template.getContentTemplate()).getHeader());
  }

  private Pane pane()
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) mScreen.onGetTemplate();
    return ((PaneTemplate) template.getContentTemplate()).getPane();
  }

  private static Row lastRow(Pane pane)
  {
    return pane.getRows().get(pane.getRows().size() - 1);
  }

  private static List<String> titles(Pane pane)
  {
    return pane.getActions().stream().map(a -> Objects.requireNonNull(a.getTitle()).toString()).toList();
  }

  private Action action(Pane pane, int title)
  {
    return pane.getActions()
        .stream()
        .filter(a -> mContext.getString(title).equals(Objects.requireNonNull(a.getTitle()).toString()))
        .findFirst()
        .orElseThrow();
  }

  private void press(int title)
  {
    press(action(pane(), title));
  }

  private static void press(Action action)
  {
    Objects.requireNonNull(action.getOnClickDelegate()).sendClick(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
  }

  @Implements(Framework.class)
  public static class Core
  {
    static RoutingInfo sInfo;
    static boolean sInCarPark;

    @Implementation
    protected static RoutingInfo nativeGetRouteFollowingInfo()
    {
      return sInfo;
    }

    @Implementation
    protected static boolean nativeIsInCarPark()
    {
      return sInCarPark;
    }

    @Implementation
    protected static double[] nativeGetRouteRect()
    {
      return null;
    }

    @Implementation
    protected static RouteMarkData[] nativeGetRoutePoints()
    {
      return new RouteMarkData[0];
    }

    @Implementation
    protected static String nativeGetAddress(double lat, double lon)
    {
      return "";
    }
  }
}
