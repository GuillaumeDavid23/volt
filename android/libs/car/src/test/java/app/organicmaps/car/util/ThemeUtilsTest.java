package app.organicmaps.car.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import android.content.res.Configuration;
import androidx.car.app.testing.TestCarContext;
import app.organicmaps.sdk.MapStyle;
import app.organicmaps.sdk.routing.RoutingController;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/// Volt: the map stays dark by night until the car itself says that it is day.
@RunWith(RobolectricTestRunner.class)
public class ThemeUtilsTest
{
  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private MockedStatic<RoutingController> mController;
  private MockedStatic<MapStyle> mStyle;

  @Before
  public void setUp()
  {
    final RoutingController routing = mock(RoutingController.class);
    when(routing.isVehicleNavigation()).thenReturn(true);
    mController = mockStatic(RoutingController.class);
    mController.when(RoutingController::get).thenReturn(routing);
    mStyle = mockStatic(MapStyle.class);
    ThemeUtils.setCarConfiguration(null);
  }

  @After
  public void tearDown()
  {
    ThemeUtils.setCarConfiguration(null);
    mStyle.close();
    mController.close();
  }

  private static Configuration configuration(int night)
  {
    final Configuration configuration = new Configuration();
    configuration.uiMode = Configuration.UI_MODE_TYPE_CAR | night;
    return configuration;
  }

  /// What the resources of the CarContext say, which Android can set back to their first value.
  @SuppressWarnings("deprecation")
  private void resourcesSay(int night)
  {
    mContext.getResources().updateConfiguration(configuration(night), mContext.getResources().getDisplayMetrics());
  }

  @Test
  public void nightOfTheCarOutlivesResourcesSetBackToDay()
  {
    resourcesSay(Configuration.UI_MODE_NIGHT_NO);
    ThemeUtils.setCarConfiguration(configuration(Configuration.UI_MODE_NIGHT_YES));
    assertFalse(mContext.isDarkMode());
    mStyle.when(MapStyle::get).thenReturn(MapStyle.VehicleDark);
    ThemeUtils.update(mContext, true);
    mStyle.verify(() -> MapStyle.set(MapStyle.VehicleClear), never());

    mStyle.when(MapStyle::get).thenReturn(MapStyle.VehicleClear);
    ThemeUtils.update(mContext, true);
    mStyle.verify(() -> MapStyle.set(MapStyle.VehicleDark));
  }

  @Test
  public void dayOfTheCarBringsTheLightMapBack()
  {
    resourcesSay(Configuration.UI_MODE_NIGHT_YES);
    ThemeUtils.setCarConfiguration(configuration(Configuration.UI_MODE_NIGHT_NO));
    mStyle.when(MapStyle::get).thenReturn(MapStyle.VehicleDark);
    ThemeUtils.update(mContext, true);
    mStyle.verify(() -> MapStyle.set(MapStyle.VehicleClear));
  }

  @Test
  public void newSessionReadsTheContextOfTheCar()
  {
    resourcesSay(Configuration.UI_MODE_NIGHT_YES);
    assertTrue(ThemeUtils.isCarNight(mContext));
    resourcesSay(Configuration.UI_MODE_NIGHT_NO);
    assertFalse(ThemeUtils.isCarNight(mContext));
  }
}
