package app.organicmaps.car.screens.search;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle.State;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.PlaceScreen;
import app.organicmaps.car.screens.VoltCarChargers;
import app.organicmaps.car.screens.VoltCarPlaces;
import app.organicmaps.car.util.VoltCarIcons;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.car.renderer.Renderer;
import app.organicmaps.sdk.car.screens.BaseMapScreen;
import app.organicmaps.sdk.search.SearchEngine;
import app.organicmaps.sdk.search.SearchListener;
import app.organicmaps.sdk.search.SearchRecents;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.sdk.util.Language;
import fr.hexoria.volt.ev.places.PlaceShortcut;
import fr.hexoria.volt.ev.places.PlaceShortcutProvider;
import fr.hexoria.volt.ev.places.ShortcutKind;
import fr.hexoria.volt.ev.search.CarSearchInput;
import fr.hexoria.volt.ev.search.SpokenDestination;
import java.util.Arrays;

public class SearchScreen extends BaseMapScreen implements SearchTemplate.SearchCallback, SearchListener
{
  private final int MAX_RESULTS_SIZE;

  // Volt: the text the host reported, and when a new template may be sent without cutting the driver's input.
  @NonNull
  private final CarSearchInput mInput;
  @NonNull
  private String mLocale;

  @Nullable
  private ItemList mResults = null;

  // Volt: the query whose search was started since the screen is visible; leaving the screen cancels searches.
  @Nullable
  private String mSearchedQuery = null;
  private long mSearchTimestamp;
  // Volt: how many results that search gave. Until its first answer, mResults is still the list of an older text.
  private int mResultCount = NO_ANSWER;
  private static final int NO_ANSWER = -1;
  @NonNull
  private final Handler mHandler = new Handler(Looper.getMainLooper());
  @NonNull
  private final Runnable mRefresh = this::refreshWhenQuiet;

  private SearchScreen(@NonNull Builder builder)
  {
    super(builder.mCarContext, builder.mOrganicMapsContext, builder.mSurfaceRenderer);
    final ConstraintManager constraintManager = getCarContext().getCarService(ConstraintManager.class);
    MAX_RESULTS_SIZE = constraintManager.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);

