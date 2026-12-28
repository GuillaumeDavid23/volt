package app.organicmaps.car.screens;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.util.LevelTile;
import app.organicmaps.car.util.UiHelpers;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.routing.RoutingController;
import fr.hexoria.volt.ev.VoltVehicle;
import fr.hexoria.volt.ev.ask.DriverAnswer;
import fr.hexoria.volt.ev.ask.DriverChoice;
import fr.hexoria.volt.ev.ask.DriverQuestion;
import fr.hexoria.volt.ev.ask.DriverQuestions;
import fr.hexoria.volt.ev.nav.NavDisplay;
import fr.hexoria.volt.ev.nav.NextStop;
import java.util.List;
import java.util.Objects;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

/// Volt: the vehicle used for the trip and its battery level, with where the level comes from. Reading is always
/// possible; every change needs the car to be parked (the host refuses the tap otherwise).
public final class VoltCarVehicleScreen extends BaseMapScreen
{
  private enum Page
  {
    SUMMARY,
    QUESTION,
    VEHICLES,
    CORRECTIONS,
    QUICK,
    LEVEL
  }

  private static final int DEFAULT_LEVEL = 50;
  // The exact level is entered on the phone.
  private static final int STEP = 5;
  private static final long NEXT_CHARGE_REFRESH_MS = 30_000;

  @NonNull
  private final VoltCarVehicle.Source mSource;
  @NonNull
  private final Page mPage;
  private int mLevel;
  @NonNull
  private final Function0<Unit> mQuestionListener = this::onQuestionChanged;
  @Nullable
  private String mShownQuestion;
  @NonNull
  private final Handler mHandler = new Handler(Looper.getMainLooper());
  @NonNull
  private final Runnable mRefresh = this::invalidate;
  private boolean mShowsNextCharge;
  // The question the entered level answers.
  @Nullable
  private final DriverQuestion mAsked;

