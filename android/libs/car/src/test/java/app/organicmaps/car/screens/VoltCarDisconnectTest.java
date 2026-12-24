package app.organicmaps.car.screens;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import androidx.car.app.CarContext;
import androidx.car.app.HostDispatcher;
import androidx.car.app.navigation.NavigationManager;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.test.core.app.ApplicationProvider;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.sound.TtsPlayer;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Answers;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

/// When the car session ends, the library's NavigationManager itself asks the app to stop navigation. The phone must go
/// on guiding: only the driver, or a host that stops navigation while connected, cancels the route.
@RunWith(RobolectricTestRunner.class)
public class VoltCarDisconnectTest
{
  @Test
  public void theRouteOutlivesTheCarSession() throws ReflectiveOperationException
  {
    final CarContext context = mock(CarContext.class);
    when(context.getMainExecutor()).thenReturn(ApplicationProvider.getApplicationContext().getMainExecutor());
    when(context.getMainLooper()).thenReturn(android.os.Looper.getMainLooper());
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
    final RoutingController controller = mock(RoutingController.class);
    when(controller.isNavigating()).thenReturn(true);

    final LifecycleOwner owner = mock(LifecycleOwner.class);
    final LifecycleRegistry session = new LifecycleRegistry(owner);
    when(owner.getLifecycle()).thenReturn(session);
    final NavigationManager manager = NavigationManager.create(context, new HostDispatcher(), session);
    session.handleLifecycleEvent(Lifecycle.Event.ON_CREATE);
    manager.setNavigationManagerCallback(screen);
    manager.navigationStarted();

    set(screen, "mRoutingController", controller);
    set(screen, "mNavigationManager", manager);
    set(screen, "mNavigationLifecycleStarted", true);
    doCallRealMethod().when(screen).onDestroy(owner);
    doCallRealMethod().when(screen).onStopNavigation();

    try (MockedStatic<ThemeUtils> ignored = mockStatic(ThemeUtils.class);
         MockedStatic<TtsPlayer> ignoredToo = mockStatic(TtsPlayer.class))
    {
      session.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY);
      screen.onDestroy(owner);
      ShadowLooper.idleMainLooper();
    }

    verify(controller, never()).cancel(anyBoolean());
    verify(controller, never()).cancel();
    verify(controller).onSaveState(screen);
    verify(controller).detach(screen);
  }

  private static void set(Object target, String name, Object value) throws ReflectiveOperationException
  {
    final Field field = NavigationScreen.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(target, value);
  }
}
