package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.location.Location;
import android.os.SystemClock;
import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnScreenResultListener;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.Alert;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.navigation.model.MessageInfo;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.Trip;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestAppManager;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.settings.DrivingOptionsScreen;
import app.organicmaps.car.util.ThemeUtils;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.RoutingUtils;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import fr.hexoria.volt.ev.charge.ChargeNeed;
import fr.hexoria.volt.ev.charge.ChargeProposal;
import fr.hexoria.volt.ev.radar.DangerZone;
import fr.hexoria.volt.ev.radar.SpeedAssistBoard;
import fr.hexoria.volt.ev.radar.SpeedAssistState;
import java.util.ArrayList;
import java.util.List;
import kotlin.Unit;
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
  private NavigationScreen mScreen;
  private OnScreenResultListener mSettingsResult;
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
    helpers.when(() -> UiHelpers.createSettingsActionForResult(any(), any(), any())).thenAnswer(call -> {
      mSettingsResult = call.getArgument(2);
      return new Action.Builder().setIcon(icon).setOnClickListener(() -> {}).build();
    });
    fake(TtsPlayer.class).when(TtsPlayer::getState).thenReturn(TtsPlayer.State.READY_ON);
    fake(RoutingController.class).when(RoutingController::get).thenReturn(routing);
    fake(RoutingUtils.class)
        .when(() -> RoutingUtils.createTrip(any(), any(), any(), any(), any(), any(), anyInt()))
        .thenAnswer(call -> {
          mTexts.add(call.getArgument(4));
          return new Trip.Builder().setLoading(true).build();
        });
    VoltPlaceScreenStartTest.Core.sInfo = null;
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    final LocationHelper location = mock(LocationHelper.class);
    final OrganicMaps sdk = mock(OrganicMaps.class);
    when(sdk.getLocationHelper()).thenReturn(location);
    mScreen = new NavigationScreen.Builder(mContext, sdk, mock(Renderer.class)).build();
    mController = new ScreenController(mScreen);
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

  /// Nothing is being computed: a spinner for a minute would look stuck.
  @Test
  public void aCarParkIsSaidInsteadOfASpinner()
  {
    VoltPlaceScreenStartTest.Core.sInfo = mock(RoutingInfo.class);
    try
    {
      mListener.onLocationUpdated(new Location("gps"));
      assertTrue(navigationInfo() instanceof androidx.car.app.navigation.model.RoutingInfo);
      VoltPlaceScreenStartTest.Core.sInCarPark = true;
      final MessageInfo message = (MessageInfo) navigationInfo();
      assertEquals(mContext.getString(R.string.volt_car_in_car_park), message.getTitle().toString());
    }
    finally
    {
      VoltPlaceScreenStartTest.Core.sInCarPark = false;
      VoltPlaceScreenStartTest.Core.sInfo = null;
    }
  }

  private NavigationTemplate.NavigationInfo navigationInfo()
  {
    return ((NavigationTemplate) mScreen.onGetTemplate()).getNavigationInfo();
  }

  @Test
  public void changedOptionsSayWhenTheyApply()
  {
    mScreen.onGetTemplate();
    mSettingsResult.onScreenResult(null);
    final TestAppManager host = (TestAppManager) mContext.getCarService(AppManager.class);
    assertEquals(List.of(), host.getToastsShown());
    mSettingsResult.onScreenResult(DrivingOptionsScreen.DRIVING_OPTIONS_RESULT_CHANGED);
    assertEquals(List.of(mContext.getString(R.string.volt_car_options_next_route)), host.getToastsShown());
  }

  /// The host shows one alert at a time: a danger zone waits for the end of a battery question.
  @Test
  public void aDangerZoneDoesNotReplaceAQuestion()
  {
    final AppManager host = mock(AppManager.class);
    mContext.overrideCarService(AppManager.class, host);
    final ArgumentCaptor<Alert> alerts = ArgumentCaptor.forClass(Alert.class);
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    try
    {
      DriverQuestions.board.ask(
          new DriverQuestion.AddCharge(new ChargeProposal(ChargeNeed.BREAKDOWN, -2, false, List.of(), null, 0, null)),
          answer -> Unit.INSTANCE);
      SpeedAssistBoard.publish(new SpeedAssistState(new DangerZone(0, 4000), 3000.0, false, List.of()),
                               SystemClock.elapsedRealtime());
      mListener.onLocationUpdated(new Location("gps"));
      verify(host, times(1)).showAlert(any());
      DriverQuestions.board.answer("add-charge", DriverAnswer.No.INSTANCE);
      mListener.onLocationUpdated(new Location("gps"));
      verify(host, times(2)).showAlert(alerts.capture());
      assertEquals(mContext.getString(R.string.volt_car_danger_zone), alerts.getValue().getTitle().toString());
    }
    finally
    {
      SpeedAssistBoard.clear();
      VoltCarQuestion.setWords(null);
    }
  }
}
