package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.model.Action;
import androidx.car.app.model.Alert;
import androidx.car.app.model.AlertCallback;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.core.graphics.drawable.IconCompat;
import app.organicmaps.car.R;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverChoice;
import fr.hexoria.volt.ev.ask.DriverNotice;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import java.util.List;
import java.util.function.Consumer;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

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

    @NonNull
    String notice(@NonNull DriverNotice notice);
  }

  private static final int ALERT_ID = 0x7a0f;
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
  @NonNull
  private final Function1<DriverNotice, Unit> mNoticeListener = this::tell;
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
    DriverQuestions.board.addNoticeListener(mNoticeListener);
    refresh();
  }

  boolean isVisible()
  {
    return mVisible;
  }

  void stop()
  {
    DriverQuestions.board.removeListener(mListener);
    DriverQuestions.board.removeNoticeListener(mNoticeListener);
    close();
  }

  private Unit tell(@NonNull DriverNotice notice)
  {
    final Words words = sWords;
    if (words != null)
      CarToast.makeText(mCarContext, words.notice(notice), CarToast.LENGTH_LONG).show();
    return Unit.INSTANCE;
  }

  private void refresh()
  {
    final Words words = sWords;
    final DriverQuestion question = current();
    if (words == null || question == null)
    {
      close();
      return;
    }
    final String title = words.title(question);
    final String detail = words.detail(question);
    final String text = title + '\n' + detail;
    // One alert per question, whatever the new figures: see QuestionAlert.
    final long timeLeftMs = DriverQuestions.alert.timeLeftMs();
    if (timeLeftMs == 0 || text.equals(mShownText))
      return;
    mShownText = text;
    show(question, words, title, detail, timeLeftMs);
  }

  private void show(@NonNull DriverQuestion question, @NonNull Words words, @NonNull String title,
                    @Nullable String detail, long durationMs)
  {
    final Alert.Builder alert =
        new Alert.Builder(ALERT_ID, CarText.create(title), durationMs).setCallback(new AlertCallback() {
          @Override
          public void onCancel(int reason)
          {
            DriverQuestions.alert.closed(question.getId());
            mVisible = false;
          }

          @Override
          public void onDismiss()
          {
            mVisible = false;
          }
        });
    // A mere advice has no warning sign.
    if (question.getCritical())
      alert.setIcon(new CarIcon.Builder(IconCompat.createWithResource(mCarContext, R.drawable.ic_volt_warning))
                        .setTint(CarColor.RED)
                        .build());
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
