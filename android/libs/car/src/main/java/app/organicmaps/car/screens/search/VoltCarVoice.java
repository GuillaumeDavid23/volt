package app.organicmaps.car.screens.search;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.media.CarAudioRecord;
import androidx.core.content.ContextCompat;
import app.organicmaps.car.R;
import app.organicmaps.sdk.util.Language;
import app.organicmaps.sdk.util.concurrency.UiThread;
import app.organicmaps.sdk.util.log.Logger;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/// Volt, temporary diagnostic of the Help screen, never in the search itself: a dictation that does not depend on the
/// one of Android Auto, to tell a host that sends no text from a car microphone that does not work. It records the car
/// microphone (CarAudioRecord) after a tap and gives the sound to the phone's speech recognizer: the offline one when
/// it knows the driver's language, else the phone's default one. Nothing is recorded to a file.
/// Main thread, except the capture loop.
public final class VoltCarVoice
{
  private static final String TAG = VoltCarVoice.class.getSimpleName();
  private static final long MAX_LISTENING_MS = 12_000;
  // After the end of the speech: time left to the recognizer for its final text.
  private static final long MAX_FINAL_TEXT_MS = 5_000;

  @NonNull
  private final CarContext mCarContext;
  @NonNull
  private final Consumer<String> mOnText;
  @NonNull
  private final Handler mHandler = new Handler(Looper.getMainLooper());
  @Nullable
  private Attempt mAttempt;

  public VoltCarVoice(@NonNull CarContext carContext, @NonNull Consumer<String> onText)
  {
    mCarContext = carContext;
    mOnText = onText;
  }

  /// Only in builds that declare the microphone permission (debug), on phones that can recognize a given sound.
  public static boolean isAvailable(@NonNull Context context)
  {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && declaresMicrophone(context)
 && SpeechRecognizer.isRecognitionAvailable(context);
  }