  public VoltCarVehicleScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                              @NonNull Renderer surfaceRenderer, @NonNull VoltCarVehicle.Source source)
  {
    this(carContext, organicMapsContext, surfaceRenderer, source, Page.SUMMARY, null);
  }

  private VoltCarVehicleScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                               @NonNull Renderer surfaceRenderer, @NonNull VoltCarVehicle.Source source,
                               @NonNull Page page, @Nullable DriverQuestion asked)
  {
    super(carContext, organicMapsContext, surfaceRenderer);
    mSource = source;
    mPage = page;
    mAsked = asked;
    final Integer known = source.battery().percent();
    mLevel = known == null ? DEFAULT_LEVEL : known;
  }

  /// The question can change or be answered on the phone. Its figures move all the time: only a new text redraws.
  private Unit onQuestionChanged()
  {
    // Its text stays the one that was tapped: the list closes with its question, for any reason.
    if (mPage == Page.CORRECTIONS)
    {
      if (!(VoltCarQuestion.current() instanceof DriverQuestion.CheckLevel))
        finish();
      return Unit.INSTANCE;
    }
    if (!Objects.equals(questionText(), mShownQuestion))
      invalidate();
    return Unit.INSTANCE;
  }

  @Nullable
  private static String questionText()
  {
    final DriverQuestion question = VoltCarQuestion.current();
    final VoltCarQuestion.Words words = VoltCarQuestion.words();
    return question == null || words == null ? null : words.title(question) + '\n' + words.detail(question);
  }

  @Override
  public void onStart(@NonNull LifecycleOwner owner)
  {
    super.onStart(owner);
    DriverQuestions.board.addListener(mQuestionListener);
    onQuestionChanged();
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    DriverQuestions.board.removeListener(mQuestionListener);
    mHandler.removeCallbacks(mRefresh);
    super.onStop(owner);
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    mShownQuestion = questionText();
    if (mPage == Page.QUICK || mPage == Page.CORRECTIONS)
      return onMap(new GridTemplate.Builder().setHeader(levelsHeader()).setSingleList(createLevels()).build());
    final ListTemplate.Builder list = new ListTemplate.Builder();
    switch (mPage)
    {
    case SUMMARY -> list.setHeader(header(summaryTitle())).setSingleList(createSummary());
    case QUESTION -> list.setHeader(header(summaryTitle())).setSingleList(createQuestion());
    case VEHICLES -> list.setHeader(header(R.string.volt_car_vehicle_choose)).setSingleList(createVehicles());
    default -> list.setHeader(header(R.string.volt_car_battery_correct)).setSingleList(createLevel());
    }
    return onMap(list.build());
  }

  @NonNull
  private Template onMap(@NonNull Template content)
  {
    return new MapWithContentTemplate.Builder()
        .setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()))
        .setContentTemplate(content)
        .build();
  }

  @StringRes
  private int summaryTitle()
  {
    return mSource.hasBattery() ? R.string.volt_car_vehicle_title : R.string.volt_car_vehicle;
  }

  @NonNull
  private Header header(@StringRes int title)
  {
    return header(getCarContext().getString(title));
  }

  @NonNull
  private static Header header(@NonNull String title)
  {
    return new Header.Builder().setStartHeaderAction(Action.BACK).setTitle(title).build();
  }

  @NonNull
  private ItemList createSummary()
  {
    final ItemList.Builder rows = new ItemList.Builder();
    final DriverQuestion question = VoltCarQuestion.current();
    if (question != null)
      rows.addItem(questionRow(question).setBrowsable(true).setOnClickListener(() -> openQuestion(question)).build());
    addNextCharge(rows);
    final List<VoltCarVehicle.Item> vehicles = mSource.vehicles();
    final Row.Builder vehicle =
        icon(R.drawable.ic_volt_car_vehicle).setTitle(getCarContext().getString(R.string.volt_car_vehicle));
    String name = getCarContext().getString(R.string.volt_car_vehicle_none);
    for (VoltCarVehicle.Item item : vehicles)
    {
      if (item.selected())
        name = item.name();
    }
    vehicle.addText(name);
    if (vehicles.size() > 1)
      vehicle.setBrowsable(true).setOnClickListener(whenParked(() -> open(Page.VEHICLES, null)));
    rows.addItem(vehicle.build());
    // Entered on the phone, like the prices.
    final List<String> fuelLines = mSource.burnsFuel() ? mSource.fuelLines() : List.of();
    if (!fuelLines.isEmpty())
    {
      final Row.Builder fuel =
          icon(R.drawable.ic_volt_car_fuel).setTitle(getCarContext().getString(R.string.volt_car_fuel));
      fuelLines.forEach(fuel::addText);
      rows.addItem(fuel.build());
    }
    if (!mSource.hasBattery())
      return rows.build();

    final VoltCarVehicle.Battery battery = mSource.battery();
    final Row.Builder level =
        icon(R.drawable.ic_volt_car_battery).setTitle(getCarContext().getString(R.string.volt_car_battery));
    level.addText(battery.percent() == null ? battery.stateText()
                                            : percent(battery.percent()) + " · " + battery.stateText());
    // « 100 % · to confirm » already says why there is no range.
    if (battery.percent() == null || VoltVehicle.shown().getRangeKm() != null)
      level.addText(VoltCarUi.rangeText(getCarContext()));
    if (!battery.measured())
      level.setBrowsable(true).setOnClickListener(whenParked(() -> open(Page.LEVEL, null)));
    return rows.addItem(level.build()).build();
  }

  /// Its distance goes down while the screen is open.
  private void addNextCharge(@NonNull ItemList.Builder rows)
  {
    mHandler.removeCallbacks(mRefresh);
    final NextStop next = VoltCarTripSource.nextStop();
    if (next == null && !mShowsNextCharge)
      return;
    // The row stays after the last charge: the host counts a list with other rows as one more screen.
    mShowsNextCharge = true;
    if (next == null)
    {
      rows.addItem(icon(R.drawable.ic_volt_car_route)
                       .setTitle(getCarContext().getString(R.string.volt_car_next_charge))
                       .addText(getCarContext().getString(R.string.volt_car_next_charge_none))
                       .build());
      return;
    }
    final VoltCarTrip.StepLabels labels = new VoltCarTrip.StepLabels(getCarContext());
    final Row.Builder row = icon(R.drawable.ic_volt_car_route)
                                .setTitle(getCarContext().getString(R.string.volt_car_next_charge))
                                .addText(next.getName() == null ? labels.getUnnamed() : next.getName());
    final String detail = NavDisplay.stepDetail(next, labels, false);
    if (detail != null)
      row.addText(detail);
    rows.addItem(row.build());
    mHandler.postDelayed(mRefresh, NEXT_CHARGE_REFRESH_MS);
  }

  @NonNull
  private Row.Builder questionRow(@NonNull DriverQuestion question)
  {
    final VoltCarQuestion.Words words = Objects.requireNonNull(VoltCarQuestion.words());
    // As the alert: only a real risk has the warning sign.
    final Row.Builder row = question.getCritical() ? VoltCarIcons.setIcon(new Row.Builder(), getCarContext(),
                                                                          R.drawable.ic_volt_warning, CarColor.RED)
                                                   : icon(R.drawable.ic_volt_car_help);
    row.setTitle(words.title(question));
    final String detail = words.detail(question);
    if (detail == null)
      return row;
    // A row takes two texts, and a longer one may be cut: the station first, then all its remarks.
    final String[] lines = detail.split("\n", 2);
    row.addText(lines[0]);
    if (lines.length > 1)
      row.addText(lines[1].replace("\n", " · "));
    return row;
  }

  /// The question may be answered on the phone while this page is open.
  @NonNull
  private ItemList createQuestion()
  {
    final ItemList.Builder rows = new ItemList.Builder();
    final DriverQuestion question = VoltCarQuestion.current();
    if (question == null)
      return rows.setNoItemsMessage(getCarContext().getString(R.string.volt_car_question_answered)).build();
    rows.addItem(questionRow(question).build());
    final VoltCarQuestion.Words words = Objects.requireNonNull(VoltCarQuestion.words());
    for (DriverChoice choice : question.getChoices())
    {
      // Its corrections at once: one more list could be the host's fifth screen.
      if (choice == DriverChoice.CORRECT && question instanceof DriverQuestion.CheckLevel level)
        level.getCorrections().forEach(correction -> rows.addItem(choiceRow(words, question, correction)));
      else
        rows.addItem(choiceRow(words, question, choice));
    }
    return rows.build();
  }

  @NonNull
  private Row choiceRow(@NonNull VoltCarQuestion.Words words, @NonNull DriverQuestion question,
                        @NonNull DriverChoice choice)
  {
    return new Row.Builder()
        .setTitle(words.button(question, choice))
        .setOnClickListener(onChoice(question, choice))
        .build();
  }

  @NonNull
  private String correctionsTitle()
  {
    final VoltCarQuestion.Words words = VoltCarQuestion.words();
    return words == null || mAsked == null ? getCarContext().getString(R.string.volt_car_battery_correct)
                                           : words.title(mAsked);
  }

  /// The level touched by the driver has its other corrections in the header, as icons: only the levels are tiles.
  @NonNull
  private Header levelsHeader()
  {
    if (mPage == Page.CORRECTIONS)
      return header(correctionsTitle());
    return new Header.Builder()
        .setStartHeaderAction(Action.BACK)
        .setTitle(getCarContext().getString(R.string.volt_car_battery_now, mLevel))
        .addEndHeaderAction(headerAction(R.drawable.ic_volt_car_battery_typed, whenParked(this::openOtherLevel)))
        .addEndHeaderAction(headerAction(R.drawable.ic_volt_car_vehicle, this::openSummary))
        .build();
  }

  @NonNull
  private Action headerAction(@DrawableRes int icon, @NonNull OnClickListener action)
  {
    return new Action.Builder()
        .setIcon(VoltCarIcons.tinted(getCarContext(), icon, CarColor.DEFAULT))
        .setOnClickListener(action)
        .build();
  }

  /// One tap each, nothing to type: allowed on the move. The level is the one that was touched or asked about while
  /// the tiles are open.
  @NonNull
  private ItemList createLevels()
  {
    final ItemList.Builder tiles = new ItemList.Builder();
    final VoltCarQuestion.Words words = VoltCarQuestion.words();
    if (words == null)
      return tiles.build();
    final boolean asked = mPage == Page.CORRECTIONS;
    final DriverQuestion.CheckLevel level =
        asked && mAsked instanceof DriverQuestion.CheckLevel check ? check : new DriverQuestion.CheckLevel(mLevel);
    for (DriverChoice correction : level.getCorrections())
    {
      final int corrected = (int) Math.round(level.levelOf(Objects.requireNonNull(correction.getAnswer())));
      tiles.addItem(new GridItem.Builder()
                        .setTitle(words.button(level, correction))
                        .setImage(LevelTile.of(corrected), GridItem.IMAGE_TYPE_LARGE)
                        .setOnClickListener(asked ? onChoice(level, correction) : () -> enter(corrected))
                        .build());
    }
    return tiles.build();
  }

  @NonNull
  private OnClickListener onChoice(@NonNull DriverQuestion question, @NonNull DriverChoice choice)
  {
    return VoltCarQuestion.onChoice(question, choice, asked -> open(Page.LEVEL, asked), this::finish);
  }

  /// Back at the guidance once saved, not at the list for the older level.
  private void openOtherLevel()
  {
    open(Page.LEVEL, null);
    finish();
  }

  /// Away from the guidance the host still counts this list: a question could be one screen too many.
  private void openSummary()
  {
    if (RoutingController.get().isNavigating())
      open(Page.SUMMARY, null);
    else
      VoltCarSteps.fromHome(getScreenManager(),
                            ()
                                -> getScreenManager().push(new VoltCarVehicleScreen(
                                    getCarContext(), getOrganicMapsContext(), getSurfaceRenderer(), mSource)));
  }

  private void enter(int level)
  {
    mSource.enterLevel(level);
    // The same question, already answered.
    DriverQuestions.board.withdraw(new DriverQuestion.CheckLevel(level).getId());
    finish();
  }

  @NonNull
  private ItemList createVehicles()
  {
    final int limit = getCarContext()
                          .getCarService(ConstraintManager.class)
                          .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
    final ItemList.Builder rows = new ItemList.Builder();
    mSource.vehicles().stream().limit(limit).forEach(item -> {
      final Row.Builder row =
          icon(item.selected() ? R.drawable.ic_radio_button_checked : R.drawable.ic_radio_button_unchecked)
              .setTitle(item.name());
      if (item.selected())
        row.addText(getCarContext().getString(R.string.volt_car_vehicle_selected));
      rows.addItem(row.setOnClickListener(whenParked(() -> select(item))).build());
    });
    return rows.build();
  }

  /// The row titles never change: the host then counts a new level as a refresh, not as one more screen.
  @NonNull
  private ItemList createLevel()
  {
    return new ItemList.Builder()
        .addItem(row(R.string.volt_car_battery_save, R.drawable.ic_volt_car_check, this::save)
                     .addText(percent(mLevel))
                     .build())
        .addItem(row(R.string.volt_car_battery_plus, R.drawable.ic_volt_car_plus, () -> change(STEP)).build())
        .addItem(row(R.string.volt_car_battery_minus, R.drawable.ic_volt_car_minus, () -> change(-STEP)).build())
        .build();
  }

  @NonNull
  private Row.Builder row(@StringRes int title, @DrawableRes int icon, @NonNull OnClickListener action)
  {
    return icon(icon).setTitle(getCarContext().getString(title)).setOnClickListener(whenParked(action));
  }

  @NonNull
  private Row.Builder icon(@DrawableRes int icon)
  {
    return VoltCarIcons.setIcon(new Row.Builder(), getCarContext(), icon);
  }

  @NonNull
  private static OnClickListener whenParked(@NonNull OnClickListener action)
  {
    return ParkedOnlyOnClickListener.create(action);
  }

  @NonNull
  private String percent(int level)
  {
    return getCarContext().getString(R.string.volt_car_battery_percent, level);
  }

  /// The battery of the action strip was touched: its corrections at once, unless there is nothing to correct (level
  /// measured or unknown) or a question to answer first.
  @NonNull
  static VoltCarVehicleScreen fromBattery(@NonNull BaseMapScreen from, @NonNull Renderer renderer,
                                          @NonNull VoltCarVehicle.Source source)
  {
    final DriverQuestion question = VoltCarQuestion.current();
    final boolean asks = question != null && !(question instanceof DriverQuestion.CheckLevel);
    final VoltCarVehicle.Battery battery = source.battery();
    final boolean corrects = source.hasBattery() && !battery.measured() && battery.percent() != null && !asks
                          && VoltCarQuestion.words() != null;
    return new VoltCarVehicleScreen(from.getCarContext(), from.getOrganicMapsContext(), renderer, source,
                                    corrects ? Page.QUICK : Page.SUMMARY, null);
  }

  /// Opens the level page for a question asked over the guidance, or the few corrections of a level to check.
  static void askLevel(@NonNull BaseMapScreen from, @NonNull Renderer renderer, @NonNull DriverQuestion question)
  {
    final VoltCarVehicle.Source source = VoltCarVehicle.get();
    if (source == null || from.getScreenManager().getTop() != from)
      return;
    final boolean corrects = question instanceof DriverQuestion.CheckLevel;
    if (corrects)
    {
      leaveTimeFor(question);
      // Left without a choice, the driver does not want the alert back.
      DriverQuestions.alert.closed(question.getId());
    }
    from.getScreenManager().push(new VoltCarVehicleScreen(from.getCarContext(), from.getOrganicMapsContext(), renderer,
                                                          source, corrects ? Page.CORRECTIONS : Page.LEVEL, question));
  }

  private void openQuestion(@NonNull DriverQuestion question)
  {
    leaveTimeFor(question);
    open(Page.QUESTION, null);
  }

  /// A level to check goes away by itself after a moment, unless the driver is choosing.
  private static void leaveTimeFor(@NonNull DriverQuestion question)
  {
    if (question instanceof DriverQuestion.CheckLevel)
      DriverQuestions.board.open(question.getId());
  }

  private void open(@NonNull Page page, @Nullable DriverQuestion asked)
  {
    // Details in UiHelpers.createSettingsAction()
    if (getScreenManager().getTop() != this)
      return;
    getScreenManager().push(
        new VoltCarVehicleScreen(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer(), mSource, page, asked));
  }

  private void select(@NonNull VoltCarVehicle.Item item)
  {
    if (mSource.select(item.id()))
      finish();
    else
      CarToast.makeText(getCarContext(), R.string.volt_car_vehicle_locked, CarToast.LENGTH_LONG).show();
  }

  private void change(int points)
  {
    mLevel = Math.max(0, Math.min(100, mLevel + points));
    invalidate();
  }

  private void save()
  {
    mSource.enterLevel(mLevel);
    if (mAsked != null)
      DriverQuestions.board.answer(mAsked.getId(), new DriverAnswer.Level(mLevel));
    finish();
  }
}
