package app.organicmaps.car.util;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.net.Uri;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.testing.TestAppManager;
import androidx.car.app.testing.TestCarContext;
import app.organicmaps.car.R;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = app.organicmaps.car.screens.search.SearchScreenTest.Sdk.class)
public class IntentUtilsTest
{
  /// Volt 6.1: a destination given to the assistant during guidance was ignored without a word.
  @Test
  public void aDestinationAskedDuringGuidanceGetsAnAnswer()
  {
    final TestCarContext context = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
    final RoutingController routing = mock(RoutingController.class);
    when(routing.isNavigating()).thenReturn(true);
    try (MockedStatic<Logger> logger = mockStatic(Logger.class);
         MockedStatic<RoutingController> controller = mockStatic(RoutingController.class))
    {
      controller.when(RoutingController::get).thenReturn(routing);
      IntentUtils.processIntent(context, mock(OrganicMaps.class), mock(Renderer.class), mock(DisplayManager.class),
                                new Intent(CarContext.ACTION_NAVIGATE, Uri.parse("geo:0,0?q=Chartres")));
    }
    assertEquals(List.of(context.getString(R.string.volt_car_destination_while_navigating)),
                 ((TestAppManager) context.getCarService(AppManager.class)).getToastsShown());
  }
}