  private static boolean declaresMicrophone(@NonNull Context context)
  {
    try
    {
      final String[] permissions = context.getPackageManager()
                                       .getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS)
                                       .requestedPermissions;
      return permissions != null && List.of(permissions).contains(Manifest.permission.RECORD_AUDIO);
    }
    catch (PackageManager.NameNotFoundException e)
    {
      return false;
    }
  }

  /// The car must be parked: the permission is asked on the phone screen.
  public void onTap()
  {
    if (hasPermission())
      start();
    else
      requestPermission();
  }

  /// Stops listening without any search.
  public void cancel()
  {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mAttempt != null)
      mAttempt.finish();
  }

  private boolean hasPermission()
  {
    return ContextCompat.checkSelfPermission(mCarContext, Manifest.permission.RECORD_AUDIO)
 == PackageManager.PERMISSION_GRANTED;
  }

  private void requestPermission()
  {
    toast(R.string.volt_car_voice_permission);
    mCarContext.requestPermissions(List.of(Manifest.permission.RECORD_AUDIO), (granted, rejected) -> {
      VoltCarSearchDiagnostics.TRACE.voice("permission " + (granted.isEmpty() ? "refused" : "granted"));
    });
  }

  private void start()
  {
    if (mAttempt != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
      return;
    mAttempt = new Attempt();
    mAttempt.chooseRecognizer();
  }

  private void toast(@StringRes int text)
  {
    CarToast.makeText(mCarContext, text, CarToast.LENGTH_LONG).show();
  }

  /// Whether one of the offline [languages] understands [wanted] ("fr-FR" is understood by "fr-CA").
  @VisibleForTesting
  static boolean speaks(@NonNull List<String> languages, @NonNull String wanted)
  {
    final String primary = primaryLanguage(wanted);
    for (String language : languages)
    {
      if (primaryLanguage(language).equals(primary))
        return true;
    }
    return false;
  }

  @NonNull
  private static String primaryLanguage(@NonNull String tag)
  {
    return tag.replace('_', '-').split("-", 2)[0].toLowerCase(java.util.Locale.ROOT);
  }

  /// One tap on the microphone: from the choice of the recognizer to its text, an error or a cancellation.
  @RequiresApi(Build.VERSION_CODES.TIRAMISU)
  private final class Attempt implements RecognitionListener
  {
    private final String mLanguage = Language.getDefaultLocale();
    private final AudioManager mAudioManager = (AudioManager) mCarContext.getSystemService(Context.AUDIO_SERVICE);
    private final Runnable mStopListening = this::stopListening;
    private final Runnable mGiveUp = () -> fail("no final text", R.string.volt_car_voice_not_understood);
    @Nullable
    private SpeechRecognizer mRecognizer;
    @Nullable
    private AudioFocusRequest mFocus;
    @Nullable
    private ParcelFileDescriptor mSound;
    @Nullable
    private volatile CarAudioRecord mMicrophone;
    private volatile boolean mCapturing;
    private boolean mFinished;

    void chooseRecognizer()
    {
      if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(mCarContext))
      {
        listen(false);
        return;
      }
      final SpeechRecognizer offline = SpeechRecognizer.createOnDeviceSpeechRecognizer(mCarContext);
      mRecognizer = offline;
      // The check may never answer.
      final Runnable noAnswer = () -> useOffline(false);
      mHandler.postDelayed(noAnswer, 1_000);
      offline.checkRecognitionSupport(intent(), mCarContext.getMainExecutor(), new RecognitionSupportCallback() {
        @Override
        public void onSupportResult(@NonNull RecognitionSupport support)
        {
          mHandler.removeCallbacks(noAnswer);
          useOffline(speaks(support.getInstalledOnDeviceLanguages(), mLanguage));
        }

        @Override
        public void onError(int error)
        {
          mHandler.removeCallbacks(noAnswer);
          useOffline(false);
        }
      });
    }

    private void useOffline(boolean offline)
    {
      // Already listening after a late answer, or cancelled.
      if (mFinished || mSound != null)
        return;
      if (!offline && mRecognizer != null)
      {
        mRecognizer.destroy();
        mRecognizer = null;
      }
      listen(offline);
    }

    @NonNull
    private Intent intent()
    {
      return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE, mLanguage);
    }

    private void listen(boolean offline)
    {
      VoltCarSearchDiagnostics.TRACE.voice("start, offline " + offline + ", " + mLanguage + ", engines " + engines()
                                           + ", phone locked " + isPhoneLocked());
      // The driver's music must stop, or it would be recorded.
      final AudioFocusRequest focus =
          new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
              .setAudioAttributes(new AudioAttributes.Builder()
                                      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                      .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                                      .build())
              .setOnAudioFocusChangeListener(
                  // Any other sound wins, even one that would only lower ours: a guidance instruction or a call.
                  change
                  -> {
                    if (change < 0)
                      fail("interrupted by another sound", R.string.volt_car_voice_not_understood);
                  },
                  mHandler)
              .build();
      if (mAudioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
      {
        fail("no audio focus", R.string.volt_car_voice_no_microphone);
        return;
      }
      mFocus = focus;

      try
      {
        final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        mSound = pipe[0];
        mCapturing = true;
        new Thread(() -> capture(new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])), "VoltCarVoice").start();
        if (mRecognizer == null)
          mRecognizer = SpeechRecognizer.createSpeechRecognizer(mCarContext);
        mRecognizer.setRecognitionListener(this);
        mRecognizer.startListening(
            intent()
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, mSound)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1));
      }
      catch (IOException | RuntimeException e)
      {
        Logger.w(TAG, "Cannot start the recognizer", e);
        fail("start failed, " + e.getClass().getSimpleName(), R.string.volt_car_voice_no_microphone);
        return;
      }
      mHandler.postDelayed(mStopListening, MAX_LISTENING_MS);
    }

    /// The speech engines of the phone, the default one is not public.
    @NonNull
    private String engines()
    {
      return mCarContext.getPackageManager()
          .queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0)
          .stream()
          .map(service -> service.serviceInfo.packageName)
          .collect(Collectors.joining(" "));
    }

    private boolean isPhoneLocked()
    {
      return ((KeyguardManager) mCarContext.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked();
    }

    /// Capture thread: car microphone to recognizer, until the end of the speech or the driver closes the microphone.
    @SuppressLint("MissingPermission") // The microphone button only starts with the permission.
    private void capture(@NonNull OutputStream sound)
    {
      long bytes = 0;
      boolean closedByDriver = false;
      String error = null;
      CarAudioRecord microphone = null;
      try (sound)
      {
        microphone = CarAudioRecord.create(mCarContext);
        mMicrophone = microphone;
        microphone.startRecording();
        final byte[] buffer = new byte[CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE];
        while (mCapturing)
        {
          final int count = microphone.read(buffer, 0, buffer.length);
          if (count < 0)
          {
            closedByDriver = mCapturing;
            break;
          }
          sound.write(buffer, 0, count);
          bytes += count;
        }
      }
      catch (IOException e)
      {
        // The recognizer closed its side: it has heard enough.
        Logger.d(TAG, "Sound pipe closed");
      }
      catch (RuntimeException e)
      {
        // The host refused the microphone or is gone.
        Logger.w(TAG, "Car microphone failed", e);
        error = e.getClass().getSimpleName();
      }
      finally
      {
        stopQuietly(microphone);
      }
      final long total = bytes;
      final boolean driver = closedByDriver;
      final String failure = error;
      UiThread.run(() -> onCaptureEnded(total, driver, failure));
    }

    private void stopQuietly(@Nullable CarAudioRecord microphone)
    {
      if (microphone == null)
        return;
      try
      {
        microphone.stopRecording();
      }
      catch (RuntimeException e)
      {
        Logger.w(TAG, "Cannot stop the car microphone", e);
      }
    }

    private void onCaptureEnded(long bytes, boolean closedByDriver, @Nullable String error)
    {
      VoltCarSearchDiagnostics.TRACE.voice("captured " + bytes + " bytes, closed by the driver " + closedByDriver);
      if (mFinished)
        return;
      if (error != null || bytes == 0)
        fail("microphone, " + error, R.string.volt_car_voice_no_microphone);
      else if (closedByDriver)
        finish();
    }

    /// The capture loop stops by itself at the next sound; a host that sends none any more would leave it waiting with
    /// the microphone open.
    private void stopCapture()
    {
      mCapturing = false;
      mHandler.postDelayed(() -> stopQuietly(mMicrophone), 500);
    }

    private void stopListening()
    {
      // The end of the sound is the recognizer's signal: Google's fails on stopListening() with a given sound.
      stopCapture();
      mHandler.removeCallbacks(mStopListening);
      mHandler.removeCallbacks(mGiveUp);
      mHandler.postDelayed(mGiveUp, MAX_FINAL_TEXT_MS);
    }

    private void fail(@NonNull String reason, @StringRes int message)
    {
      if (mFinished)
        return;
      VoltCarSearchDiagnostics.TRACE.voice("failed, " + reason);
      finish();
      toast(message);
    }

    void finish()
    {
      if (mFinished)
        return;
      mFinished = true;
      stopCapture();
      mAttempt = null;
      mHandler.removeCallbacks(mStopListening);
      mHandler.removeCallbacks(mGiveUp);
      if (mRecognizer != null)
        mRecognizer.destroy();
      if (mFocus != null)
        mAudioManager.abandonAudioFocusRequest(mFocus);
      try
      {
        // Also unblocks the capture thread if the recognizer no longer reads.
        if (mSound != null)
          mSound.close();
      }
      catch (IOException e)
      {
        Logger.w(TAG, "Cannot close the sound pipe", e);
      }
    }

    @Override
    public void onResults(@NonNull Bundle results)
    {
      if (mFinished)
        return;
      final List<String> texts = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
      final String text = texts == null || texts.isEmpty() ? "" : texts.get(0).trim();
      if (text.isEmpty())
      {
        fail("empty text", R.string.volt_car_voice_not_understood);
        return;
      }
      finish();
      mOnText.accept(text);
    }

    @Override
    public void onError(int error)
    {
      fail("recognizer error " + error,
           switch (error) {
        case SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
          R.string.volt_car_voice_not_understood;
        case SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
          R.string.volt_car_voice_network;
        default -> R.string.volt_car_voice_unavailable;
           });
    }

    @Override
    public void onEndOfSpeech()
    {
      if (!mFinished)
        stopListening();
    }

    @Override
    public void onReadyForSpeech(Bundle params)
    {}

    @Override
    public void onBeginningOfSpeech()
    {}

    @Override
    public void onRmsChanged(float rmsdB)
    {}

    @Override
    public void onBufferReceived(byte[] buffer)
    {}

    @Override
    public void onPartialResults(Bundle partialResults)
    {}

    @Override
    public void onEvent(int eventType, Bundle params)
    {}
  }
}
