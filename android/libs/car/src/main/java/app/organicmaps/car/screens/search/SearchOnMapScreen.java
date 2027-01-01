package app.organicmaps.car.screens.search;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.car.R;
import app.organicmaps.car.screens.VoltCarChargers;
import app.organicmaps.car.util.UiHelpers;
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
import java.util.Arrays;

public class SearchOnMapScreen extends BaseMapScreen implements SearchListener
{
  private final int MAX_RESULTS_SIZE;

  @NonNull
  private final String mQuery;
  @NonNull
  private final String mLocale;
  private final boolean mIsCategory;

  @Nullable
  private ItemList mResults = null;

  // Volt: the engine sends growing lists, the first ones partial or empty. The host counts each change of the list,
  // so only one is shown: the last one, or what there is after a short wait.
  @VisibleForTesting
  static final long MAX_WAIT_MS = 1_500;
  private final Handler mHandler = new Handler(Looper.getMainLooper());
  @NonNull
  private SearchResult[] mLatest = new SearchResult[0];
  private long mTimestamp;

  private SearchOnMapScreen(@NonNull Builder builder)
  {
    super(builder.mCarContext, builder.mOrganicMapsContext, builder.mSurfaceRenderer);
    final ConstraintManager constraintManager = getCarContext().getCarService(ConstraintManager.class);
    MAX_RESULTS_SIZE = constraintManager.getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST);

    mQuery = builder.mQuery;
    mLocale = builder.mLocale;
    mIsCategory = builder.mIsCategory;
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    final MapWithContentTemplate.Builder builder = new MapWithContentTemplate.Builder();
    builder.setMapController(UiHelpers.createMapController(getCarContext(), getSurfaceRenderer(), getLocationHelper()));
    builder.setContentTemplate(createResultsListTemplate());
    return builder.build();
  }

  @NonNull
  private ListTemplate createResultsListTemplate()
  {
    final ListTemplate.Builder builder = new ListTemplate.Builder();
    builder.setHeader(createHeader());
    if (mResults == null)
      builder.setLoading(true);
    else
      builder.setSingleList(mResults);

    return builder.build();
  }

  @Override
  public void onResultsUpdate(@NonNull SearchResult[] results, long timestamp)
  {
    if (mResults != null || timestamp != mTimestamp)
      return;
    if (mLatest.length == 0 && results.length > 0)
      mHandler.postDelayed(this::showResults, MAX_WAIT_MS);
    mLatest = results;
  }

  @Override
  public void onResultsEnd(long timestamp)
  {
    if (timestamp == mTimestamp)
      showResults();
  }

  private void showResults()
  {
    mHandler.removeCallbacksAndMessages(null);
    if (mResults != null)
      return;

    final ItemList.Builder builder = new ItemList.Builder();
    builder.setNoItemsMessage(getCarContext().getString(R.string.search_not_found));
    // Volt: the engine knows a result by its place in its own list, not in the shorter one shown.
    final SearchResult[] shown = VoltCarChargers.visible(mLatest);
    final int resultsSize = Math.min(shown.length, MAX_RESULTS_SIZE);
    for (int i = 0; i < resultsSize; i++)
      builder.addItem(createResultItem(shown[i], Arrays.asList(mLatest).indexOf(shown[i])));
    mResults = builder.build();

    invalidate();
  }

  @NonNull
  private Row createResultItem(@NonNull SearchResult result, int resultIndex)
  {
    final Row.Builder builder = new Row.Builder();
    if (result.type == SearchResult.TYPE_RESULT)
    {
      final String title = result.getTitle(getCarContext());
      builder.setTitle(title);

      final CharSequence openingHours = SearchUiHelpers.getOpeningHoursText(getCarContext(), result);
      final CharSequence distance = SearchUiHelpers.getDistanceText(result);
      final CharSequence openingHoursAndDistanceText = SearchUiHelpers.concatenateStrings(distance, openingHours);
      if (!TextUtils.isEmpty(openingHoursAndDistanceText))
        builder.addText(openingHoursAndDistanceText);
      final String slowNote = VoltCarChargers.slowNote(result);
      builder.addText(slowNote == null ? result.description.description : slowNote);
      if (distance.length() == 0)
      {
        // All non-browsable rows must have a distance span attached to either its title or texts
        builder.setBrowsable(true);
      }

      builder.setOnClickListener(() -> {
        SearchRecents.add(title, getCarContext());
        SearchEngine.INSTANCE.cancel();
        // Volt: the list shown may be older than the engine's: the index alone could open another
        // place.
        SearchEngine.INSTANCE.setQuery("");
        SearchEngine.INSTANCE.selectShownResult(resultIndex, result);
      });
    }
    else
    {
      builder.setBrowsable(true);
      builder.setTitle(result.suggestion);
      VoltCarIcons.setIcon(builder, getCarContext(), R.drawable.ic_search);
      builder.setOnClickListener(
          ()
              -> getScreenManager().push(new Builder(getCarContext(), getOrganicMapsContext(), getSurfaceRenderer())
                                             .setQuery(result.suggestion)
                                             .build()));
    }
    return builder.build();
  }

  @Override
  public void onStart(@NonNull LifecycleOwner owner)
  {
    super.onStart(owner);
    SearchEngine.INSTANCE.addListener(this);
  }

  @Override
  public void onResume(@NonNull LifecycleOwner owner)
  {
    super.onResume(owner);
    SearchEngine.INSTANCE.cancel();

    final MapObject location = getLocationHelper().getMyPosition();
    final boolean hasLocation = location != null;
    final double lat = hasLocation ? location.getLat() : 0;
    final double lon = hasLocation ? location.getLon() : 0;

    mHandler.removeCallbacksAndMessages(null);
    mLatest = new SearchResult[0];
    mTimestamp = System.nanoTime();
    SearchEngine.INSTANCE.searchInteractive(mQuery, mIsCategory, mLocale, mTimestamp, true /* isMapAndTable */,
                                            hasLocation, lat, lon);
  }

  @Override
  public void onStop(@NonNull LifecycleOwner owner)
  {
    super.onStop(owner);
    mHandler.removeCallbacksAndMessages(null);
    SearchEngine.INSTANCE.removeListener(this);
    SearchEngine.INSTANCE.cancel();
  }

  @NonNull
  private Header createHeader()
  {
    final Header.Builder builder = new Header.Builder();
    builder.setStartHeaderAction(Action.BACK);
    builder.setTitle(mQuery);
    return builder.build();
  }

  /**
   * A builder of {@link SearchOnMapScreen}.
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
    private boolean mIsCategory;

    public Builder(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                   @NonNull Renderer surfaceRenderer)
    {
      mCarContext = carContext;
      mOrganicMapsContext = organicMapsContext;
      mSurfaceRenderer = surfaceRenderer;
      mLocale = Language.getKeyboardLocale(mCarContext);
    }

    public Builder setCategory(@NonNull String category)
    {
      mIsCategory = true;
      mQuery = category;
      return this;
    }

    public Builder setQuery(@NonNull String query)
    {
      mIsCategory = false;
      mQuery = query;
      return this;
    }

    public Builder setLocale(@NonNull String locale)
    {
      mLocale = locale;
      return this;
    }

    @NonNull
    public SearchOnMapScreen build()
    {
      if (mQuery.isEmpty())
        throw new IllegalStateException("Search query is empty");
      return new SearchOnMapScreen(this);
    }
  }
}
