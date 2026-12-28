package app.organicmaps.car.screens.settings;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.VoltCarRoadEvents;
import app.organicmaps.car.screens.VoltCarVehicleScreenTest;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

/// The settings of the car: six rows at most, and the way to stop the guidance where Android Auto draws no cross.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {VoltCarVehicleScreenTest.Sdk.class, SettingsScreenTest.Core.class})
public class SettingsScreenTest
{
  /// The engine is not loaded in JVM tests.
  @Implements(Framework.class)
  public static class Core
  {
    @Implementation
    protected static void nativeGet3dMode(Framework.Params3dMode result)
    {}
  }

  private static final int LIMIT = 6;

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final List<MockedStatic<?>> mStatics = new ArrayList<>();
  private final RoutingController mRouting = mock(RoutingController.class);
  private MockedStatic<VoltCarRoadEvents> mEvents;

  private <T> MockedStatic<T> fake(Class<T> type)
  {
    final MockedStatic<T> fake = mockStatic(type);
    mStatics.add(fake);
    return fake;
  }

  @Before
  public void setUp()
  {
    fake(Logger.class);
    fake(app.organicmaps.sdk.util.Config.class);
    fake(ThemeUtils.class).when(() -> ThemeUtils.getThemeMode(any())).thenReturn(ThemeUtils.ThemeMode.values()[0]);
    fake(UiHelpers.class)
        .when(() -> UiHelpers.createMapController(any(), any(), any()))
        .thenReturn(new MapController.Builder().build());
    fake(RoutingController.class).when(RoutingController::get).thenReturn(mRouting);
    mEvents = fake(VoltCarRoadEvents.class);
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
  }

  @After
  public void tearDown()
  {
    mStatics.forEach(MockedStatic::close);
  }

  private SettingsScreen open()
  {
    return new SettingsScreen(mContext, mock(OrganicMaps.class), mock(Renderer.class));
  }

  private static List<Row> rows(SettingsScreen screen)
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) screen.onGetTemplateImpl();
    return Objects.requireNonNull(((ListTemplate) template.getContentTemplate()).getSingleList())
        .getItems()
        .stream()
        .map(Row.class ::cast)
        .toList();
  }

  private boolean offersToStop()
  {
    final String stop = mContext.getString(R.string.volt_car_stop_guidance);
    return rows(open()).stream().anyMatch(row -> stop.equals(Objects.requireNonNull(row.getTitle()).toString()));
  }

  @Test
  public void stopIsOfferedDuringGuidanceOnlyAndTheRowsFit()
  {
    for (boolean guidance : new boolean[] {false, true})
      for (boolean events : new boolean[] {false, true})
      {
        when(mRouting.isNavigating()).thenReturn(guidance);
        mEvents.when(VoltCarRoadEvents::hasEvents).thenReturn(events);
        assertEquals(LIMIT, rows(open()).size());
        assertEquals(guidance, offersToStop());
      }
  }

  @Test
  public void stopClosesTheSettingsAndTellsTheGuidance()
  {
    when(mRouting.isNavigating()).thenReturn(true);
    mContext.getLifecycleOwner().mRegistry.setCurrentState(Lifecycle.State.RESUMED);
    final ScreenManager screens = mContext.getCarService(ScreenManager.class);
    screens.push(open());
    final SettingsScreen settings = open();
    final AtomicReference<Object> result = new AtomicReference<>();
    screens.pushForResult(settings, result::set);
    Objects.requireNonNull(rows(settings).get(0).getOnClickDelegate()).sendClick(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
    assertEquals(1, screens.getStackSize());
    assertEquals(SettingsScreen.STOP_GUIDANCE, result.get());
  }
}
