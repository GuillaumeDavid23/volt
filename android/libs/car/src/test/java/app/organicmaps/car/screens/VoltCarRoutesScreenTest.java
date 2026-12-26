package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.ScreenManager;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.SectionedItemList;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.util.log.Logger;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/// Volt 6.1: the car lists and chooses the phone's routes, and lists the planned charges.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = VoltCarVehicleScreenTest.Sdk.class)
public class VoltCarRoutesScreenTest
{
  private static final int LIMIT = 6;
  private static final VoltCarPreparation.Route SHOWN_WITHOUT_TOLL =
      new VoltCarPreparation.Route(6, 0, "1 h 04 · 61 km", "no toll", "1 charge", true, false);
  private static final VoltCarPreparation.Route SHOWN =
      new VoltCarPreparation.Route(3, 0, "1 h 04 · 61 km", "Fastest", "1 charge", true, false);
  private static final VoltCarPreparation.Route OTHER =
      new VoltCarPreparation.Route(3, 1, "1 h 20 · 58 km", "no toll", "⚠ below the reserve", false, true);

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final VoltCarPreparation.Source mSource = mock(VoltCarPreparation.Source.class);
  private final AppManager mHost = mock(AppManager.class);
  private MockedStatic<Logger> mLogger;
  private MockedStatic<UiHelpers> mHelpers;
  private VoltCarRoutesScreen mScreen;

  @Before
  public void openScreen()
  {
    mLogger = mockStatic(Logger.class);
    mHelpers = mockStatic(UiHelpers.class);
    mHelpers.when(() -> UiHelpers.createMapController(any(), any(), any()))
        .thenReturn(new MapController.Builder().build());
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final ConstraintManager constraints = mock(ConstraintManager.class);
    when(constraints.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)).thenReturn(LIMIT);
    mContext.overrideCarService(ConstraintManager.class, constraints);
    show(List.of(SHOWN, OTHER), 1);
    mScreen = new VoltCarRoutesScreen(mContext, mock(OrganicMaps.class), mock(Renderer.class), mSource);
    new ScreenController(mScreen).moveToState(Lifecycle.State.RESUMED);
    mContext.getCarService(ScreenManager.class).push(mScreen);
    sections();
    mContext.overrideCarService(AppManager.class, mHost);
  }

  @After
  public void close()
  {
    mHelpers.close();
    mLogger.close();
  }

  private void show(List<VoltCarPreparation.Route> routes, int stops)
  {
    when(mSource.trip())
        .thenReturn(new VoltCarPreparation.Trip(
            routes,
            IntStream.range(0, stops).mapToObj(i -> new VoltCarPreparation.Stop("S" + i, "20 → 80 %")).toList()));
  }

  @Test
  public void theRoutesAndTheChargesAreListed()
  {
    assertEquals(2, sections().size());
    assertEquals("1 h 04 · 61 km", row(0, 0).getTitle().toString());
    assertEquals("⚠ below the reserve", row(0, 1).getTexts().get(1).toString());
    assertEquals("S0", row(1, 0).getTitle().toString());
    assertNull(row(1, 0).getOnClickDelegate());
  }

  @Test
  public void aLongTripStaysWithinTheRowsOfTheHostAndCountsTheRest()
  {
    show(List.of(SHOWN, OTHER), LIMIT - 2);
    assertEquals(LIMIT - 2, sections().get(1).getItemList().getItems().size());
    show(List.of(SHOWN, OTHER), 9);
    assertEquals(LIMIT - 2, sections().get(1).getItemList().getItems().size());
    assertEquals(mContext.getResources().getQuantityString(R.plurals.volt_car_more_charges, 6, 6),
                 row(1, LIMIT - 3).getTitle().toString());
  }

  @Test
  public void aRouteChosenInTheCarIsThePhonesChoice()
  {
    when(mSource.choose(OTHER)).thenReturn(true);
    tap(1);
    verify(mSource).choose(OTHER);
    verify(mHost, never()).showToast(any(), org.mockito.ArgumentMatchers.anyInt());
  }

  @Test
  public void aRouteOfAnOlderTripIsRefusedAloud()
  {
    tap(1);
    verify(mHost).showToast(mContext.getString(R.string.volt_car_routes_changed), 1);
  }

  @Test
  public void aChangeOnThePhoneRedrawsButTheWorkInProgressDoesNot()
  {
    final ArgumentCaptor<Runnable> listener = ArgumentCaptor.forClass(Runnable.class);
    verify(mSource).addListener(listener.capture());
    listener.getValue().run();
    when(mSource.trip()).thenReturn(null);
    listener.getValue().run();
    verify(mHost, never()).invalidate();
    assertEquals(2, sections().size());
    // Same rows, other texts: a refresh for the host.
    show(List.of(SHOWN_WITHOUT_TOLL, OTHER), 1);
    listener.getValue().run();
    verify(mHost, times(1)).invalidate();
    verify(mHost, never()).showToast(any(), org.mockito.ArgumentMatchers.anyInt());
  }

  /// Other rows would be one more screen for the host, which closes the app after five.
  @Test
  public void otherRoutesFoundMeanwhileCloseTheListAloud()
  {
    final ArgumentCaptor<Runnable> listener = ArgumentCaptor.forClass(Runnable.class);
    verify(mSource).addListener(listener.capture());
    show(List.of(SHOWN), 1);
    listener.getValue().run();
    verify(mHost).showToast(mContext.getString(R.string.volt_car_routes_changed), 1);
  }

  private ListTemplate list()
  {
    return (ListTemplate) ((MapWithContentTemplate) mScreen.onGetTemplate()).getContentTemplate();
  }

  private List<SectionedItemList> sections()
  {
    return list().getSectionedLists();
  }

  private Row row(int section, int index)
  {
    return (Row) sections().get(section).getItemList().getItems().get(index);
  }

  private void tap(int route)
  {
    Objects.requireNonNull(row(0, route).getOnClickDelegate()).sendClick(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
  }
}
