package app.organicmaps.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.SessionInfo;
import androidx.car.app.model.Action;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.testing.SessionController;
import androidx.car.app.testing.TestAppManager;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.R;
import app.organicmaps.car.screens.MapPlaceholderScreen;
import app.organicmaps.car.screens.MapScreen;
import app.organicmaps.car.screens.NavigationScreen;
import app.organicmaps.car.screens.PlaceScreen;
import app.organicmaps.car.screens.VoltCarPreparation;
import app.organicmaps.car.screens.download.DownloaderHelpers;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.MapsReadiness;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.CarSensorsManager;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.renderer.RendererFactory;
import app.organicmaps.sdk.display.DisplayChangedListener;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.display.DisplayType;
import app.organicmaps.sdk.downloader.MapManager;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationState;
import app.organicmaps.sdk.location.LocationUtils;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.StringUtils;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.app.VoltLifecycle;
import fr.hexoria.volt.ev.lifecycle.AppPresence;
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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

/// Volt: a trip prepared or guided on the phone is taken up in the car, without a new search.
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.
Config(sdk = 34, application = Application.class, shadows = AndroidAutoSessionContinuityTest.Sdk.class,
       instrumentedPackages = "app.organicmaps.sdk")
public class AndroidAutoSessionContinuityTest
{
  private static final VoltCarPreparation.State READY = new VoltCarPreparation.State(4, true, false, false, null);

  private TestCarContext mContext;
  private final MapsReadiness mReadiness = mock(MapsReadiness.class);
  private final DisplayManager mDisplay = new DisplayManager();
  private final RoutingController mRouting = mock(RoutingController.class);
  private final VoltCarPreparation.Source mPreparation = mock(VoltCarPreparation.Source.class);
  private final List<MockedStatic<?>> mStatics = new ArrayList<>();
  private MockedConstruction<CarSensorsManager> mSensors;
  private SessionController mController;
  private boolean mPhoneVisible;

  private <T> MockedStatic<T> fake(Class<T> type)
  {
    final MockedStatic<T> fake = mockStatic(type);
    mStatics.add(fake);
    return fake;
  }

  @Before
  public void preparesATripOnThePhone()
  {
    fake(Logger.class);
    fake(Config.class);
    fake(Framework.class).when(() -> Framework.nativeGetAddress(anyDouble(), anyDouble())).thenReturn("");
    fake(LocationState.class);
    fake(StringUtils.class);
    fake(ThemeUtils.class);
    fake(MapManager.class);
    fake(DownloaderHelpers.class);
    fake(LocationUtils.class).when(() -> LocationUtils.checkFineLocationPermission(any())).thenReturn(true);
    fake(RoutingController.class).when(RoutingController::get).thenReturn(mRouting);
    fake(RendererFactory.class)
        .when(() -> RendererFactory.create(any(), any(), any(), any()))
        .thenReturn(mock(Renderer.class));
    fake(VoltLifecycle.class)
        .when(VoltLifecycle::presence)
        .thenAnswer(call -> new AppPresence(mPhoneVisible, true, false, true));
    mSensors = mockConstruction(CarSensorsManager.class);
    doAnswer(call -> {
      ((Runnable) call.getArgument(0)).run();
      return null;
    })
        .when(mReadiness)
        .runWhenReady(any());

    final MapObject place = MapObject.createMapObject(MapObject.POI, "Finish", "", 1, 2);
    when(mRouting.getEndPoint()).thenReturn(place);
    when(mRouting.getLastRouterType()).thenReturn(PlaceScreen.ROUTER);
    when(mRouting.isPlanning()).thenReturn(true);
    when(mRouting.isBuilt()).thenReturn(true);
    when(mPreparation.state()).thenReturn(READY);

    mDisplay.addListener(DisplayType.Device, new DisplayChangedListener() {
      @Override
      public void onDisplayChangedToDevice(@NonNull Runnable onTaskFinishedCallback)
      {
        onTaskFinishedCallback.run();
      }

      @Override
      public void onDisplayChangedToCar(@NonNull Runnable onTaskFinishedCallback)
      {
        onTaskFinishedCallback.run();
      }
    });
  }

  @After
  public void close()
  {
    if (mController != null)
      moveTo(Lifecycle.State.DESTROYED);
    VoltCarPreparation.set(null);
    mSensors.close();
    mStatics.forEach(MockedStatic::close);
  }

  private void moveTo(Lifecycle.State state)
  {
    mContext.getLifecycleOwner().getRegistry().setCurrentState(state);
    // The end of the context ends its session.
    if (state != Lifecycle.State.DESTROYED)
      mController.moveToState(state);
  }

