package app.organicmaps.car.screens;

import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.Alert;
import androidx.car.app.model.AlertCallback;
import androidx.car.app.model.CarText;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverChoice;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

/// Volt: the question waiting for the driver ([DriverQuestions], shared with the phone) as an alert over the guidance.
/// The phone's logic decides what to ask and what an answer does. An alert that is closed or times out answers
/// nothing: the question stays on the phone and on the vehicle screen.
public final class VoltCarQuestion
{
  /// The phone's words.
  public interface Words
  {
    @NonNull
    String title(@NonNull DriverQuestion question);

    @Nullable
    String detail(@NonNull DriverQuestion question);

    @NonNull
    String button(@NonNull DriverQuestion question, @NonNull DriverChoice choice);
  }

  private static final int ALERT_ID = 0x7a0f;
  private static final long ALERT_DURATION_MS = 30_000;
  // Limit of the host. The vehicle screen shows every choice.
  private static final int MAX_ALERT_CHOICES = 2;

  @Nullable
  private static volatile Words sWords;

  @NonNull
  private final CarContext mCarContext;
  @NonNull
  private final Consumer<DriverQuestion> mEnterLevel;
  @NonNull
  private final Function0<Unit> mListener = () ->
  {
    refresh();
    return Unit.INSTANCE;
  };
  // The question of the last alert, asked again only if it becomes more urgent.
  @Nullable
  private String mKey;
  private long mEndMs;
  @Nullable
  private String mShownText;
  private boolean mVisible;

  /// @param enterLevel opens the screen where the driver gives the level the question asks for.
  VoltCarQuestion(@NonNull CarContext carContext, @NonNull Consumer<DriverQuestion> enterLevel)
  {
    mCarContext = carContext;
    mEnterLevel = enterLevel;
  }

  public static void setWords(@Nullable Words words)
  {
    sWords = words;
  }

  @Nullable
  static Words words()
  {
    return sWords;
  }

  /// @return the question to show in the car, null without any.
  @Nullable
  static DriverQuestion current()
  {
    return sWords == null ? null : DriverQuestions.board.getCurrent();
  }

  /// What a tap on [choice] does. The host refuses the tap on the move when the choice is not for driving.
  @NonNull
  static OnClickListener onChoice(@NonNull DriverQuestion question, @NonNull DriverChoice choice,
                                  @NonNull Consumer<DriverQuestion> enterLevel, @NonNull Runnable then)
  {
    final DriverAnswer answer = choice.getAnswer();
    final OnClickListener action = () ->
    {
      if (answer == null)
      {
        enterLevel.accept(question);
        return;
      }
      DriverQuestions.board.answer(question.getId(), answer);
      then.run();
    };
    return choice.getWhileDriving() ? action : ParkedOnlyOnClickListener.create(action);
  }

  void start()
  {
    DriverQuestions.board.addListener(mListener);
    refresh();
  }

  void stop()
  {
    DriverQuestions.board.removeListener(mListener);
    close();
  }

  private void refresh()
  {
    final Words words = sWords;
    final DriverQuestion question = current();
    if (words == null || question == null)
    {
      close();
      mKey = null;
      return;
    }
    final long now = SystemClock.elapsedRealtime();
    final String key = question.getId() + question.getRank();
    if (!key.equals(mKey))
    {
      mKey = key;
      mEndMs = now + ALERT_DURATION_MS;
      mShownText = null;
    }
    // New figures keep the time left: they must neither bring back a closed alert nor hold it on the map.
    final String title = words.title(question);
    final String detail = words.detail(question);
    final String text = title + '\n' + detail;
    if (mEndMs <= now || Objects.equals(text, mShownText))
      return;
    mShownText = text;
    show(question, words, title, detail, mEndMs - now);
  }

  private void show(@NonNull DriverQuestion question, @NonNull Words words, @NonNull String title,
                    @Nullable String detail, long durationMs)
  {
    final Alert.Builder alert =
        new Alert.Builder(ALERT_ID, CarText.create(title), durationMs).setCallback(new AlertCallback() {
          @Override
          public void onCancel(int reason)
          {
            mEndMs = 0;
            mVisible = false;
          }

          @Override
          public void onDismiss()
          {}
        });
    if (detail != null)
      alert.setSubtitle(CarText.create(detail));
    final List<DriverChoice> choices = question.getChoices();
    for (DriverChoice choice : choices.subList(0, Math.min(MAX_ALERT_CHOICES, choices.size())))
    {
      alert.addAction(new Action.Builder()
                          .setTitle(words.button(question, choice))
                          .setOnClickListener(onChoice(question, choice, mEnterLevel, () -> {}))
                          .build());
    }
    mCarContext.getCarService(AppManager.class).showAlert(alert.build());
    mVisible = true;
  }

  private void close()
  {
    mShownText = null;
    if (!mVisible)
      return;
    mVisible = false;
    mCarContext.getCarService(AppManager.class).dismissAlert(ALERT_ID);
  }
}
