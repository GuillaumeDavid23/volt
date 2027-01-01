package app.organicmaps.car.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.net.Uri;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestAppManager;
import androidx.car.app.testing.TestCarContext;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.ErrorScreen;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.api.RequestType;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.log.Logger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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

/// Volt 6.1: what the voice assistant sends to the car.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {app.organicmaps.car.screens.search.SearchScreenTest.Sdk.class, IntentUtilsTest.Core.class})
public class IntentUtilsTest
{
  private static final List<String> sParsed = new ArrayList<>();

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final RoutingController mRouting = mock(RoutingController.class);
  private MockedStatic<Logger> mLogger;
  private MockedStatic<RoutingController> mController;

  @Before
  public void setUp()
  {
    sParsed.clear();
    mLogger = mockStatic(Logger.class);
    mController = mockStatic(RoutingController.class);
    mController.when(RoutingController::get).thenReturn(mRouting);
    // The guidance, under what the assistant opens.
    mContext.getCarService(ScreenManager.class).push(new Screen(mContext) {
      @Override
      public Template onGetTemplate()
      {
        return new MessageTemplate.Builder("Guidance").build();
      }
    });
  }

  @After
  public void tearDown()
  {
    mController.close();
    mLogger.close();
  }

  private void say(String action, String uri)
  {
    IntentUtils.processIntent(mContext, mock(OrganicMaps.class), mock(Renderer.class), mock(DisplayManager.class),
                              new Intent(action, Uri.parse(uri)));
    // The test context has no running session to start a screen just pushed.
    final Screen top = mContext.getCarService(ScreenManager.class).getTop();
    if (!top.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.CREATED))
      new ScreenController(top).moveToState(Lifecycle.State.RESUMED);
  }

  private List<String> toasts()
  {
    return ((TestAppManager) mContext.getCarService(AppManager.class))
        .getToastsShown()
        .stream()
        .map(CharSequence::toString)
        .toList();
  }

  @Test
  public void aDestinationAskedDuringGuidanceIsConfirmedFirst()
  {
    when(mRouting.isNavigating()).thenReturn(true);
    say(CarContext.ACTION_NAVIGATE, "geo:0,0?q=Chartres");
    say(CarContext.ACTION_NAVIGATE, "geo:0,0?q=Orleans");
    final ScreenManager manager = mContext.getCarService(ScreenManager.class);
    assertTrue(manager.getTop() instanceof ErrorScreen);
    assertEquals(2, manager.getStackSize());
    assertEquals(List.of(), sParsed);
    verify(mRouting, never()).cancel();

    when(mRouting.cancel()).thenAnswer(call -> {
      when(mRouting.isNavigating()).thenReturn(false);
      return true;
    });
    press(R.string.volt_car_new_destination_change);
    verify(mRouting).cancel();
    assertEquals(List.of("geo:0,0?q=Orleans"), sParsed);
  }

  @Test
  public void theGuidanceGoesOnWhenTheDriverKeepsIt()
  {
    when(mRouting.isNavigating()).thenReturn(true);
    say(CarContext.ACTION_NAVIGATE, "geo:48.1,2.3?q=Chartres");
    press(R.string.volt_aa_stop_continue);
    verify(mRouting, never()).cancel();
    assertEquals(List.of(), sParsed);
  }

  @Test
  public void bothWaysToAskForAPlaceAreHeard()
  {
    say(CarContext.ACTION_NAVIGATE, "geo:0,0?q=Chartres");
    say(Intent.ACTION_VIEW, "geo:0,0?q=restaurants+nearby");
    assertEquals(List.of("geo:0,0?q=Chartres", "geo:0,0?q=restaurants+nearby"), sParsed);
  }

  @Test
  public void whatCannotBeDoneByVoiceIsSaid()
  {
    say(Intent.ACTION_VIEW, "geo.action:?act=report_crash");
    when(mRouting.isNavigating()).thenReturn(true);
    say(CarContext.ACTION_NAVIGATE, "geo:0,0?q=Chartres&intent=add_a_stop");
    assertEquals(List.of(mContext.getString(R.string.volt_car_voice_action_unsupported),
                         mContext.getString(R.string.volt_car_voice_stop_unsupported)),
                 toasts());
  }

  private void press(int title)
  {
    final MessageTemplate template =
        (MessageTemplate) mContext.getCarService(ScreenManager.class).getTop().onGetTemplate();
    for (Action action : template.getActions())
    {
      if (mContext.getString(title).equals(Objects.requireNonNull(action.getTitle()).toString()))
        Objects.requireNonNull(action.getOnClickDelegate()).sendClick(new OnDoneCallback() {});
    }
    ShadowLooper.idleMainLooper();
  }

  @Implements(Framework.class)
  public static class Core
  {
    @Implementation
    protected static int nativeParseAndSetApiUrl(String url)
    {
      sParsed.add(url);
      return RequestType.INCORRECT;
    }
  }
}