  private void openInTheCar()
  {
    mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(mock(LocationHelper.class));
    when(sdk.getMapsReadiness()).thenReturn(mReadiness);
    final AndroidAutoSession session = new AndroidAutoSession(sdk, mDisplay, mock(SessionInfo.class), false, false);
    mController = new SessionController(session, mContext, new Intent(Intent.ACTION_MAIN));
    // The controller changes the context after the session has taken its screens from the first one.
    ReflectionHelpers.setField(session, "mScreenManager", mContext.getCarService(ScreenManager.class));
    moveTo(Lifecycle.State.CREATED);
    VoltCarPreparation.set(mPreparation);
    moveTo(Lifecycle.State.STARTED);
    shadowOf(Looper.getMainLooper()).idle();
  }

  private Screen top()
  {
    return mContext.getCarService(ScreenManager.class).getTop();
  }

  private Action button()
  {
    return ((MessageTemplate) top().onGetTemplate()).getActions().get(0);
  }

  private void press(int title)
  {
    assertEquals(mContext.getString(title), button().getTitle().toString());
    button().getOnClickDelegate().sendClick(mock(OnDoneCallback.class));
    shadowOf(Looper.getMainLooper()).idle();
  }

  @Test
  public void aLockedPhoneLeavesTheTripToTheCar()
  {
    openInTheCar();
    assertTrue(mDisplay.isCarDisplayUsed());
    assertEquals(PlaceScreen.class, top().getClass());
    // Opened, never started without the driver.
    verify(mRouting, never()).start();
  }

  @Test
  public void aPhoneInUseKeepsTheTripUntilTheDriverStartsItInTheCar()
  {
    mPhoneVisible = true;
    openInTheCar();
    assertFalse(mDisplay.isCarDisplayUsed());
    assertTrue(top() instanceof MapPlaceholderScreen);
    press(app.organicmaps.car.R.string.volt_car_prepared_start);
    assertEquals(PlaceScreen.class, top().getClass());
    verify(mRouting).start();
  }

  @Test
  public void aTripThatStillMissesSomethingIsOnlyShown()
  {
    mPhoneVisible = true;
    when(mPreparation.state()).thenReturn(new VoltCarPreparation.State(0, false, true, false, "Level?"));
    openInTheCar();
    press(R.string.car_continue_in_the_car);
    assertEquals(PlaceScreen.class, top().getClass());
    verify(mRouting, never()).start();
  }

  @Test
  public void guidanceComesBackToTheCarAfterTheCableIsPluggedAgain()
  {
    when(mRouting.isPlanning()).thenReturn(false);
    when(mRouting.isNavigating()).thenReturn(true);
    openInTheCar();
    moveTo(Lifecycle.State.DESTROYED);
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(mDisplay.isDeviceDisplayUsed());
    verify(mRouting, never()).cancel();

    // The phone shows the guidance meanwhile: nobody asked for it there.
    mPhoneVisible = true;
    openInTheCar();
    assertTrue(mDisplay.isCarDisplayUsed());
    assertFalse(top() instanceof MapPlaceholderScreen);
  }

  /// VoltNav shows over the lock screen: visible is not used.
  @Test
  public void aPhoneLockedOnVoltNavLeavesTheMapToTheCar()
  {
    mPhoneVisible = true;
    shadowOf(RuntimeEnvironment.getApplication().getSystemService(KeyguardManager.class)).setKeyguardLocked(true);
    openInTheCar();
    assertTrue(mDisplay.isCarDisplayUsed());
    assertEquals(PlaceScreen.class, top().getClass());
  }

  /// The lost guidance ended on the phone: the next one, started there, is not the car's.
  @Test
  public void aNewGuidanceOfThePhoneIsNotTakenForTheLostOne()
  {
    when(mRouting.isPlanning()).thenReturn(false);
    when(mRouting.isNavigating()).thenReturn(true);
    openInTheCar();
    clearInvocations(mRouting);
    moveTo(Lifecycle.State.DESTROYED);
    shadowOf(Looper.getMainLooper()).idle();
    final ArgumentCaptor<RoutingController.NavigationStateListener> end =
        ArgumentCaptor.forClass(RoutingController.NavigationStateListener.class);
    verify(mRouting).addNavigationStateListener(end.capture());
    end.getValue().onNavigationStateChanged(false);

    mPhoneVisible = true;
    openInTheCar();
    assertTrue(top() instanceof MapPlaceholderScreen);
  }

  /// Chosen on the phone, or started there after the car was left: the driver decides.
  @Test
  public void aGuidanceOfThePhoneStaysThereUntilTheDriverTakesIt()
  {
    openInTheCar();
    when(mRouting.isPlanning()).thenReturn(false);
    when(mRouting.isNavigating()).thenReturn(true);
    mPhoneVisible = true;
    giveTheMapTo(DisplayType.Device);
    moveTo(Lifecycle.State.DESTROYED);
    shadowOf(Looper.getMainLooper()).idle();

    openInTheCar();
    assertEquals(mContext.getString(app.organicmaps.car.R.string.volt_car_guidance_resume),
                 button().getTitle().toString());
  }

