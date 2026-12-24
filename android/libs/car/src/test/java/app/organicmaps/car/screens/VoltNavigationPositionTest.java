package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.location.Location;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.navigation.model.Trip;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.RoutingUtils;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.sdk.util.log.Logger;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/// Volt 6.1: without a position, guidance says so instead of leaving the last figures as current ones.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {VoltCarVehicleScreenTest.Sdk.class, VoltPlaceScreenStartTest.Core.class})
public class VoltNavigationPositionTest
{
  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final List<MockedStatic<?>> mStatics = new ArrayList<>();
  private final List<CarText> mTexts = new ArrayList<>();
  private LocationListener mListener;
  private ScreenController mController;

  private <T> MockedStatic<T> fake(Class<T> type)
  {
    final MockedStatic<T> fake = mockStatic(type);
    mStatics.add(fake);
    return fake;
  }

  @Before
  public void startGuidance()
  {
    final RoutingController routing = mock(RoutingController.class);
    when(routing.isNavigating()).thenReturn(true);
    fake(Logger.class);
    fake(ThemeUtils.class);
    final MockedStatic<UiHelpers> helpers = fake(UiHelpers.class);
    helpers.when(() -> UiHelpers.createMapActionStrip(any(), any(), any()))
        .thenReturn(new ActionStrip.Builder().addAction(Action.PAN).build());
    final CarIcon icon =
        new CarIcon.Builder(IconCompat.createWithResource(mContext, android.R.drawable.ic_menu_manage)).build();
    helpers.when(() -> UiHelpers.createSettingsActionForResult(any(), any(), any()))
        .thenReturn(new Action.Builder().setIcon(icon).setOnClickListener(() -> {}).build());
    fake(TtsPlayer.class).when(TtsPlayer::getState).thenReturn(TtsPlayer.State.READY_ON);
    fake(RoutingController.class).when(RoutingController::get).thenReturn(routing);
    fake(RoutingUtils.class)
        .when(() -> RoutingUtils.createTrip(any(), any(), any(), any(), any(), anyInt()))
        .thenAnswer(call -> {
          mTexts.add(call.getArgument(4));
          return new Trip.Builder().setLoading(true).build();
        });
    VoltPlaceScreenStartTest.Core.sInfo = null;
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final LocationHelper location = mock(LocationHelper.class);
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(location);
    final NavigationScreen screen = new NavigationScreen.Builder(mContext, sdk, mock(Renderer.class)).build();
    mController = new ScreenController(screen);
    mController.moveToState(Lifecycle.State.RESUMED);
    final ArgumentCaptor<LocationListener> listener = ArgumentCaptor.forClass(LocationListener.class);
    verify(location).addListener(listener.capture());
    mListener = listener.getValue();
  }

  @After
  public void close()
  {
    mController.moveToState(Lifecycle.State.DESTROYED);
    mStatics.forEach(MockedStatic::close);
  }

  private String lastText()
  {
    final CarText text = mTexts.get(mTexts.size() - 1);
    return text == null ? null : text.toString();
  }

  @Test
  public void aLostPositionIsShownUntilTheNextOne()
  {
    assertEquals(null, lastText());
    final int before = mTexts.size();
    mListener.onLocationUpdateTimeout();
    assertEquals(mContext.getString(R.string.volt_car_position_lost), lastText());
    mListener.onLocationUpdateTimeout();
    assertEquals(before + 1, mTexts.size());
    mListener.onLocationUpdated(new Location("gps"));
    assertEquals(null, lastText());
  }

  @Test
  public void locationTurnedOffOrWithoutProviderIsALostPositionToo()
  {
    mListener.onLocationDisabled();
    assertEquals(mContext.getString(R.string.volt_car_position_lost), lastText());
    mListener.onLocationUpdated(new Location("gps"));
    mListener.onLocationUnavailable();
    assertEquals(mContext.getString(R.string.volt_car_position_lost), lastText());
  }
}
