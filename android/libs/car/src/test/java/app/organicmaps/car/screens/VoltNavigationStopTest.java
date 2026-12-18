package app.organicmaps.car.screens;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

import android.os.Handler;
import androidx.car.app.CarContext;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import java.lang.reflect.Field;
import org.junit.Test;
import org.mockito.Answers;
import org.mockito.MockedStatic;

/// Alpha 4 (road test 17/12): after the host stops navigation, NavigationManager.updateTrip() throws
/// "Navigation is not started". The 30 s battery refresh must not call it while the screen is still alive.
public class VoltNavigationStopTest
{
  @Test
  public void hostStopEndsTripUpdatesAndTheBatteryRefresh() throws ReflectiveOperationException
  {
    final CarContext context = mock(CarContext.class);
    final LocationHelper location = mock(LocationHelper.class);
    final Renderer renderer = mock(Renderer.class);
    final NavigationScreen screen = mock(NavigationScreen.class, withSettings().defaultAnswer(invocation -> {
      return switch (invocation.getMethod().getName())
      {
        case "getCarContext" -> context;
        case "getLocationHelper" -> location;
        case "getSurfaceRenderer" -> renderer;
        default -> Answers.RETURNS_DEFAULTS.answer(invocation);
      };
    }));
    // The phone is the routing container: cancel() does not reach this screen, which stays alive.
    final RoutingController controller = mock(RoutingController.class);
    final Handler handler = mock(Handler.class);
    set(screen, "mRoutingController", controller);
    set(screen, "mBatteryRefreshHandler", handler);
    set(screen, "mHostNavigationActive", true);
    final Runnable refresh = () -> {};
    set(screen, "mBatteryRefresh", refresh); // a mock skips field initializers
    doCallRealMethod().when(screen).onStopNavigation();

    try (MockedStatic<Logger> ignored = mockStatic(Logger.class))
    {
      screen.onStopNavigation();
    }

    assertFalse((Boolean) get(screen, "mHostNavigationActive"));
    verify(handler).removeCallbacks(refresh);
    verify(controller).cancel(false);
    assertSame(handler, get(screen, "mBatteryRefreshHandler"));
  }

  private static Field field(String name) throws NoSuchFieldException
  {
    final Field field = NavigationScreen.class.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static void set(Object target, String name, Object value) throws ReflectiveOperationException
  {
    field(name).set(target, value);
  }

  private static Object get(Object target, String name) throws ReflectiveOperationException
  {
    return field(name).get(target);
  }
}