  /// The phone keeps the map: its trip is being brought back, then may start, or could not be checked.
  @Test
  public void aTripBeingBroughtBackHasNoStartInTheCarUntilItIsDone()
  {
    when(mPreparation.state()).thenReturn(new VoltCarPreparation.State(0, false, false, false, "Checking"));
    openInTheCar();
    giveTheMapTo(DisplayType.Device);
    assertEquals(mContext.getString(R.string.car_continue_in_the_car), button().getTitle().toString());

    final int shown = redraws();
    when(mPreparation.state()).thenReturn(READY);
    preparationChanged();
    assertEquals(shown + 1, redraws());
    assertEquals(mContext.getString(app.organicmaps.car.R.string.volt_car_prepared_start),
                 button().getTitle().toString());

    // Not verified: the car shows it and lets the driver decide there.
    when(mPreparation.state()).thenReturn(new VoltCarPreparation.State(5, true, false, true, "Not checked"));
    preparationChanged();
    press(R.string.car_continue_in_the_car);
    assertEquals(PlaceScreen.class, top().getClass());
    verify(mRouting, never()).start();
  }

  @Test
  public void theButtonFollowsTheGuidanceOfThePhone()
  {
    mPhoneVisible = true;
    openInTheCar();
    button();
    final int shown = redraws();
    when(mRouting.isPlanning()).thenReturn(false);
    when(mRouting.isNavigating()).thenReturn(true);
    navigationChanged(true);
    assertEquals(shown + 1, redraws());
    assertEquals(mContext.getString(app.organicmaps.car.R.string.volt_car_guidance_resume),
                 button().getTitle().toString());

    when(mRouting.isNavigating()).thenReturn(false);
    navigationChanged(false);
    assertEquals(shown + 2, redraws());
    assertEquals(mContext.getString(R.string.car_continue_in_the_car), button().getTitle().toString());
  }

  @Test
  public void aTripClosedOnThePhoneIsNotShownInTheCarAgain()
  {
    openInTheCar();
    assertEquals(PlaceScreen.class, top().getClass());
    giveTheMapTo(DisplayType.Device);
    assertTrue(top() instanceof MapPlaceholderScreen);

    when(mRouting.isPlanning()).thenReturn(false);
    when(mRouting.isBuilt()).thenReturn(false);
    when(mRouting.getEndPoint()).thenReturn(null);
    giveTheMapTo(DisplayType.Car);
    assertEquals(MapScreen.class, top().getClass());
  }

  @Test
  public void aTripStillPreparedComesBackToTheCar()
  {
    openInTheCar();
    giveTheMapTo(DisplayType.Device);
    giveTheMapTo(DisplayType.Car);
    assertEquals(PlaceScreen.class, top().getClass());
    verify(mRouting, never()).cancel();
  }

  /// The host is told that the guidance is over when its screen ends.
  @Test
  public void aGuidanceEndedOnThePhoneLeavesTheCarToo()
  {
    openInTheCar();
    final Screen guidance = new Screen(mContext) {
      @NonNull
      @Override
      public Template onGetTemplate()
      {
        return new MessageTemplate.Builder("Guidance").build();
      }
    };
    guidance.setMarker(NavigationScreen.MARKER);
    mContext.getCarService(ScreenManager.class).push(guidance);
    // The car's own guidance screen ends by itself, with its message.
    navigationChanged(false);
    assertEquals(guidance, top());

    giveTheMapTo(DisplayType.Device);
    navigationChanged(true);
    assertTrue(guidance.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.CREATED));
    navigationChanged(false);
    assertEquals(Lifecycle.State.DESTROYED, guidance.getLifecycle().getCurrentState());
    assertTrue(top() instanceof MapPlaceholderScreen);
  }

  private void giveTheMapTo(DisplayType display)
  {
    mDisplay.changeDisplay(display);
    shadowOf(Looper.getMainLooper()).idle();
  }

  private void preparationChanged()
  {
    final ArgumentCaptor<Runnable> listeners = ArgumentCaptor.forClass(Runnable.class);
    verify(mPreparation, atLeastOnce()).addListener(listeners.capture());
    listeners.getAllValues().forEach(Runnable::run);
  }

  private void navigationChanged(boolean active)
  {
    final ArgumentCaptor<RoutingController.NavigationStateListener> listeners =
        ArgumentCaptor.forClass(RoutingController.NavigationStateListener.class);
    verify(mRouting, atLeastOnce()).addNavigationStateListener(listeners.capture());
    listeners.getAllValues().forEach(listener -> listener.onNavigationStateChanged(active));
    shadowOf(Looper.getMainLooper()).idle();
  }

  /// The host asks for a new template at each invalidate().
  private int redraws()
  {
    return ((TestAppManager) mContext.getCarService(AppManager.class)).getTemplatesReturned().size();
  }

  @Implements(OrganicMaps.class)
  public static class Sdk
  {
    @Implementation
    protected static void __staticInitializer__()
    {}
  }
}
