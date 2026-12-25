package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.model.Action;
import androidx.car.app.model.Alert;
import androidx.car.app.model.AlertCallback;
import androidx.car.app.model.CarColor;
import androidx.test.core.app.ApplicationProvider;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverChoice;
import fr.hexoria.volt.ev.ask.DriverNotice;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import fr.hexoria.volt.ev.charge.ChargeNeed;
import fr.hexoria.volt.ev.charge.ChargeProposal;
import java.util.ArrayList;
import java.util.List;
import kotlin.Unit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
public class VoltCarQuestionTest
{
  static final class English implements VoltCarQuestion.Words
  {
    @Override
    public String title(DriverQuestion question)
    {
      return question instanceof DriverQuestion.AddCharge charge
        ? "Arrival " + Math.round(charge.getProposal().getArrivalWithoutPercent())
        : question.getClass().getSimpleName();
    }

    @Override
    public String detail(DriverQuestion question)
    {
      return question instanceof DriverQuestion.FuelFilled ? "Station\nPrice\nBackup" : null;
    }

    @Override
    public String button(DriverQuestion question, DriverChoice choice)
    {
      return choice.name();
    }

    @Override
    public String notice(DriverNotice notice)
    {
      return notice.name();
    }
  }

  private final List<Alert> mAlerts = new ArrayList<>();
  private final List<DriverAnswer> mAnswers = new ArrayList<>();
  private final List<DriverQuestion> mLevels = new ArrayList<>();
  private final AppManager mHost = mock(AppManager.class);
  private final CarContext mContext = mock(CarContext.class);
  private VoltCarQuestion mQuestion;
  private Alert mVisible;

  @Before
  public void setUp()
  {
    doAnswer(call -> {
      mVisible = call.getArgument(0);
      return mAlerts.add(mVisible);
    })
        .when(mHost)
        .showAlert(any());
    doAnswer(call -> mVisible = null).when(mHost).dismissAlert(anyInt());
    final Context app = ApplicationProvider.getApplicationContext();
    when(mContext.getResources()).thenReturn(app.getResources());
    when(mContext.getPackageName()).thenReturn(app.getPackageName());
    when(mContext.getCarService(AppManager.class)).thenReturn(mHost);
    VoltCarQuestion.setWords(new English());
    mQuestion = new VoltCarQuestion(mContext, mLevels::add);
    mQuestion.start();
  }

  @After
  public void tearDown()
  {
    mQuestion.stop();
    VoltCarQuestion.setWords(null);
    // Answered, so that the next test asks a new one.
    for (DriverQuestion question; (question = DriverQuestions.board.getCurrent()) != null;)
      DriverQuestions.board.answer(question.getId(), DriverAnswer.No.INSTANCE);
  }

  @Test
  public void anAnswerInTheCarReachesThePhone()
  {
    charge(ChargeNeed.COMFORT, 8);
    assertEquals("Arrival 8", mVisible.getTitle().toString());
    tap(0);
    assertEquals(List.of(DriverAnswer.No.INSTANCE), mAnswers);
    assertNull(DriverQuestions.board.getCurrent());
    assertNull(mVisible);
  }

  @Test
  public void anAnswerOnThePhoneClosesTheAlert()
  {
    charge(ChargeNeed.COMFORT, 8);
    DriverQuestions.board.answer("add-charge", DriverAnswer.No.INSTANCE);
    assertNull(mVisible);
  }

  @Test
  public void aClosedAlertAnswersNothingAndOnlyADangerBringsItBack()
  {
    charge(ChargeNeed.COMFORT, 8);
    mVisible.getCallbackDelegate().sendCancel(AlertCallback.REASON_TIMEOUT, new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
    charge(ChargeNeed.COMFORT, 7);
    assertEquals(1, mAlerts.size());
    assertEquals(List.of(), mAnswers);
    charge(ChargeNeed.BREAKDOWN, -2);
    assertEquals("Arrival -2", mVisible.getTitle().toString());
  }

  @Test
  public void aCarThatConnectsAgainDoesNotRepeatAClosedAlert()
  {
    charge(ChargeNeed.COMFORT, 8);
    mVisible.getCallbackDelegate().sendCancel(AlertCallback.REASON_USER_ACTION, new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
    mQuestion.stop();
    mQuestion = new VoltCarQuestion(mContext, mLevels::add);
    mQuestion.start();
    assertEquals(1, mAlerts.size());
    assertEquals("add-charge", VoltCarQuestion.current().getId());
  }

  @Test
  public void onlyACriticalQuestionHasAWarningSign()
  {
    charge(ChargeNeed.COMFORT, 8);
    assertNull(mVisible.getIcon());
    charge(ChargeNeed.BREAKDOWN, 2);
    assertEquals(CarColor.RED, mVisible.getIcon().getTint());
  }

  @Test
  public void theCarTellsWhatBecomesOfTheStop()
  {
    DriverQuestions.board.tell(DriverNotice.STOP_NOT_ADDED);
    verify(mHost).showToast("STOP_NOT_ADDED", CarToast.LENGTH_LONG);
    mQuestion.stop();
    DriverQuestions.board.tell(DriverNotice.STOP_ADDED);
    verify(mHost, never()).showToast("STOP_ADDED", CarToast.LENGTH_LONG);
  }

  @Test
  public void aLevelIsOnlyEnteredWhenParked()
  {
    ask(new DriverQuestion.ConfirmLevel(62));
    final Action level = mVisible.getActions().get(1);
    assertTrue(level.getOnClickDelegate().isParkedOnly());
    tap(1);
    assertEquals(List.of(new DriverQuestion.ConfirmLevel(62)), mLevels);
    assertEquals(List.of(), mAnswers);
  }

  /// The level screen is open, the question still waits: other alerts may show.
  @Test
  public void anAlertClosedByItsButtonIsNoLongerVisible()
  {
    ask(new DriverQuestion.ConfirmLevel(62));
    assertTrue(mQuestion.isVisible());
    mVisible.getCallbackDelegate().sendDismiss(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
    assertFalse(mQuestion.isVisible());
  }

  @Test
  public void theAlertKeepsTheTwoButtonsTheHostAllows()
  {
    ask(new DriverQuestion.ChargeThere("Chartres"));
    assertEquals(2, mVisible.getActions().size());
  }

  private void tap(int button)
  {
    mVisible.getActions().get(button).getOnClickDelegate().sendClick(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
  }

  private void charge(ChargeNeed need, double arrival)
  {
    ask(new DriverQuestion.AddCharge(new ChargeProposal(need, arrival, false, List.of(), null, 0, null)));
  }

  private void ask(DriverQuestion question)
  {
    DriverQuestions.board.ask(question, answer -> {
      mAnswers.add(answer);
      return Unit.INSTANCE;
    });
  }
}
