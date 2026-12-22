package app.organicmaps.car.screens.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import androidx.car.app.CarContext;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.media.CarAudioRecord;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import app.organicmaps.sdk.util.log.Logger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSpeechRecognizer;

/// The car microphone and the recognizer are played by the test. Real engines, a locked phone and the music of the
/// car can only be checked on the phone.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = VoltCarVoiceTest.Microphone.class)
public class VoltCarVoiceTest
{
  private final Application mApplication = RuntimeEnvironment.getApplication();
  private final List<String> mHeard = new ArrayList<>();
  private final ShadowAudioManager mAudio =
      shadowOf((AudioManager) mApplication.getSystemService(Context.AUDIO_SERVICE));
  private MockedStatic<Logger> mLogger;
  private VoltCarVoice mVoice;

  @Before
  public void setUp()
  {
    mLogger = mockStatic(Logger.class);
    Microphone.sSoundAfterStop = new CountDownLatch(1);
    ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false);
    shadowOf(mApplication).grantPermissions(Manifest.permission.RECORD_AUDIO);
    final TestCarContext context = TestCarContext.createCarContext(mApplication);
    context.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    mVoice = new VoltCarVoice(context, mHeard::add);
  }

  @After
  public void tearDown()
  {
    mVoice.cancel();
    Microphone.sSoundAfterStop.countDown();
    mLogger.close();
  }

  @Test
  public void theOfflineRecognizerIsUsedOnlyForALanguageItHas()
  {
    assertTrue(VoltCarVoice.speaks(List.of("en-US", "fr-FR"), "fr-FR"));
    assertTrue(VoltCarVoice.speaks(List.of("fr_CA"), "fr-FR"));
    assertFalse(VoltCarVoice.speaks(List.of("en-US", "frr"), "fr-FR"));
    assertFalse(VoltCarVoice.speaks(List.of(), "fr-FR"));
  }

  @Test
  public void aBuildWithoutTheMicrophonePermissionHasNoTest() throws Exception
  {
    final ComponentName engine = new ComponentName("engine", "engine.Service");
    shadowOf(mApplication.getPackageManager()).addServiceIfNotPresent(engine);
    shadowOf(mApplication.getPackageManager())
        .addIntentFilterForService(engine, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
    declare();
    assertFalse(VoltCarVoice.isAvailable(mApplication));
    declare(Manifest.permission.RECORD_AUDIO);
    assertTrue(VoltCarVoice.isAvailable(mApplication));
  }

  private void declare(String... permissions) throws Exception
  {
    final PackageInfo info =
        mApplication.getPackageManager().getPackageInfo(mApplication.getPackageName(), PackageManager.GET_PERMISSIONS);
    info.requestedPermissions = permissions;
    shadowOf(mApplication.getPackageManager()).installPackage(info);
  }

  @Test
  public void theMusicStopsWhileListeningAndResumesWithTheText()
  {
    mVoice.onTap();
    assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE, mAudio.getLastAudioFocusRequest().durationHint);
    assertNull(mAudio.getLastAbandonedAudioFocusRequest());

    final Bundle results = new Bundle();
    results.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(List.of("Abbeville")));
    recognizer().triggerOnResults(results);
    assertEquals(List.of("Abbeville"), mHeard);
    assertMusicResumed();
  }

  @Test
  public void aGuidanceInstructionStopsTheMicrophone()
  {
    mVoice.onTap();
    mAudio.getLastAudioFocusRequest().listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
    assertMusicResumed();
    assertEquals(List.of(), mHeard);
  }

  @Test
  public void anEngineThatRefusesTheSoundGivesTheMusicBack()
  {
    mVoice.onTap();
    recognizer().triggerOnError(SpeechRecognizer.ERROR_AUDIO);
    assertMusicResumed();
  }

  @Test
  public void anEngineThatNeverAnswersGivesTheMusicBack()
  {
    mVoice.onTap();
    ShadowLooper.idleMainLooper(18, TimeUnit.SECONDS);
    assertMusicResumed();
  }

  @Test
  public void leavingTheScreenGivesTheMusicBack()
  {
    mVoice.onTap();
    mVoice.cancel();
    assertMusicResumed();
  }

  @Test
  public void anOfflineEngineThatDoesNotTellItsLanguagesIsReplacedByTheDefaultOne()
  {
    ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true);
    mVoice.onTap();
    assertNull(mAudio.getLastAudioFocusRequest());
    ShadowLooper.idleMainLooper(1100, TimeUnit.MILLISECONDS);
    assertNotNull(mAudio.getLastAudioFocusRequest());
    assertNotNull(recognizer().getLastRecognizerIntent().getParcelableExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE));
  }

  @Test
  public void anotherSoundPlayingLikeACallPreventsListening()
  {
    mAudio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
    mVoice.onTap();
    assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
  }

  private void assertMusicResumed()
  {
    assertNotNull(mAudio.getLastAbandonedAudioFocusRequest());
  }

  private static ShadowSpeechRecognizer recognizer()
  {
    ShadowLooper.idleMainLooper();
    return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
  }

  /// Open but silent until the end of the test.
  @Implements(CarAudioRecord.class)
  public static class Microphone
  {
    static CountDownLatch sSoundAfterStop;

    @Implementation
    protected static CarAudioRecord create(CarContext context)
    {
      return org.mockito.Mockito.mock(CarAudioRecord.class, call -> {
        if (call.getMethod().getName().equals("read"))
          sSoundAfterStop.await();
        return call.getMethod().getReturnType() == int.class ? 0 : null;
      });
    }
  }
}
