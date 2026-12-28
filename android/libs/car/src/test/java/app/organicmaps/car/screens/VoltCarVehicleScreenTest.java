package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.car.app.AppManager;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickDelegate;
import androidx.car.app.model.Row;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.testing.ScreenController;
import androidx.car.app.testing.TestCarContext;
import androidx.car.app.versioning.CarAppApiLevels;
import androidx.lifecycle.Lifecycle;
import app.organicmaps.car.R;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.util.log.Logger;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import fr.hexoria.volt.ev.nav.NavTripSummary;
import fr.hexoria.volt.ev.nav.NextStop;
import fr.hexoria.volt.ev.trip.Remaining;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import kotlin.Unit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = VoltCarVehicleScreenTest.Sdk.class)
public class VoltCarVehicleScreenTest
{
  private static final class Phone implements VoltCarVehicle.Source
  {
    VoltCarVehicle.Battery mBattery = new VoltCarVehicle.Battery(62, "Entered 5 min ago", false);
    boolean mGuiding;
    boolean mElectric = true;
    boolean mFuel = true;
    String mSelected = "e208";

    @Override
    public List<VoltCarVehicle.Item> vehicles()
    {
      final List<VoltCarVehicle.Item> items = new ArrayList<>();
      for (String id : List.of("e208", "kona"))
        items.add(new VoltCarVehicle.Item(id, id, id.equals(mSelected)));
      return items;
    }

    @Override
    public boolean select(String id)
    {
      if (mGuiding)
        return false;
      mSelected = id;
      return true;
    }

    @Override
    public boolean hasBattery()
    {
      return mElectric;
    }

    @Override
    public boolean burnsFuel()
    {
      return !mElectric && mFuel;
    }

    @Override
    public VoltCarVehicle.Battery battery()
    {
      return mBattery;
    }

    @Override
    public List<String> fuelLines()
    {
      return List.of("30 l · typed", "4.1 l");
    }

    @Override
    public void enterLevel(int percent)
    {
      mBattery = new VoltCarVehicle.Battery(percent, "Entered just now", false);
    }
  }

  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final Phone mPhone = new Phone();
  private MockedStatic<Logger> mLogger;
  private MockedStatic<UiHelpers> mHelpers;
  private ScreenManager mManager;
  private final List<ScreenController> mStarted = new ArrayList<>();

