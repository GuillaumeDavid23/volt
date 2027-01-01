package app.organicmaps.sdk.sound;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;

import android.app.Application;
import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Pair;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.log.Logger;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.shadows.ShadowTextToSpeech;
import org.robolectric.util.ReflectionHelpers;

/// Volt 6.1: the radio gets its volume back, and a broken engine never changes the driver's choice.
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.
Config(manifest = org.robolectric.annotation.Config.NONE, sdk = 28,
       shadows = {TtsPlayerTest.Core.class, TtsPlayerTest.Settings.class, TtsPlayerTest.Engine.class})
public class TtsPlayerTest
{
  @Implements(value = TtsPlayer.class, isInAndroidSdk = false)
  public static class Core
  {
    static boolean sEnabled;

    @Implementation
    protected static void nativeEnableTurnNotifications(boolean enable)
    {
      sEnabled = enable;
    }

    @Implementation
    protected static boolean nativeAreTurnNotificationsEnabled()
    {
      return sEnabled;
    }

    @Implementation
    protected static void nativeSetTurnNotificationsLocale(String code)
    {}

    @Implementation
    protected static List<Pair<String, String>> nativeGetSupportedLanguages()
    {
      return List.of(new Pair<>("en", "English"));
    }
  }

  @Implements(value = Config.class, isInAndroidSdk = false)
  public static class Settings
  {
    static final Map<String, Object> sValues = new HashMap<>();

    @Implementation
    protected static boolean nativeGetBoolean(String name, boolean defaultValue)
    {
      return (boolean) sValues.getOrDefault(name, defaultValue);
    }

    @Implementation
    protected static void nativeSetBoolean(String name, boolean value)
    {
      sValues.put(name, value);
    }

    @Implementation
    protected static String nativeGetString(String name, String defaultValue)
    {
      return (String) sValues.getOrDefault(name, defaultValue);
    }

    @Implementation
    protected static void nativeSetString(String name, String value)
    {
      sValues.put(name, value);
    }

    @Implementation
    protected static double nativeGetDouble(String name, double defaultValue)
    {
      return defaultValue;
    }
  }

  @Implements(TextToSpeech.class)
  public static class Engine extends ShadowTextToSpeech
  {
    static int sLanguage;

    @Implementation
    @Override
    protected int isLanguageAvailable(Locale language)
    {
      return sLanguage;
    }

    @Implementation
    protected int playSilentUtterance(long duration, int queueMode, String utteranceId)
    {
      new Handler(Looper.getMainLooper()).post(() -> getUtteranceProgressListener().onDone(utteranceId));
      return TextToSpeech.SUCCESS;
    }
  }

  private final Application mContext = RuntimeEnvironment.getApplication();
  private final AudioManager mAudioManager = (AudioManager) mContext.getSystemService(Context.AUDIO_SERVICE);
  private final ShadowAudioManager mAudio = Shadows.shadowOf(mAudioManager);
  private MockedStatic<Logger> mLogger;

  @Before
  public void setUp()
  {
    mLogger = mockStatic(Logger.class);
    Settings.sValues.clear();
    Core.sEnabled = false;
    // The player is a singleton: forget the previous test.
    ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mTts", null);
    ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mTtsEngineObserver", null);
    ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mUnavailable", false);
    ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mInitializing", false);
    Engine.sLanguage = TextToSpeech.LANG_AVAILABLE;
  }

  @After
  public void tearDown()
  {
    ShadowTextToSpeech.reset();
    mLogger.close();
  }

  /// A changed system engine starts the player afresh.
  private ShadowTextToSpeech start(int status)
  {
    TtsPlayer.INSTANCE.initialize(mContext);
    mContext.getContentResolver().notifyChange(android.provider.Settings.Secure.getUriFor("tts_default_synth"), null);
    idle();
    final TextToSpeech engine = ShadowTextToSpeech.getLastTextToSpeechInstance();
    final ShadowTextToSpeech shadow = Shadows.shadowOf(engine);
    shadow.getOnInitListener().onInit(status);
    idle();
    return shadow;
  }

  private static void idle()
  {
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }

  @Test
  public void theAudioFocusIsReleasedAfterAnInstructionWithoutMusic()
  {
    speakThenCheckFocus(false);
  }

  @Test
  public void theAudioFocusIsReleasedAfterAnInstructionOverMusic()
  {
    speakThenCheckFocus(true);
  }

  private void speakThenCheckFocus(boolean music)
  {
    start(TextToSpeech.SUCCESS);
    assertEquals(TtsPlayer.State.READY_ON, TtsPlayer.getState());
    mAudio.setIsMusicActive(music);
    assertTrue(TtsPlayer.INSTANCE.playTurnNotificationsWithSystemVoice(new String[] {"Turn left", "Then right"}));
    assertNotNull(mAudio.getLastAudioFocusRequest());
    assertNull(mAudio.getLastAbandonedAudioFocusRequest());
    idle();
    assertNotNull(mAudio.getLastAbandonedAudioFocusRequest());
  }

  @Test
  public void aFailedEngineKeepsTheDriversChoice()
  {
    start(TextToSpeech.ERROR);
    assertEquals(TtsPlayer.State.UNAVAILABLE, TtsPlayer.getState());
    assertFalse(TtsPlayer.isEnabled());
    assertTrue(Config.TTS.isEnabled());
    start(TextToSpeech.SUCCESS);
    assertEquals(TtsPlayer.State.READY_ON, TtsPlayer.getState());
    assertTrue(TtsPlayer.isEnabled());
  }

  @Test
  public void aMissingLanguageKeepsTheDriversChoiceAndSaysNothing()
  {
    Engine.sLanguage = TextToSpeech.LANG_MISSING_DATA;
    final ShadowTextToSpeech engine = start(TextToSpeech.SUCCESS);
    assertEquals(TtsPlayer.State.NEEDS_LANGUAGE, TtsPlayer.getState());
    assertFalse(TtsPlayer.isEnabled());
    assertTrue(Config.TTS.isEnabled());
    TtsPlayer.INSTANCE.speak("Hello");
    assertEquals(List.of(), engine.getSpokenTextList());
  }

  @Test
  public void aMutedVoiceStaysMutedWithANewEngine()
  {
    start(TextToSpeech.SUCCESS);
    TtsPlayer.setEnabled(false);
    start(TextToSpeech.SUCCESS);
    assertEquals(TtsPlayer.State.READY_OFF, TtsPlayer.getState());
    assertFalse(TtsPlayer.isEnabled());
  }

  @Test
  public void mutingCutsTheSentenceBeingSaid()
  {
    final ShadowTextToSpeech engine = start(TextToSpeech.SUCCESS);
    TtsPlayer.INSTANCE.playTurnNotificationsWithSystemVoice(new String[] {"Turn left"});
    TtsPlayer.setEnabled(false);
    assertTrue(engine.isStopped());
    assertNotNull(mAudio.getLastAbandonedAudioFocusRequest());
  }
}
