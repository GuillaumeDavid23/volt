package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.model.Action;
import androidx.car.app.model.Alert;
import androidx.car.app.model.AlertCallback;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverChoice;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import fr.hexoria.volt.ev.charge.ChargeNeed;
import fr.hexoria.volt.ev.charge.ChargeProposal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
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
      return null;
    }

    @Override
    public String button(DriverQuestion question, DriverChoice choice)
    {
      return choice.name();
    }
  }

  private final List<Alert> mAlerts = new ArrayList<>();
  private final List<DriverAnswer> mAnswers = new ArrayList<>();
  private final List<DriverQuestion> mLevels = new ArrayList<>();
  private VoltCarQuestion mQuestion;
  private Alert mVisible;

  @Before
  public void setUp()
  {
    final AppManager host = mock(AppManager.class);
    doAnswer(call -> {
      mVisible = call.getArgument(0);
      return mAlerts.add(mVisible);
    })
        .when(host)
        .showAlert(any());
    doAnswer(call -> mVisible = null).when(host).dismissAlert(anyInt());
    final CarContext context = mock(CarContext.class);
    when(context.getCarService(AppManager.class)).thenReturn(host);
    VoltCarQuestion.setWords(new English());
    mQuestion = new VoltCarQuestion(context, mLevels::add);
    mQuestion.start();
  }

  @After
  public void tearDown()
  {
    mQuestion.stop();
    VoltCarQuestion.setWords(null);
    for (String id : List.of("add-charge", "confirm-level", "charge-there"))
      DriverQuestions.board.withdraw(id);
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
  public void newFiguresNeverLengthenTheAlert()
  {
    charge(ChargeNeed.COMFORT, 8);
    ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS);
    charge(ChargeNeed.COMFORT, 7);
    assertEquals(2, mAlerts.size());
    assertEquals(10_000, mVisible.getDurationMillis());
    ShadowLooper.idleMainLooper(15, TimeUnit.SECONDS);
    charge(ChargeNeed.COMFORT, 6);
    assertEquals(2, mAlerts.size());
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

  @Test
  public void theAlertKeepsTheTwoButtonsTheHostAllows()
  {
    ask(new DriverQuestion.ChargeThere("Abbeville"));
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