  @Before
  public void openScreen()
  {
    mLogger = mockStatic(Logger.class);
    mHelpers = mockStatic(UiHelpers.class);
    mHelpers
        .when(
            () -> UiHelpers.createMapController(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
        .thenReturn(new androidx.car.app.navigation.model.MapController.Builder().build());
    mContext.updateHandshakeInfo(new HandshakeInfo("test", CarAppApiLevels.getLatest()));
    mManager = mContext.getCarService(ScreenManager.class);
    final VoltCarVehicleScreen screen =
        new VoltCarVehicleScreen(mContext, mock(OrganicMaps.class), mock(Renderer.class), mPhone);
    start(screen);
    mManager.push(screen);
  }

  @After
  public void close()
  {
    // A screen left started keeps listening to the shared question board in the next test classes.
    for (ScreenController controller : mStarted)
      if (controller.getScreen().getLifecycle().getCurrentState() != Lifecycle.State.DESTROYED)
        controller.moveToState(Lifecycle.State.DESTROYED);
    VoltCarVehicle.set(null);
    VoltCarQuestion.setWords(null);
    DriverQuestions.board.withdraw("confirm-level");
    DriverQuestions.board.withdraw("check-level");
    mHelpers.close();
    mLogger.close();
  }

  @Test
  public void theLevelIsShownWithItsOrigin()
  {
    final Row battery = row(1);
    assertEquals("62\u00A0% · Entered 5 min ago", battery.getTexts().get(0).toString());
    assertEquals(2, rows().getItems().size());
  }

  @Test
  @Config(shadows = {VoltCarVehicleScreenTest.Sdk.class, VoltPlaceScreenStartTest.Core.class})
  public void theNextChargeIsShownDuringGuidance()
  {
    final RoutingController routing = mock(RoutingController.class);
    final NextStop next = new NextStop("Station Alpha", 31.6, null, 23.4, null);
    final NavTripSummary summary = new NavTripSummary(new Remaining(60, 0, 60, 0), 61., 1, true, next, List.of());
    VoltCarTripSource.set(info -> summary);
    try (MockedStatic<RoutingController> controller = mockStatic(RoutingController.class))
    {
      controller.when(RoutingController::get).thenReturn(routing);
      VoltPlaceScreenStartTest.Core.sInfo = mock(RoutingInfo.class);
      assertEquals(2, rows().getItems().size());
      when(routing.isNavigating()).thenReturn(true);
      assertEquals("Station Alpha", row(0).getTexts().get(0).toString());
      assertTrue(row(0).getTexts().get(1).toString().startsWith("32"));
      assertEquals(3, rows().getItems().size());
    }
    finally
    {
      VoltCarTripSource.set(null);
      VoltPlaceScreenStartTest.Core.sInfo = null;
    }
  }

  @Test
  public void aCorrectedLevelReachesThePhoneOnlyOnceSaved()
  {
    tap(1);
    tap(1);
    tap(2);
    tap(2);
    assertEquals("57\u00A0%", row(0).getTexts().get(0).toString());
    assertEquals(Integer.valueOf(62), mPhone.battery().percent());
    tap(0);
    assertEquals(Integer.valueOf(57), mPhone.battery().percent());
    assertEquals("57\u00A0% · Entered just now", row(1).getTexts().get(0).toString());
  }

  @Test
  public void theLevelStaysBetweenZeroAndAHundred()
  {
    tap(1);
    for (int i = 0; i < 8; i++)
      tap(1);
    assertEquals("100\u00A0%", row(0).getTexts().get(0).toString());
  }

  @Test
  public void aMeasuredLevelCannotBeCorrected()
  {
    mPhone.mBattery = new VoltCarVehicle.Battery(48, "OBD2 live", true);
    assertNull(row(1).getOnClickDelegate());
  }

  @Test
  public void aPetrolCarSeesNoBatteryAnywhere()
  {
    VoltCarVehicle.set(mPhone);
    assertEquals(List.of("charging"), energyCategories());
    mPhone.mElectric = false;
    assertEquals(2, rows().getItems().size());
    assertEquals("30 l · typed", row(1).getTexts().get(0).toString());
    assertNull(row(1).getOnClickDelegate());
    assertEquals(List.of("fuel"), energyCategories());
    final BaseMapScreen screen = (BaseMapScreen) mManager.getTop();
    final String title = mContext.getString(R.string.volt_car_vehicle);
    assertEquals(title, VoltCarUi.createBatteryAction(screen, mock(Renderer.class), false).getTitle().toString());
    assertNull(VoltCarUi.createBatteryAction(screen, mock(Renderer.class), true));
  }

  /// « Later » at the first start: the car may be of any kind.
  @Test
  public void withoutAVehicleNothingElectricIsAssumed()
  {
    VoltCarVehicle.set(mPhone);
    mPhone.mSelected = "";
    mPhone.mElectric = false;
    mPhone.mFuel = false;
    assertEquals(1, rows().getItems().size());
    assertEquals(mContext.getString(R.string.volt_car_vehicle_none), row(0).getTexts().get(0).toString());
    assertEquals(List.of("charging", "fuel"), energyCategories());
    final BaseMapScreen screen = (BaseMapScreen) mManager.getTop();
    assertEquals(mContext.getString(R.string.volt_car_vehicle),
                 VoltCarUi.createBatteryAction(screen, mock(Renderer.class), false).getTitle().toString());
    assertNull(VoltCarUi.createBatteryAction(screen, mock(Renderer.class), true));
  }

  private List<String> energyCategories()
  {
    final CategoriesScreen screen = new CategoriesScreen(mContext, mock(OrganicMaps.class), mock(Renderer.class));
    final MapWithContentTemplate template = (MapWithContentTemplate) screen.onGetTemplate();
    final List<String> found = new ArrayList<>();
    for (var item : ((GridTemplate) template.getContentTemplate()).getSingleList().getItems())
    {
      final String title = ((GridItem) item).getTitle().toString();
      if (title.equals(mContext.getString(R.string.volt_car_tile_charging)))
        found.add("charging");
      else if (title.equals(mContext.getString(R.string.category_fuel)))
        found.add("fuel");
    }
    return found;
  }

  /// An icon without a tint keeps its white strokes, which a light host shows on white.
  @Test
  public void everyIconStaysReadableOnALightHost()
  {
    final List<Row> summary = List.of(row(0), row(1));
    tap(1);
    final List<Row> level = List.of(row(0), row(1), row(2));
    for (Row row : Stream.concat(summary.stream(), level.stream()).toList())
    {
      assertEquals(row.toString(), Row.IMAGE_TYPE_ICON, row.getRowImageType());
      assertEquals(CarColor.DEFAULT, Objects.requireNonNull(row.getImage()).getTint());
    }
    final CategoriesScreen categories = new CategoriesScreen(mContext, mock(OrganicMaps.class), mock(Renderer.class));
    final MapWithContentTemplate template = (MapWithContentTemplate) categories.onGetTemplate();
    for (var item : ((GridTemplate) template.getContentTemplate()).getSingleList().getItems())
    {
      // Tiles have their own disc: the host must not repaint them in one color.
      assertEquals(GridItem.IMAGE_TYPE_LARGE, ((GridItem) item).getImageType());
      assertNull(Objects.requireNonNull(((GridItem) item).getImage()).getTint());
    }
  }

  @Test
  public void aWaitingQuestionIsAnsweredWithTheLevelEntered()
  {
    final List<DriverAnswer> answers = new ArrayList<>();
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    DriverQuestions.board.ask(new DriverQuestion.ConfirmLevel(62), answer -> {
      answers.add(answer);
      return Unit.INSTANCE;
    });
    assertEquals("ConfirmLevel", row(0).getTitle().toString());
    tap(0);
    assertFalse(Objects.requireNonNull(row(1).getOnClickDelegate()).isParkedOnly());
    assertTrue(Objects.requireNonNull(row(2).getOnClickDelegate()).isParkedOnly());
    tap(2);
    tap(2);
    tap(0);
    assertEquals(List.of(new DriverAnswer.Level(57)), answers);
    assertEquals(Integer.valueOf(57), mPhone.battery().percent());
    // Back on the question page: nothing left to answer.
    assertEquals(0, rows().getItems().size());
  }

  /// « Correct » in the alert over the guidance: a short list, one tap, allowed on the move.
  @Test
  public void aLevelToCheckIsCorrectedInOneTapFromTheAlert()
  {
    final List<DriverAnswer> answers = askToCheck(54);
    assertTrue(DriverQuestions.alert.timeLeftMs() > 0);
    openCorrections();
    assertTrue(DriverQuestions.board.isOpen("check-level"));
    assertEquals(0, DriverQuestions.alert.timeLeftMs());
    assertEquals(List.of("LESS_10", "LESS_5", "LESS_2", "MORE_2", "MORE_5", "MORE_10"), tileTitles());
    for (GridItem tile : tiles())
      assertFalse(Objects.requireNonNull(tile.getOnClickDelegate()).isParkedOnly());

    tapTile(2);
    assertEquals(List.of(new DriverAnswer.Correct(-2)), answers);
    assertEquals(1, mManager.getStackSize());
  }

  /// Each redraw with another text would count as one more screen for the host.
  @Test
  public void theCorrectionsStayStillThenCloseWithTheirQuestion()
  {
    askToCheck(54);
    openCorrections();
    final AppManager host = mock(AppManager.class);
    mContext.overrideCarService(AppManager.class, host);
    askToCheck(53);
    verify(host, never()).invalidate();
    assertEquals(2, mManager.getStackSize());
    DriverQuestions.board.withdraw("check-level");
    assertEquals(1, mManager.getStackSize());
  }

  @Test
  public void theVehicleScreenOffersTheCorrectionsWithoutAnotherList()
  {
    final List<DriverAnswer> answers = askToCheck(54);
    tap(0);
    assertTrue(DriverQuestions.board.isOpen("check-level"));
    assertEquals(List.of("CheckLevel", "YES", "LESS_5", "LESS_2", "MORE_2", "MORE_5"), titles());
    tap(5);
    assertEquals(List.of(new DriverAnswer.Correct(5)), answers);
    assertEquals(1, mManager.getStackSize());
  }

  /// The battery of the action strip: one tap opens the corrections, a second one corrects, also on the move.
  @Test
  public void theTouchedBatteryIsCorrectedInTwoTaps()
  {
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    askToCheck(61);
    touchBattery();
    assertEquals(List.of("LESS_10", "LESS_5", "LESS_2", "MORE_2", "MORE_5", "MORE_10"), tileTitles());
    for (GridItem tile : tiles())
    {
      assertFalse(Objects.requireNonNull(tile.getOnClickDelegate()).isParkedOnly());
      // Its own colors: the host must not repaint the gauge.
      assertNull(Objects.requireNonNull(tile.getImage()).getTint());
    }
    // Typing a level is for a stopped car.
    assertTrue(Objects.requireNonNull(headerActions().get(0).getOnClickDelegate()).isParkedOnly());
    tapTile(3);
    assertEquals(Integer.valueOf(64), mPhone.battery().percent());
    assertEquals(1, mManager.getStackSize());
    // The driver just said it: not asked again.
    assertNull(VoltCarQuestion.current());
  }

  @Test
  public void anotherLevelIsEnteredThenTheDriverIsBackWhereTheyWere()
  {
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    touchBattery();
    click(headerActions().get(0).getOnClickDelegate());
    tap(1);
    tap(0);
    assertEquals(Integer.valueOf(67), mPhone.battery().percent());
    assertEquals(1, mManager.getStackSize());
  }

  @Test
  public void aMeasuredOrUnknownLevelOpensTheVehicle()
  {
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    for (Integer percent : new Integer[] {48, null})
    {
      mPhone.mBattery = new VoltCarVehicle.Battery(percent, "state", percent != null);
      touchBattery();
      assertEquals(mContext.getString(R.string.volt_car_vehicle), titles().get(0));
      mManager.pop();
    }
  }

  private void touchBattery()
  {
    final BaseMapScreen from = (BaseMapScreen) mManager.getTop();
    final VoltCarVehicleScreen screen = VoltCarVehicleScreen.fromBattery(from, mock(Renderer.class), mPhone);
    start(screen);
    mManager.push(screen);
  }

  private List<DriverAnswer> askToCheck(int percent)
  {
    final List<DriverAnswer> answers = new ArrayList<>();
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    DriverQuestions.board.ask(new DriverQuestion.CheckLevel(percent), answer -> {
      answers.add(answer);
      return Unit.INSTANCE;
    });
    return answers;
  }

  private void openCorrections()
  {
    VoltCarVehicle.set(mPhone);
    VoltCarVehicleScreen.askLevel((BaseMapScreen) mManager.getTop(), mock(Renderer.class),
                                  new DriverQuestion.CheckLevel(54));
    start(mManager.getTop());
  }

  private List<String> titles()
  {
    return rows().getItems().stream().map(item -> ((Row) item).getTitle().toString()).toList();
  }

  @Test
  public void anAnswerOnThePhoneRedrawsTheScreenButNewFiguresWithTheSameTextDoNot()
  {
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    final AppManager host = mock(AppManager.class);
    mContext.overrideCarService(AppManager.class, host);
    ask(62);
    verify(host, times(1)).invalidate();
    rows();
    ask(61);
    verify(host, times(1)).invalidate();
    DriverQuestions.board.answer("confirm-level", DriverAnswer.Yes.INSTANCE);
    verify(host, times(2)).invalidate();
  }

  private static void ask(int percent)
  {
    DriverQuestions.board.ask(new DriverQuestion.ConfirmLevel(percent), answer -> Unit.INSTANCE);
  }

  @Test
  public void aLongDetailKeepsAllItsLines()
  {
    VoltCarQuestion.setWords(new VoltCarQuestionTest.English());
    DriverQuestions.board.ask(DriverQuestion.FuelFilled.INSTANCE, answer -> Unit.INSTANCE);
    assertEquals("Station", row(0).getTexts().get(0).toString());
    assertEquals("Price · Backup", row(0).getTexts().get(1).toString());
    DriverQuestions.board.withdraw("fuel-filled");
  }

  @Test
  public void everyChangeNeedsTheCarToBeParked()
  {
    assertTrue(Objects.requireNonNull(row(0).getOnClickDelegate()).isParkedOnly());
    assertTrue(Objects.requireNonNull(row(1).getOnClickDelegate()).isParkedOnly());
  }

  @Test
  public void theVehicleChangesOnThePhoneTooButNotDuringGuidance()
  {
    tap(0);
    mPhone.mGuiding = true;
    tap(1);
    assertEquals("e208", mPhone.mSelected);
    mPhone.mGuiding = false;
    tap(1);
    assertEquals("kona", mPhone.mSelected);
    assertEquals("kona", row(0).getTexts().get(0).toString());
  }

  private ItemList rows()
  {
    final MapWithContentTemplate template = (MapWithContentTemplate) mManager.getTop().onGetTemplate();
    return Objects.requireNonNull(((ListTemplate) template.getContentTemplate()).getSingleList());
  }

  private Row row(int index)
  {
    return (Row) rows().getItems().get(index);
  }

  private GridTemplate grid()
  {
    return (GridTemplate) ((MapWithContentTemplate) mManager.getTop().onGetTemplate()).getContentTemplate();
  }

  private List<GridItem> tiles()
  {
    return Objects.requireNonNull(grid().getSingleList()).getItems().stream().map(item -> (GridItem) item).toList();
  }

  private List<String> tileTitles()
  {
    return tiles().stream().map(tile -> Objects.requireNonNull(tile.getTitle()).toString()).toList();
  }

  private List<Action> headerActions()
  {
    return Objects.requireNonNull(grid().getHeader()).getEndHeaderActions();
  }

  private void tapTile(int index)
  {
    click(tiles().get(index).getOnClickDelegate());
  }

  private void tap(int index)
  {
    click(row(index).getOnClickDelegate());
  }

  private void click(OnClickDelegate delegate)
  {
    Objects.requireNonNull(delegate).sendClick(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
    // The test context has no running session to start a screen just pushed.
    if (!mManager.getTop().getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
      start(mManager.getTop());
  }

  private void start(Screen screen)
  {
    final ScreenController controller = new ScreenController(screen);
    controller.moveToState(Lifecycle.State.RESUMED);
    mStarted.add(controller);
  }

  @Implements(OrganicMaps.class)
  public static class Sdk
  {
    @Implementation
    protected static void __staticInitializer__()
    {}
  }
}