    mLocale = builder.mLocale;
    // onStart() runs the search: results that come before it would be lost.
    mInput = new CarSearchInput(builder.mQuery);
    VoltCarSearchDiagnostics.opened(getCarContext(), !builder.mQuery.isEmpty());
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    VoltCarSearchDiagnostics.TRACE.templateSent();
    final String query = mInput.getText();
    final SearchTemplate.Builder builder = new SearchTemplate.Builder(this);
    builder.setHeaderAction(Action.BACK);
    builder.setShowKeyboardByDefault(false);
    if (query.isEmpty() && mResults == null)
    {
      if (!loadRecents())
        builder.setShowKeyboardByDefault(true);
    }
    if (!query.isEmpty() && mResults != null && !mResults.getItems().isEmpty())
      builder.setActionStrip(createActionStrip());
    if (mResults == null)
      builder.setLoading(true);
    else
      builder.setItemList(mResults);
    builder.setInitialSearchText(query);
    // Volt: a host may leave its field empty after a dictation and ignore the text above; the hint then shows it.
    builder.setSearchHint(query.isEmpty() ? getCarContext().getString(R.string.search) : query);
    return builder.build();
  }

  @Override
  public void onSearchTextChanged(@NonNull String searchText)
  {
    if (!mInput.onTextChanged(searchText, SystemClock.elapsedRealtime()))
      return;
    VoltCarSearchDiagnostics.TRACE.textChanged(searchText.length());
    onQueryChanged();
  }

  @Override
  public void onSearchSubmitted(@NonNull String searchText)
  {
    submit(searchText, "host");
  }

  private void submit(@NonNull String searchText, @NonNull String source)
  {
    mInput.onSubmitted(searchText, SystemClock.elapsedRealtime());
    VoltCarSearchDiagnostics.TRACE.submitted(searchText.length(), source);
    onQueryChanged();
  }

  private void onQueryChanged()
  {
    mLocale = Language.getKeyboardLocale(getCarContext());
    if (mInput.getText().isEmpty())
    {
      cancelSearch();
      // Volt: the recent searches at once, never a loading template, which has no content and ends the host's input.
      loadRecents();
    }
    else
      runSearch();
    // Don't push a template on every keystroke: car hosts may close the keyboard and search box, and the first query
    // could replace the list with a loading template. onResultsUpdate() publishes the new results.
    refreshWhenQuiet();
  }

  /// Volt: searches the current text unless its search already runs or found something. A dictation can hide this
  /// screen, and the host may report the text while it is hidden: the search then waits for onStart().
  private void runSearch()
  {
    final String query = mInput.getQuery();
    if (query.isEmpty() || query.equals(mSearchedQuery) || !getLifecycle().getCurrentState().isAtLeast(State.STARTED))
      return;

    SearchEngine.INSTANCE.cancel();
    mSearchedQuery = query;
    mSearchTimestamp = System.nanoTime();
    mResultCount = NO_ANSWER;

    final MapObject location = getLocationHelper().getMyPosition();
    final boolean hasLocation = location != null;
    final double lat = hasLocation ? location.getLat() : 0;
    final double lon = hasLocation ? location.getLon() : 0;
    final boolean started =
        SearchEngine.INSTANCE.search(getCarContext(), query, false, mSearchTimestamp, hasLocation, lat, lon);
    VoltCarSearchDiagnostics.TRACE.searchStarted(started);
    if (!started)
      onSearchEnded();
  }

  /// Volt: without any result, the list of an older text must not stay under the new one, nor a loading indicator, and
  /// the same words said again must search again.
  private void onSearchEnded()
  {
    if (mResultCount == NO_ANSWER)
      showResults(new SearchResult[0]);
    if (mResultCount == 0)
      mSearchedQuery = null;
  }

  private void cancelSearch()
  {
    mSearchedQuery = null;
    SearchEngine.INSTANCE.cancel();
  }

  /// Volt: redraws now, or once the driver stopped typing or speaking.
  private void refreshWhenQuiet()
  {
    mHandler.removeCallbacks(mRefresh);
    final long delayMs = mInput.refreshDelayMs(SystemClock.elapsedRealtime());
    if (delayMs > 0)
      mHandler.postDelayed(mRefresh, delayMs);
    else
      invalidate();
  }

  @Override
  public void onStart(@NonNull LifecycleOwner owner)
  {
    super.onStart(owner);
    SearchEngine.INSTANCE.addListener(this);
    runSearch();
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    super.onStop(owner);
    mHandler.removeCallbacks(mRefresh);
    SearchEngine.INSTANCE.removeListener(this);
    cancelSearch();
    VoltCarSearchDiagnostics.TRACE.hidden();
  }

  @Override
  public void onResultsUpdate(@NonNull SearchResult[] results, long timestamp)
  {
    // Volt: an answer to an older text, or to a search of the phone screen.
    if (mSearchedQuery == null || timestamp != mSearchTimestamp)
      return;
    VoltCarSearchDiagnostics.TRACE.results(results.length);
    showResults(results);
  }

  @Override
  public void onResultsEnd(long timestamp)
  {
    if (mSearchedQuery != null && timestamp == mSearchTimestamp)
      onSearchEnded();
  }

  private void showResults(@NonNull SearchResult[] results)
  {
    final ItemList.Builder builder = new ItemList.Builder();
    builder.setNoItemsMessage(getCarContext().getString(R.string.search_not_found));
    final ShortcutKind spoken = SpokenDestination.INSTANCE.shortcutIn(mInput.getText());
    if (spoken != null)
      builder.addItem(createSpokenPlace(spoken));
    // Volt: the engine knows a result by its place in its own list, not in the shorter one shown.
    final SearchResult[] shown = VoltCarChargers.visible(results);
    final int resultsSize = Math.min(shown.length, spoken == null ? MAX_RESULTS_SIZE : MAX_RESULTS_SIZE - 1);
    for (int i = 0; i < resultsSize; i++)
      builder.addItem(createResultItem(shown[i], Arrays.asList(results).indexOf(shown[i])));
    mResults = builder.build();
    mResultCount = results.length;
    refreshWhenQuiet();
  }

  /// Volt: the driver's own home, before the places with this word in their name.
  @NonNull
  private Row createSpokenPlace(@NonNull ShortcutKind kind)
  {
    final PlaceShortcut place = PlaceShortcutProvider.get(kind);
    return VoltCarPlaces.createRow(getCarContext(), kind, place, getLocationHelper().getSavedLocation(), () -> {
      if (place == null || getScreenManager().getTop() != this)
        return;
      cancelSearch();
      getScreenManager().push(new PlaceScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                                  .setMapObject(VoltCarPlaces.toMapObject(getCarContext(), place))
                                  .build());
    });
  }

  @NonNull
  private Row createResultItem(@NonNull SearchResult result, int resultIndex)
  {
    final Row.Builder builder = new Row.Builder();
    if (result.type == SearchResult.TYPE_RESULT)
    {
      final String title = result.getTitle(getCarContext());
      final CharSequence description =
          SearchUiHelpers.concatenateStrings(SearchUiHelpers.getDistanceText(result), result.description.description,
                                             SearchUiHelpers.getOpeningHoursText(getCarContext(), result));
      final String region = result.description.region;
      builder.setTitle(title);
      VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_volt_car_pin);
      if (!TextUtils.isEmpty(description))
        builder.addText(description);
      final String slowNote = VoltCarChargers.slowNote(result);
      if (slowNote != null)
        builder.addText(slowNote);
      else if (!TextUtils.isEmpty(region))
        builder.addText(region);
      builder.setOnClickListener(() -> {
        SearchRecents.add(title, getCarContext());
        cancelSearch();
        // Volt: the touched row may be older than the engine's list, its index alone could open another place.
        if (!SearchEngine.INSTANCE.selectShownResult(resultIndex, result))
          runSearch();
      });
    }
    else
    {
      builder.setBrowsable(true);
      builder.setTitle(result.suggestion);
      VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_search);
      builder.setOnClickListener(() -> submit(result.suggestion, "list"));
    }
    return builder.build();
  }

  private boolean loadRecents()
  {
    final ItemList.Builder builder = new ItemList.Builder();
    builder.setNoItemsMessage(getCarContext().getString(R.string.search_history_text));
    SearchRecents.refresh();
    final int recentsSize = Math.min(SearchRecents.getSize(), MAX_RESULTS_SIZE);
    for (int i = 0; i < recentsSize; ++i)
    {
      final Row.Builder itemBuilder = new Row.Builder();
      final String title = SearchRecents.get(i);
      itemBuilder.setTitle(title);
      VoltCarIcons.setIcon(itemBuilder, getCarContext(), R.drawable.ic_search_recent);
      itemBuilder.setOnClickListener(() -> submit(title, "list"));
      builder.addItem(itemBuilder.build());
    }
    mResults = builder.build();

    return recentsSize != 0;
  }

  @NonNull
  private ActionStrip createActionStrip()
  {
    final Action.Builder builder = new Action.Builder();
    builder.setIcon(
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_show_on_map)).build());
    builder.setOnClickListener(
        ()
            -> getScreenManager().push(
                new SearchOnMapScreen.Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                    .setQuery(mInput.getQuery())
                    .setLocale(mLocale)
                    .build()));
    return new ActionStrip.Builder().addAction(builder.build()).build();
  }

  /**
   * A builder of {@link SearchScreen}.
   */
  public static final class Builder
  {
    @NonNull
    private final CarContext mCarContext;
    @NonNull
    private final OrganicMaps mOrganicMapsContext;
    @NonNull
    private final Renderer mSurfaceRenderer;

    @NonNull
    private String mQuery = "";
    @NonNull
    private String mLocale;

    public Builder(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                   @NonNull Renderer surfaceRenderer)
    {
      mCarContext = carContext;
      mOrganicMapsContext = organicMapsContext;
      mSurfaceRenderer = surfaceRenderer;

      mLocale = Language.getKeyboardLocale(mCarContext);
    }

    @NonNull
    public Builder setQuery(@NonNull String query)
    {
      mQuery = query;
      return this;
    }

    public Builder setLocale(@NonNull String locale)
    {
      mLocale = locale;
      return this;
    }

    @NonNull
    public SearchScreen build()
    {
      return new SearchScreen(this);
    }
  }
}
