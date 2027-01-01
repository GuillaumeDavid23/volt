package app.organicmaps.search;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager.widget.ViewPager;
import app.organicmaps.MwmActivity;
import app.organicmaps.MwmApplication;
import app.organicmaps.R;
import app.organicmaps.downloader.CountrySuggestFragment;
import app.organicmaps.downloader.DownloaderActivity;
import app.organicmaps.maplayer.MapButtonsViewModel;
import app.organicmaps.routing.RoutePointLabels;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.downloader.MapManager;
import app.organicmaps.sdk.location.LocationListener;
import app.organicmaps.sdk.location.LocationState;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.search.SearchEngine;
import app.organicmaps.sdk.search.SearchListener;
import app.organicmaps.sdk.search.SearchRecents;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.sdk.util.Config;
import app.organicmaps.sdk.util.Language;
import app.organicmaps.sdk.util.SharedPropertiesUtils;
import app.organicmaps.util.UiUtils;
import app.organicmaps.widget.SearchShimmerView;
import app.organicmaps.widget.SearchToolbarController;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.tabs.TabLayout;
import fr.hexoria.volt.app.search.VoltOnlineConsent;
import fr.hexoria.volt.app.search.VoltOnlineSearch;
import fr.hexoria.volt.app.search.VoltSearchList;
import fr.hexoria.volt.app.search.VoltSearchNotFoundView;
import fr.hexoria.volt.app.search.VoltSlowChargers;
import fr.hexoria.volt.app.telemetry.VoltSearchQuality;
import fr.hexoria.volt.ev.search.SearchThrottle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

public class SearchFragment extends Fragment implements SearchListener, CategoriesAdapter.CategoriesUiListener
{
  @NonNull
  private final List<HiddenCommand> mHiddenCommands = new ArrayList<>();
  private final LastPosition mLastPosition = new LastPosition();
  private SearchFragmentListener mSearchFragmentListener;
  private View mResultsFrame;
  @Nullable
  private fr.hexoria.volt.app.search.VoltMissingMapBar mMissingMap;
  @Nullable
  private RecyclerView mResults;
  private int mNavH = 0;
  private int mExpandedOffset = 0;
  private View mTabFrame;
  private View mAppBar;
  private View mPickerActions;
  private View mYourLocation;
  private View mSearchIcon;
  private int mSearchIconWidth;
  @Nullable
  private ValueAnimator mPickerActionsAnimator;
  private boolean mPickerActionsShown;
  // VoltNav: "Place not found?" state instead of the plain placeholder.
  private VoltSearchNotFoundView mResultsPlaceholder;
  private SearchShimmerView mShimmerView;
  private SearchPageViewModel mSearchViewModel;
  private MapButtonsViewModel mMapButtonsViewModel;

  // Matches the zoom the deep-link handlers use when centering on a single place.
  private static final int PICKED_POINT_ZOOM = 16;
  private static final String KEY_TYPING = "typing";

  // Debouncer for runSearch() — collapses bursts of keystrokes into a single engine invocation.
  // searchInteractive() fans out to both SearchInViewport + EverywhereSearch internally, so the
  // saving doubles for the per-prefix cost. ~200 ms matches the Material Design autocomplete guidance;
  // VoltNav: longer after a one-letter word (SearchRefine.debounceMs).
  private final Handler mSearchDebounceHandler = new Handler(Looper.getMainLooper());
  private final Runnable mDebouncedRunSearch = this::runSearch;
  // Volt (FB-024): lets a running search show results before the next keystroke replaces it.
  private final SearchThrottle mSearchThrottle = new SearchThrottle(SearchThrottle.DEFAULT_MIN_LIFE_MS);
  // Volt (FB-024): request and text of the running search, and the text whose results are on screen, so that
  // only results that fit the current text are shown.
  private long mRunningTimestamp;
  // A search started before this view existed (search reopened while it runs): its timestamp is adopted.
  private static final long ADOPT_RUNNING_SEARCH = Long.MIN_VALUE;
  // VoltNav: where the list was when a result opened its place page, restored on the way back for the same query.
  @Nullable
  private static android.os.Parcelable sListState;
  @Nullable
  private static String sListStateQuery;
  @Nullable
  private String mRunningQuery;
  @Nullable
  private String mShownQuery;
  // VoltNav: the results of the core, which online results (VoltOnlineSearch) may follow in the list.
  @Nullable
  private SearchResult[] mCoreResults;
  // VoltNav: one list for the engine's batches and the online complement, which never moves the rows already read
  // nor the rows under the finger (docs/volt/places/SEARCH_STABLE_LIST.md).
  private final VoltSearchList mStableList = new VoltSearchList(rows -> {
    // A list read from its top stays at its top: rows inserted above the first visible one would otherwise keep
    // that row as the anchor and leave the list scrolled down, first results hidden (S26, 23/12).
    final boolean atTop = mResults == null || !mResults.canScrollVertically(-1);
    if (this.mSearchAdapter != null)
      this.mSearchAdapter.submit(rows, mCoreResults);
    if (atTop && mResults != null)
      mResults.scrollToPosition(0);
    // The skeleton stays until there are rows to show: the first batch may be held a moment (StableResults).
    if (!rows.isEmpty())
      hideShimmer();
    updateResultsPlaceholder();
    return kotlin.Unit.INSTANCE;
  });

  // Last (hasQuery, activeTab) snapshot applied by syncNestedScrollingState(); both null until the
  // first call. Used to skip the repeat work / requestLayout() when neither input changed.
  @Nullable
  private Boolean mNestedScrollingSyncedHasQuery;
  @Nullable
  private Integer mNestedScrollingSyncedActiveTab;

  @Nullable
  private TabAdapter mTabAdapter;
  private ViewPager mPager;
  private TabLayout mTabLayout;
  @Nullable
  private WindowInsetsCompat mLastKnownInsets = null;

  @NonNull
  private SearchToolbarController mToolbarController;
  private final RecyclerView.OnScrollListener mRecyclerListener = new RecyclerView.OnScrollListener() {
    @Override
    public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState)
    {
      if (newState == RecyclerView.SCROLL_STATE_DRAGGING)
        mToolbarController.deactivate();
    }
  };
  private final ActivityResultLauncher<Intent> startVoiceRecognitionForResult =
      registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                                activityResult -> { mToolbarController.onVoiceRecognitionResult(activityResult); });
  @Nullable
  private Boolean mSearchPreviouslyEnabled;
  private final Observer<Boolean> mSearchEnabledObserver = new Observer<>() {
    public void onChanged(Boolean enabled)
    {
      if (enabled == null)
        return;

      final boolean wasEnabled = Boolean.TRUE.equals(mSearchPreviouslyEnabled);
      mSearchPreviouslyEnabled = enabled;

      if (!enabled)
      {
        if (!wasEnabled)
          return; // spurious disable — sheet was already closed, leave foreign searches alone

        if (mToolbarController.hasQuery())
          mToolbarController.clear();
        // The sheet is only translated off-screen and the view is never recreated.
        resetPickerActions();
        // cancel() → cancelAllSearches() already resets the engine's stored query.
        SearchEngine.INSTANCE.cancel();
        return;
      }

      final SearchRequest request = mSearchViewModel.getPendingRequest();
      final String query = request != null ? request.query : null;
      if (query != null && !query.isEmpty())
      {
        mSearchAdapter.clear();
        stopSearch();

        // setQuery() fires the text watcher, which schedules the debounced search; runSearch() consumes
        // the pending request (locale). When the query already matches the toolbar the watcher won't
        // fire, so go through the debouncer directly to keep the timing consistent.
        if (query.equals(getQuery()))
          runSearchDebounced();
        else
          setQuery(query, request.isCategory);
      }

      updatePickerRows();
    }
  };
  private final Observer<Integer> mBottomSheetStateObserver = new Observer<>() {
    public void onChanged(Integer state)
    {
      if (state == null)
        return;

      // The sheet just became visible — instantiate the History/Categories pager lazily.
      if (state != BottomSheetBehavior.STATE_HIDDEN)
        setupTabsIfNeeded();

      if (state != BottomSheetBehavior.STATE_EXPANDED)
        mToolbarController.deactivate();
      else if (!mToolbarController.hasQuery())
        activateToolbar();
    }
  };
  @SuppressWarnings("NullableProblems")
  @NonNull
  private SearchAdapter mSearchAdapter;
  private final LocationListener mLocationListener = new LocationListener() {
    @Override
    public void onLocationUpdated(@NonNull Location location)
    {
      mLastPosition.set(location.getLatitude(), location.getLongitude());
      updatePickerRowsIfPicking();
    }

    @Override
    public void onLocationDisabled()
    {
      updatePickerRowsIfPicking();
    }
  };
  // Held as a field, not a lambda: onStart() runs again after every stop, and LiveData de-dups by
  // observer instance, so a fresh lambda would stack up another observer on each foreground.
  private final Observer<Integer> mMyPositionModeObserver = mode -> updatePickerRowsIfPicking();
  private boolean mSearchRunning;
  private boolean mTyping;
  /** VoltNav: the text of the last search that ended, null after a stop. */
  @Nullable
  private String mEndedQuery;

  private static boolean doShowDownloadSuggest()
  {
    return (MapManager.nativeGetDownloadedCount() == 0 && !MapManager.isDownloading());
  }

  private void showDownloadSuggest()
  {
    final FragmentManager fm = getChildFragmentManager();
    final String fragmentName = CountrySuggestFragment.class.getName();
    Fragment fragment = fm.findFragmentByTag(fragmentName);

    if (fragment == null || fragment.isDetached() || fragment.isRemoving())
    {
      fragment = fm.getFragmentFactory().instantiate(requireActivity().getClassLoader(), fragmentName);
      fm.beginTransaction().add(R.id.download_suggest_frame, fragment, fragmentName).commit();
    }
  }

  private void hideDownloadSuggest()
  {
    if (!isAdded())
      return;

    final FragmentManager manager = getChildFragmentManager();
    final Fragment fragment = manager.findFragmentByTag(CountrySuggestFragment.class.getName());
    if (fragment != null && !fragment.isDetached() && !fragment.isRemoving())
      manager.beginTransaction().remove(fragment).commitAllowingStateLoss();
  }

  private void updateFrames()
  {
    final boolean hasQuery = mToolbarController.hasQuery();

    UiUtils.showIf(hasQuery, mResultsFrame);
    UiUtils.showIf(!hasQuery, mTabFrame);
    UiUtils.showIf(!hasQuery, mPager);
    updatePickerRows();
    if (hasQuery)
      hideDownloadSuggest();
    else if (doShowDownloadSuggest())
      showDownloadSuggest();
    else
      hideDownloadSuggest();
    syncNestedScrollingState();
    updatePeekHeight();
  }

  // Location fixes and mode changes cannot end a pick, so they can skip the refresh entirely while
  // none is armed. Callers that can end one (updateFrames()) must stay unguarded to run the reset.
  private void updatePickerRowsIfPicking()
  {
    if (RoutingController.get().isWaitingPoiPick())
      updatePickerRows();
  }

  private void updatePickerRows()
  {
    final RoutingController controller = RoutingController.get();
    // A pick stays armed while the map chooser is up, and the location listener keeps firing on the
    // closed sheet, so the row would re-expand off-screen.
    final boolean picking = Boolean.TRUE.equals(mSearchPreviouslyEnabled) && !mToolbarController.hasQuery()
                         && controller.isWaitingPoiPick();
    // Only while the row stays: dropping the shortcut as the row collapses makes the remaining one jump left.
    if (picking)
      UiUtils.showIf(hasUsableMyPosition() && controller.canPickMyPosition(), mYourLocation);
    animatePickerActions(picking);
    final RouteMarkType pickType = controller.getWaitingPoiPickType();
    mToolbarController.setHint(
        pickType == null ? R.string.search : RoutePointLabels.pickTitle(pickType, controller.isPoiPickReplaceStop()));
  }

  // Not TransitionManager: ChangeBounds suppresses layout on the toolbar row while the sheet re-layouts
  // underneath it, which left the field stuck at stale bounds.
  private void animatePickerActions(boolean show)
  {
    // The target, not the current state: a still-collapsing row would restart the animation.
    if (mPickerActionsShown == show)
      return;
    mPickerActionsShown = show;

    // Read before cancelling, which settles the row to its previous target.
    final boolean wasVisible = UiUtils.isVisible(mPickerActions);
    final int fromWidth = wasVisible ? mPickerActions.getWidth() : 0;
    final float fromAlpha = wasVisible ? mPickerActions.getAlpha() : 0f;
    final int fromIconWidth = UiUtils.isVisible(mSearchIcon) ? mSearchIcon.getWidth() : 0;
    if (mPickerActionsAnimator != null)
      mPickerActionsAnimator.cancel();

    // Asked of the parent: layout skips a GONE child, so the row's own isLaidOut() never turns true.
    final View toolbarRow = (View) mPickerActions.getParent();
    if (!toolbarRow.isLaidOut() || !toolbarRow.isShown())
    {
      settlePickerActions(show);
      return;
    }

    // The magnifier is redundant next to the shortcut buttons and the hint needs its 40dp: shrink it
    // in the same pass, otherwise the field jumps by that width when it is toggled on its own.
    final int toIconWidth = show ? 0 : mSearchIconWidth;
    mSearchIcon.getLayoutParams().width = fromIconWidth;
    UiUtils.show(mSearchIcon);

    UiUtils.show(mPickerActions);
    final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
    mPickerActions.measure(unspecified, unspecified);
    final int toWidth = show ? mPickerActions.getMeasuredWidth() : 0;
    final float toAlpha = show ? 1f : 0f;

    mPickerActionsAnimator = ValueAnimator.ofInt(fromWidth, toWidth);
    mPickerActionsAnimator.setDuration(getResources().getInteger(R.integer.anim_default));
    mPickerActionsAnimator.setInterpolator(new FastOutSlowInInterpolator());
    mPickerActionsAnimator.addUpdateListener(animator -> {
      final float fraction = animator.getAnimatedFraction();
      mPickerActions.getLayoutParams().width = (int) animator.getAnimatedValue();
      mPickerActions.setAlpha(fromAlpha + (toAlpha - fromAlpha) * fraction);
      mSearchIcon.getLayoutParams().width = (int) (fromIconWidth + (toIconWidth - fromIconWidth) * fraction);
      mSearchIcon.requestLayout();
      mPickerActions.requestLayout();
    });
    // Fires on cancel too, so an interrupted run cannot leave the row holding width without content.
    mPickerActionsAnimator.addListener(new AnimatorListenerAdapter() {
      @Override
      public void onAnimationEnd(Animator animation)
      {
        mPickerActionsAnimator = null;
        settlePickerActions(show);
      }
    });
    mPickerActionsAnimator.start();
  }

  private void resetPickerActions()
  {
    if (mPickerActionsAnimator != null)
      mPickerActionsAnimator.cancel();
    mPickerActionsShown = false;
    settlePickerActions(false);
  }

  private void settlePickerActions(boolean show)
  {
    mPickerActions.getLayoutParams().width = ViewGroup.LayoutParams.WRAP_CONTENT;
    mPickerActions.setAlpha(1f);
    UiUtils.showIf(show, mPickerActions);
    mPickerActions.requestLayout();
    // Restore the width unconditionally: a cancelled animation would otherwise leave the icon at
    // whatever intermediate width it held, and a GONE view keeps that stale width when shown again.
    mSearchIcon.getLayoutParams().width = mSearchIconWidth;
    UiUtils.showIf(!show, mSearchIcon);
    mSearchIcon.requestLayout();
  }

  private boolean hasUsableMyPosition()
  {
    // Switching location off from the map button reaches us through the mode, before MwmActivity calls
    // LocationHelper.stop() — until it does, getMyPosition() still reports the fix being switched off.
    final Integer mode = mMapButtonsViewModel.getMyPositionMode().getValue();
    if (mode != null && mode == LocationState.NOT_FOLLOW_NO_POSITION)
      return false;
    return MwmApplication.from(requireContext()).getLocationHelper().getMyPosition() != null;
  }

  private void onYourLocationClicked()
  {
    final MapObject myPosition = MwmApplication.from(requireContext()).getLocationHelper().getMyPosition();
    if (myPosition == null)
      return;

    RoutingController.get().onPoiSelected(myPosition);
  }

  private void updatePeekHeight()
  {
    if (mAppBar == null)
      return;

    mAppBar.post(() -> mSearchViewModel.setToolbarHeight(mAppBar.getHeight()));
  }

  private void updateResultsPlaceholder()
  {
    // VoltNav: "not found" only for the text whose search ended empty, not for a shorter one while typing goes on.
    final boolean typedOn = mEndedQuery != null && !mEndedQuery.equals(getQuery());
    final boolean show =
        !mSearchRunning && !typedOn && mSearchAdapter.getItemCount() == 0 && mToolbarController.hasQuery();

    if (show)
      mResultsPlaceholder.bind(getQuery(), mapsDate());
    UiUtils.showIf(show, mResultsPlaceholder);
  }

  @Nullable
  private static Date mapsDate()
  {
    try
    {
      return Framework.getDataVersion();
    }
    catch (AssertionError e)
    {
      return null;
    }
  }

  private final VoltSearchNotFoundView.Listener mNotFoundListener = new VoltSearchNotFoundView.Listener() {
    @Override
    public void onRetry(@NonNull String query)
    {
      mToolbarController.setQuery(query);
    }

    @Override
    public void onDownloadMaps()
    {
      startActivity(new Intent(requireContext(), DownloaderActivity.class));
    }
  };

  private void hideShimmer()
  {
    if (mShimmerView != null)
    {
      mShimmerView.stopShimmer();
      UiUtils.hide(mShimmerView);
    }
  }

  @Override
  public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState)
  {
    return inflater.inflate(R.layout.fragment_search, container, false);
  }

  @Override
  public void onAttach(@NonNull Context context)
  {
    super.onAttach(context);
    Fragment parent = getParentFragment();
    if (!(parent instanceof SearchFragmentListener))
      throw new IllegalStateException(parent + " must implement SearchFragmentListener");
    mSearchFragmentListener = (SearchFragmentListener) parent;
  }

  @Override
  public void onDetach()
  {
    mSearchFragmentListener = null;
    super.onDetach();
  }

  @CallSuper
  @Override
  public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState)
  {
    super.onViewCreated(view, savedInstanceState);
    mSearchAdapter = new SearchAdapter(this);
    mSearchViewModel = new ViewModelProvider(requireActivity()).get(SearchPageViewModel.class);
    mMapButtonsViewModel = new ViewModelProvider(requireActivity()).get(MapButtonsViewModel.class);

    ViewGroup root = (ViewGroup) view;
    mPager = root.findViewById(R.id.pages);

    mToolbarController = new ToolbarController(view);
    mTabLayout = root.findViewById(R.id.tabs);
    mTabFrame = root.findViewById(R.id.tab_frame);
    mPickerActions = root.findViewById(R.id.picker_actions);
    mSearchIcon = root.findViewById(R.id.search_icon);
    mSearchIconWidth = mSearchIcon.getLayoutParams().width;
    mYourLocation = root.findViewById(R.id.your_location);
    mYourLocation.setOnClickListener(v -> onYourLocationClicked());
    root.findViewById(R.id.choose_on_map).setOnClickListener(v -> mSearchFragmentListener.onChooseOnMapClicked());
    mResultsFrame = root.findViewById(R.id.results_frame);
    mResults = mResultsFrame.findViewById(R.id.recycler);
    // VoltNav: no item animation. The default animator fades the removed rows out before the new ones fade in,
    // so a list whose rows were replaced looked empty for about 120 ms (emulator, 23/12); rows now change at once.
    mResults.setItemAnimator(null);
    mResults.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
      @Override
      public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull android.view.MotionEvent e)
      {
        final int action = e.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN)
        {
          mStableList.seen(lastVisibleRow());
          mStableList.touch(true);
        }
        else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL)
          mStableList.touch(false);
        return false;
      }
    });
    mResults.addOnScrollListener(new RecyclerView.OnScrollListener() {
      @Override
      public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState)
      {
        mStableList.scroll(newState != RecyclerView.SCROLL_STATE_IDLE);
      }

      @Override
      public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy)
      {
        // VoltNav: rows the user could see stay in place when the list was touched, not those below.
        mStableList.seen(lastVisibleRow());
      }
    });
    mMissingMap = mResultsFrame.findViewById(R.id.volt_missing_map);
    mMissingMap.setOnShown(height -> {
      // Read before the padding changes: with the new padding, a list at its top can scroll up and would be left
      // there, its first rows under the bar or above it (« rue Saint-Gilles », 25/12).
      final boolean atTop = !mResults.canScrollVertically(-1);
      mResults.setPadding(mResults.getPaddingLeft(), height, mResults.getPaddingRight(), mResults.getPaddingBottom());
      // The list keeps its first row where it was, under the bar (Caen, 22/12): bring it below when at the top.
      if (atTop)
        mResults.scrollToPosition(0);
      return kotlin.Unit.INSTANCE;
    });
    setRecyclerScrollListener(mResults);
    ViewCompat.setOnApplyWindowInsetsListener(mResults, (v, insets) -> {
      mNavH = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
      updateAllRecyclerBottomPadding();
      return insets;
    });
    mSearchViewModel.getExpandedOffset().observe(getViewLifecycleOwner(), offset -> {
      mExpandedOffset = offset != null ? offset : 0;
      updateAllRecyclerBottomPadding();
    });
    mResultsPlaceholder = mResultsFrame.findViewById(R.id.placeholder);
    mResultsPlaceholder.setListener(mNotFoundListener);
    mShimmerView = mResultsFrame.findViewById(R.id.search_shimmer);
    mSearchAdapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
      @Override
      public void onChanged()
      {
        updateResultsPlaceholder();
      }
    });

    mResults.setLayoutManager(new LinearLayoutManager(view.getContext()));
    mResults.setAdapter(mSearchAdapter);

    mPager.setClipToPadding(false);
    // Store insets and dispatch to tab fragment RecyclerViews.
    // Padding the ViewPager itself is wrong — it shortens the tab fragment layout
    // without giving those RecyclerViews their own scrollable bottom padding.
    ViewCompat.setOnApplyWindowInsetsListener(mPager, (v, insets) -> {
      mLastKnownInsets = insets;
      dispatchInsetsToTabFragments(insets);
      return insets;
    });

    // Restore the query before adding the SearchListener — the engine caches it on search start,
    // and without this the listener's hasQuery()=false guard would silence onResultsUpdate.
    final String cachedQuery = SearchEngine.INSTANCE.getCachedSearchBarQuery();
    if (!TextUtils.isEmpty(cachedQuery))
      mToolbarController.setQuerySilently(cachedQuery, false);

    final SearchResult[] cachedResults = SearchEngine.INSTANCE.getCachedResults();
    if (cachedResults != null)
    {
      mSearchAdapter.refreshData(cachedResults);
      mShownQuery = cachedQuery;
      if (sListState != null && TextUtils.equals(sListStateQuery, cachedQuery) && mResults.getLayoutManager() != null)
        mResults.getLayoutManager().onRestoreInstanceState(sListState);
      sListState = null;
      mSearchRunning = false;
      mToolbarController.showProgress(false);
      updateFrames();
      updateResultsPlaceholder();
      // Cached results already satisfy any pending restore request — consume it so the
      // mSearchEnabledObserver doesn't wipe the adapter and re-fire a fresh search.
      mSearchViewModel.clearPendingRequest();
    }
    else if (!TextUtils.isEmpty(cachedQuery))
    {
      // Search is in flight; results will land in onResultsUpdate.
      mSearchRunning = true;
      mRunningTimestamp = ADOPT_RUNNING_SEARCH;
      mRunningQuery = cachedQuery;
      mStableList.start(mSearchAdapter.shownKeys(), cachedQuery);
      updateFrames();
      updateResultsPlaceholder();
      mSearchViewModel.clearPendingRequest();
    }

    mSearchViewModel.getSearchPageLastState().observe(getViewLifecycleOwner(), mBottomSheetStateObserver);

    mAppBar = root.findViewById(R.id.app_bar);

    updateFrames();
    SearchEngine.INSTANCE.addListener(this);

    // Pre-warm tabs after the activity's critical path so the first sheet open is instant.
    // Idempotent — if the sheet opens before the post runs, setupTabsIfNeeded() fires from the
    // bottom-sheet observer instead and this no-ops.
    view.post(this::setupTabsIfNeeded);
  }

  private void setupTabsIfNeeded()
  {
    if (getView() == null)
      return;

    final boolean historyEnabled = Config.isSearchHistoryEnabled();
    if (mTabAdapter != null)
    {
      if (mTabAdapter.isHistoryEnabled() == historyEnabled)
        return;
      mPager.clearOnPageChangeListeners();
      mTabAdapter.destroy();
      mTabAdapter = null;
      // The nested-scrolling snapshot is keyed by (hasQuery, activeTab); the rebuilt pager reuses
      // those indices, so drop it or syncNestedScrollingState() would short-circuit and skip
      // re-enabling the new tab's RecyclerView.
      mNestedScrollingSyncedHasQuery = null;
      mNestedScrollingSyncedActiveTab = null;
    }
    UiUtils.showIf(historyEnabled, mTabLayout);

    final ViewPager pager = mPager;
    final TabAdapter tabAdapter = new TabAdapter(getChildFragmentManager(), pager, mTabLayout, historyEnabled);
    mTabAdapter = tabAdapter;
    pager.setOffscreenPageLimit(tabAdapter.getCount());
    pager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
      @Override
      public void onPageSelected(int position)
      {
        updateNestedScrollingForTab(tabAdapter, position);
      }
    });

    tabAdapter.setTabSelectedListener(tab -> {
      mToolbarController.deactivate();
      mSearchViewModel.notifyHistoryChanged();
    });
    pager.post(() -> updateNestedScrollingForTab(tabAdapter, pager.getCurrentItem()));

    // The tab fragments missed the initial inset dispatch — replay it now.
    if (mLastKnownInsets != null)
      dispatchInsetsToTabFragments(mLastKnownInsets);
  }

  @Override
  public void onViewStateRestored(@Nullable Bundle savedInstanceState)
  {
    super.onViewStateRestored(savedInstanceState);
    // Defensive: ensure no debounced search re-fires when cached results are still valid.
    // saveEnabled=false on mQuery + setQuerySilently() removing the watcher around setText
    // mean nothing is normally pending here, but the guard remains as a safety net.
    if (savedInstanceState != null && SearchEngine.INSTANCE.getCachedResults() != null)
      mSearchDebounceHandler.removeCallbacks(mDebouncedRunSearch);
    // VoltNav: the driver was typing when the screen was made again (day/night).
    if (savedInstanceState != null && savedInstanceState.getBoolean(KEY_TYPING))
      requireView().post(mToolbarController::activate);
  }

  @Override
  public void onSaveInstanceState(@NonNull Bundle outState)
  {
    super.onSaveInstanceState(outState);
    outState.putBoolean(KEY_TYPING, mTyping);
  }

  @Override
  public void onStart()
  {
    super.onStart();
    mToolbarController.attach(requireActivity());
    mSearchViewModel.getSearchEnabled().observe(getViewLifecycleOwner(), mSearchEnabledObserver);
    // LocationHelper.stop() notifies no listeners, so the my-position mode is the only signal that the
    // user switched location off from the map button.
    mMapButtonsViewModel.getMyPositionMode().observe(getViewLifecycleOwner(), mMyPositionModeObserver);
  }

  @Override
  public void onResume()
  {
    super.onResume();
    MwmApplication.from(requireContext()).getLocationHelper().addListener(mLocationListener);

    if (mTabAdapter != null)
      setupTabsIfNeeded();

    // onPause() stops the shimmer; if we are resuming mid-search with no results yet, restore it
    // so the results pane isn't blank until the next results callback arrives.
    if (mSearchRunning && mSearchAdapter.getItemCount() == 0 && mShimmerView != null)
    {
      UiUtils.show(mShimmerView);
      mShimmerView.startShimmer();
    }
  }

  @Override
  public void onPause()
  {
    MwmApplication.from(requireContext()).getLocationHelper().removeListener(mLocationListener);
    hideShimmer();
    mTyping = mToolbarController.hasFocus();
    super.onPause();
  }

  @Override
  public void onStop()
  {
    super.onStop();
    mToolbarController.detach();
  }

  @Override
  public void onDestroyView()
  {
    mSearchDebounceHandler.removeCallbacks(mDebouncedRunSearch);
    VoltSearchQuality.METER.left();
    SearchEngine.INSTANCE.removeListener(this);
    if (mPickerActionsAnimator != null)
      mPickerActionsAnimator.cancel();
    super.onDestroyView();
  }

  private int lastVisibleRow()
  {
    return mResults.getLayoutManager() instanceof LinearLayoutManager lm ? lm.findLastVisibleItemPosition()
                                                                         : RecyclerView.NO_POSITION;
  }

  private String getQuery()
  {
    return mToolbarController.getQuery();
  }

  private boolean isCategory()
  {
    return mToolbarController.isCategory();
  }

  void setQuery(String text, boolean isCategory)
  {
    mToolbarController.setQuery(text, isCategory);
  }

  private boolean tryRecognizeHiddenCommand(@NonNull String query)
  {
    // VoltNav: hidden test commands exist only in debug builds (privacy audit P2).
    if (!fr.hexoria.volt.app.VoltDevTools.getEnabled())
      return false;
    for (HiddenCommand command : getHiddenCommands())
    {
      if (command.execute(query))
        return true;
    }

    return false;
  }

  @NonNull
  private List<HiddenCommand> getHiddenCommands()
  {
    if (mHiddenCommands.isEmpty())
    {
      mHiddenCommands.addAll(Arrays.asList(
          new BadStorageCommand("?emulateBadStorage", requireContext()), new JavaCrashCommand("?emulateJavaCrash"),
          new NativeCrashCommand("?emulateNativeCrash"), new PushTokenCommand("?pushToken")));
    }

    return mHiddenCommands;
  }

  void showSingleResultOnMap(@NonNull SearchResult result, int resultIndex)
  {
    VoltSearchQuality.METER.chosen(resultIndex + 1);
    final String query = getQuery();
    if (Config.isSearchHistoryEnabled())
    {
      SearchRecents.add(query, requireContext());
      mSearchViewModel.notifyHistoryChanged();
    }
    SearchEngine.INSTANCE.setQuery(query);
    if (mResults.getLayoutManager() != null)
    {
      sListState = mResults.getLayoutManager().onSaveInstanceState();
      sListStateQuery = query;
    }
    mToolbarController.deactivate();

    // Commit the pending route pick directly instead of opening a place page that asks the user to
    // confirm the choice they just made. An append pick also moves the current finish into the stops.
    final RoutingController controller = RoutingController.get();
    if (controller.isWaitingPoiPick())
    {
      // Pass an unnamed result through with an empty title: the route point then shows the feature type
      // once, instead of repeating it as its own subtitle.
      final String subtitle = result.description == null ? "" : result.description.localizedFeatureType;
      controller.onPoiSelected(
          MapObject.createMapObject(MapObject.SEARCH, result.name, subtitle, result.lat, result.lon));
      // Only a route build refits the viewport, and it needs both endpoints.
      if (controller.getStartPoint() == null || controller.getEndPoint() == null)
        Framework.nativeSetViewportCenter(result.lat, result.lon, PICKED_POINT_ZOOM);
      return;
    }

    // VoltNav: an online result is not in the core's results.
    if (mCoreResults != null && resultIndex >= mCoreResults.length)
    {
      VoltOnlineSearch.show(result);
      return;
    }
    // VoltNav: never another place than the row touched. The list can be older than the engine's last results
    // (typing corrections, narrowed rows): select by identity, else show the row's own place.
    if (!SearchEngine.INSTANCE.selectShownResult(resultIndex, result) && (result.lat != 0 || result.lon != 0))
      VoltOnlineSearch.show(result);
  }

  // VoltNav (A5): the result goes into the route as a stop; the controller then closes the search.
  void addResultAsStop(@NonNull SearchResult result)
  {
    if (!fr.hexoria.volt.app.search.VoltSearchResultActions.INSTANCE.canAddStop())
      return;
    final String query = getQuery();
    if (Config.isSearchHistoryEnabled())
    {
      SearchRecents.add(query, requireContext());
      mSearchViewModel.notifyHistoryChanged();
    }
    SearchEngine.INSTANCE.setQuery(query);
    final String subtitle = result.description == null ? "" : result.description.localizedFeatureType;
    final MapObject stop = MapObject.createMapObject(MapObject.SEARCH, result.name, subtitle, result.lat, result.lon);
    // VoltNav: without leaving the guidance.
    if (fr.hexoria.volt.app.VoltDriverStops.add(requireContext(), stop))
      ((app.organicmaps.MwmActivity) requireActivity()).onAddedStop();
    else
      RoutingController.get().addStop(stop);
  }

  private void onSearchEnd()
  {
    if (mSearchRunning && isAdded())
      updateSearchView();
  }

  private void updateSearchView()
  {
    mSearchRunning = false;
    mSearchThrottle.onSearchEnded();
    mToolbarController.showProgress(false);
    hideShimmer();
    updateFrames();
    updateResultsPlaceholder();
  }

  private void stopSearch()
  {
    mSearchDebounceHandler.removeCallbacks(mDebouncedRunSearch);
    mRunningQuery = null;
    mEndedQuery = null;
    SearchEngine.INSTANCE.cancel();
    updateSearchView();
  }

  private void runSearchDebounced()
  {
    updateResultsPlaceholder();
    mSearchDebounceHandler.removeCallbacks(mDebouncedRunSearch);
    mSearchDebounceHandler.postDelayed(mDebouncedRunSearch,
                                       fr.hexoria.volt.ev.search.SearchRefine.debounceMs(getQuery()));
  }

  private void runSearch()
  {
    final long delayMs = mSearchThrottle.delayBeforeStartMs(SystemClock.uptimeMillis());
    if (delayMs > 0)
    {
      mSearchDebounceHandler.removeCallbacks(mDebouncedRunSearch);
      mSearchDebounceHandler.postDelayed(mDebouncedRunSearch, delayMs);
      return;
    }

    // The previous search should be cancelled before the new one is started, since previous search
    // results are no longer needed.
    SearchEngine.INSTANCE.cancel();

    boolean hasLocation = mLastPosition.valid;
    double lat = mLastPosition.lat;
    double lon = mLastPosition.lon;

    // Fall back to the last known location if the fragment's listener hasn't received a fix yet.
    if (!hasLocation)
    {
      final Location saved = MwmApplication.from(requireContext()).getLocationHelper().getSavedLocation();
      if (saved != null)
      {
        hasLocation = true;
        lat = saved.getLatitude();
        lon = saved.getLongitude();
      }
    }

    final SearchRequest request = mSearchViewModel.getPendingRequest();
    // Locale applies only to this initial query; consume the request so later manual edits fall
    // back to the keyboard locale.
    String locale =
        (request != null && request.locale != null) ? request.locale : Language.getKeyboardLocale(requireContext());
    mSearchViewModel.clearPendingRequest();

    final String query = getQuery();
    final long timestamp = System.nanoTime();
    SearchEngine.INSTANCE.setQuery(query);
    boolean started = SearchEngine.INSTANCE.searchInteractive(query, isCategory(), locale, timestamp,
                                                              true /* isMapAndTable */, hasLocation, lat, lon);
    if (!started)
    {
      stopSearch();
      return;
    }

    VoltSearchQuality.METER.started(query.length());
    mSearchRunning = true;
    mRunningTimestamp = timestamp;
    mRunningQuery = query;
    // VoltNav: rows still shown after narrowing keep their place when the new results confirm them.
    mStableList.start(mSearchAdapter.shownKeys(), query);
    startOnline(query, hasLocation, lat, lon);
    mSearchThrottle.onSearchStarted(SystemClock.uptimeMillis());
    mToolbarController.showProgress(true);
    updateResultsPlaceholder();

    if (mSearchAdapter.getItemCount() == 0)
    {
      UiUtils.show(mShimmerView);
      mShimmerView.startShimmer();
    }

    updateFrames();
  }

  @Override
  public void onResultsUpdate(@NonNull SearchResult[] results, long timestamp)
  {
    if (!isAdded() || !mToolbarController.hasQuery())
      return;
    // Volt (FB-024): results of a replaced search, or of a text the user has since deleted or changed.
    if (mRunningTimestamp == ADOPT_RUNNING_SEARCH)
      mRunningTimestamp = timestamp;
    if (timestamp != mRunningTimestamp || !SearchThrottle.resultsFit(mRunningQuery, getQuery()))
      return;

    mShownQuery = mRunningQuery;
    VoltSearchQuality.METER.results(results.length);
    refreshSearchResults(results);
  }

  @Override
  public void onResultsEnd(long timestamp)
  {
    if (mRunningTimestamp == ADOPT_RUNNING_SEARCH)
      mRunningTimestamp = timestamp;
    if (timestamp != mRunningTimestamp)
      return;
    VoltSearchQuality.METER.ended();
    mEndedQuery = mRunningQuery;
    onSearchEnd();
    // VoltNav: the last batch is shown now, even within the first hold.
    final boolean shown = mRunningQuery != null && mRunningQuery.equals(mShownQuery) && mCoreResults != null;
    mStableList.local(shown ? VoltSlowChargers.visible(getContext(), mCoreResults) : new SearchResult[0], true);
  }

  /**
   * VoltNav: online first (docs/volt/ONLINE_SEARCH.md). When the user switched it on, the text goes to the service
   * with the local search, not after it: local rows show without waiting, online ones join by relevance.
   */
  private void startOnline(@NonNull String query, boolean hasLocation, double lat, double lon)
  {
    // Asked once; nothing leaves the phone before « Activer », which sends the search under way.
    if (VoltOnlineConsent.askIfDue(requireActivity(), query, RoutingController.get().isNavigating(), () -> {
          if (isAdded() && query.equals(getQuery()))
            startOnline(query, hasLocation, lat, lon);
        }))
      return;
    final long generation = mStableList.getGeneration();
    final Double atLat = hasLocation ? lat : null;
    final Double atLon = hasLocation ? lon : null;
    VoltOnlineSearch.onSearchStarted(requireContext(), query, atLat, atLon, online -> {
      if (!isAdded() || !query.equals(getQuery()))
        return kotlin.Unit.INSTANCE;
      if (!query.equals(mShownQuery))
      {
        // Online rows before any local one: the list now shows this text.
        mCoreResults = new SearchResult[0];
        mShownQuery = query;
      }
      hideShimmer();
      updateFrames();
      // Without duplicates; ignored if another search started meanwhile.
      mStableList.online(generation, online);
      return kotlin.Unit.INSTANCE;
    });
  }

  /** Volt (FB-024): hides results that no longer fit the text (deletion, other query) until the new ones come. */
  private void dropResultsNotFitting(@NonNull String query)
  {
    if (mShownQuery == null || SearchThrottle.resultsFit(mShownQuery, query))
      return;
    mShownQuery = null;
    mSearchAdapter.clear();
  }

  /** Volt (FB-024): runs the latest text at once if it is still waiting behind the throttle or the debounce. */
  private void flushPendingSearch()
  {
    final String query = getQuery();
    if (query.trim().isEmpty() || query.equals(mRunningQuery))
      return;
    mSearchDebounceHandler.removeCallbacks(mDebouncedRunSearch);
    mSearchThrottle.onSearchEnded();
    runSearch();
  }

  @Override
  public void onSearchCategorySelected(@Nullable String category)
  {
    if (Config.isSearchHistoryEnabled() && category != null)
    {
      SearchRecents.add(category.trim(), requireContext());
      mSearchViewModel.notifyHistoryChanged();
    }
    mToolbarController.setQuery(category, true);
    mToolbarController.deactivate();
    mSearchFragmentListener.onSearchClicked();
  }

  private void refreshSearchResults(@NonNull SearchResult[] results)
  {
    mCoreResults = results;
    mSearchRunning = true;
    updateFrames();
    mStableList.local(VoltSlowChargers.visible(getContext(), results), false);
    mToolbarController.showProgress(true);
  }

  public boolean onBackPressed()
  {
    if (mToolbarController.hasQuery())
    {
      mToolbarController.clear();
      return true;
    }

    mToolbarController.deactivate();

    return false;
  }

  public void setRecyclerScrollListener(RecyclerView recycler)
  {
    recycler.addOnScrollListener(mRecyclerListener);
    if (mTabAdapter != null)
      updateNestedScrollingForTab(mTabAdapter, mPager.getCurrentItem());
  }

  private void updateNestedScrollingForTab(@NonNull TabAdapter tabAdapter, int selectedPosition)
  {
    // Replay the last known insets to any tab fragment views that are now attached.
    // This handles the timing gap where ViewPager creates fragment views lazily,
    // after the initial window-insets dispatch has already completed.
    if (mLastKnownInsets != null)
      dispatchInsetsToTabFragments(mLastKnownInsets);

    updateAllRecyclerBottomPadding();

    syncNestedScrollingState();
  }

  /**
   * Ensures exactly one RecyclerView participates in nested scrolling at any time so
   * BottomSheetBehavior.findScrollingChild() always resolves to the visible list.
   *
   * - In search mode (hasQuery): enable results RV, disable all tab RVs.
   * - In tab mode (!hasQuery): disable results RV, enable only the active tab's RV.
   *
   * After updating flags, requestLayout() is called on the bottom sheet so
   * BottomSheetBehavior.onLayoutChild() re-runs findScrollingChild() and refreshes
   * its internal nestedScrollingChildRef before the next touch gesture.
   */
  private void syncNestedScrollingState()
  {
    final boolean hasQuery = mToolbarController.hasQuery();
    final int activeTab = mPager.getCurrentItem();

    // updateFrames() runs on every keystroke and every results batch — but the nested-scrolling
    // flags only flip on hasQuery / activeTab transitions, so cache the last pair and skip the
    // sheet requestLayout() when nothing changed.
    if (mNestedScrollingSyncedHasQuery != null && mNestedScrollingSyncedActiveTab != null
        && hasQuery == mNestedScrollingSyncedHasQuery && activeTab == mNestedScrollingSyncedActiveTab)
      return;
    mNestedScrollingSyncedHasQuery = hasQuery;
    mNestedScrollingSyncedActiveTab = activeTab;

    if (mResults != null)
      ViewCompat.setNestedScrollingEnabled(mResults, hasQuery);

    if (mTabAdapter != null)
    {
      for (int i = 0; i < mTabAdapter.getCount(); i++)
      {
        Fragment f = mTabAdapter.getItem(i);
        if (f == null || f.getView() == null)
          continue;
        RecyclerView rv = f.getView().findViewById(R.id.recycler);
        if (rv != null)
          ViewCompat.setNestedScrollingEnabled(rv, !hasQuery && i == activeTab);
      }
    }

    View bottomSheet = getBottomSheetContainer();
    if (bottomSheet != null)
      bottomSheet.requestLayout();
  }

  private void updateAllRecyclerBottomPadding()
  {
    int padding = mNavH + mExpandedOffset;
    if (mResults != null)
      mResults.setPadding(mResults.getPaddingLeft(), mResults.getPaddingTop(), mResults.getPaddingRight(), padding);
    if (mTabAdapter == null)
      return;
    for (int i = 0; i < mTabAdapter.getCount(); i++)
    {
      Fragment f = mTabAdapter.getItem(i);
      if (f == null || f.getView() == null)
        continue;
      RecyclerView rv = f.getView().findViewById(R.id.recycler);
      if (rv != null)
        rv.setPadding(rv.getPaddingLeft(), rv.getPaddingTop(), rv.getPaddingRight(), padding);
    }
  }

  private void dispatchInsetsToTabFragments(@NonNull WindowInsetsCompat insets)
  {
    if (mTabAdapter == null)
      return;
    for (int i = 0; i < mTabAdapter.getCount(); i++)
    {
      Fragment f = mTabAdapter.getItem(i);
      if (f != null && f.getView() != null)
        ViewCompat.dispatchApplyWindowInsets(f.getView(), insets);
    }
  }

  /**
   * Returns the BottomSheet container view (search_page_container) that has
   * the BottomSheetBehavior attached, or null if not found.
   */
  @Nullable
  private View getBottomSheetContainer()
  {
    View view = getView();
    if (view == null)
      return null;
    ViewGroup parent = (ViewGroup) view.getParent();
    while (parent != null)
    {
      if (parent.getId() == R.id.search_page_container)
        return parent;
      if (parent.getParent() instanceof ViewGroup)
        parent = (ViewGroup) parent.getParent();
      else
        break;
    }
    return null;
  }

  @NonNull
  public SearchToolbarController requireController()
  {
    return mToolbarController;
  }

  public void activateToolbar()
  {
    mToolbarController.activate();
  }

  interface SearchFragmentListener
  {
    void onSearchClicked();
    // The "search" action on the keyboard: the sheet is minimized to show the results on the map.
    void onQuerySubmitted();
    void closeSearch();
    void onChooseOnMapClicked();
  }

  private static class LastPosition
  {
    double lat;
    double lon;
    boolean valid;

    public void set(double lat, double lon)
    {
      this.lat = lat;
      this.lon = lon;
      valid = true;
    }
  }

  private static class BadStorageCommand extends HiddenCommand.BaseHiddenCommand
  {
    @NonNull
    Context mContext;

    BadStorageCommand(@NonNull String command, @NonNull Context context)
    {
      super(command);
      mContext = context;
    }

    @Override
    void executeInternal()
    {
      SharedPropertiesUtils.setShouldShowEmulateBadStorageSetting(true);
    }
  }

  private static class JavaCrashCommand extends HiddenCommand.BaseHiddenCommand
  {
    JavaCrashCommand(@NonNull String command)
    {
      super(command);
    }

    @Override
    void executeInternal()
    {
      throw new RuntimeException("Diagnostic java crash!");
    }
  }

  private static class NativeCrashCommand extends HiddenCommand.BaseHiddenCommand
  {
    NativeCrashCommand(@NonNull String command)
    {
      super(command);
    }

    @Override
    void executeInternal()
    {
      Framework.nativeMakeCrash();
    }
  }

  private static class PushTokenCommand extends HiddenCommand.BaseHiddenCommand
  {
    PushTokenCommand(@NonNull String command)
    {
      super(command);
    }

    @Override
    void executeInternal()
    {}
  }

  private class ToolbarController extends SearchToolbarController
  {
    public ToolbarController(View root)
    {
      super(root, SearchFragment.this.requireActivity());
      ViewCompat.setOnApplyWindowInsetsListener(getToolbar(), null);
      root.findViewById(R.id.close_search).setOnClickListener(v -> mSearchFragmentListener.closeSearch());
    }

    @Override
    public void setQuery(CharSequence query)
    {
      super.setQuery(query);
      if (!TextUtils.isEmpty(query))
      {
        deactivate();
        mSearchFragmentListener.onSearchClicked();
      }
    }

    @Override
    protected void onTextChanged(String query)
    {
      if (!isAdded())
        return;
      VoltOnlineSearch.cancel();
      // VoltNav (A5): a town whose map is missing is still found by the national index; offer its map.
      if (mMissingMap != null)
        mMissingMap.update(fr.hexoria.volt.ev.search.SearchRefine.significantChars(query)
                                   < fr.hexoria.volt.ev.search.SearchRefine.MIN_ENGINE_CHARS
                               ? null
                               : query);

      mSearchViewModel.setCurrentToolbarCategorical(isCategory());

      if (query.trim().isEmpty())
      {
        mSearchAdapter.clear();
        mShownQuery = null;
        stopSearch();
        return;
      }

      // VoltNav (A5): one letter is not searched (seconds over the whole map for little); the history and the
      // favourites tabs stay up instead. Two letters already find BK, WC, A1, CHU.
      if (fr.hexoria.volt.ev.search.SearchRefine.significantChars(query)
              < fr.hexoria.volt.ev.search.SearchRefine.MIN_ENGINE_CHARS
          && !query.startsWith("?"))
      {
        mSearchAdapter.clear();
        mShownQuery = null;
        stopSearch();
        UiUtils.hide(mResultsFrame);
        UiUtils.show(mTabFrame, mPager);
        return;
      }

      dropResultsNotFitting(query);
      // VoltNav (A5): the rows of the shorter text that no longer fit go at once, before the engine answers.
      if (mShownQuery != null)
        mSearchAdapter.narrowTo(query);

      if (tryRecognizeHiddenCommand(query))
      {
        mSearchAdapter.clear();
        stopSearch();
        requireActivity().onBackPressed();
        return;
      }

      // updateFrames() only runs once the debounced search fires, too late to hide the shortcuts.
      // Only the first character matters: the rows are gone by the second.
      if (mPickerActionsShown)
        updatePickerRows();

      runSearchDebounced();
    }

    @Override
    protected boolean onStartSearchClick()
    {
      // Volt (FB-024): the submitted text is searched now, never the shorter text that was still running.
      flushPendingSearch();
      if (Config.isSearchHistoryEnabled())
      {
        SearchRecents.add(getQuery(), requireContext());
        mSearchViewModel.notifyHistoryChanged();
      }
      deactivate();
      mSearchFragmentListener.onQuerySubmitted();
      // During navigation the map follows the current position, so the viewport is not overridden;
      // the results are still drawn as marks on the map.
      if (!RoutingController.get().isNavigating())
        SearchEngine.INSTANCE.updateViewportWithLastResults();
      return true;
    }

    @Override
    protected int getVoiceInputPrompt()
    {
      return R.string.search_map;
    }

    @Override
    protected void startVoiceRecognition(Intent intent)
    {
      startVoiceRecognitionForResult.launch(intent);
    }

    @Override
    protected boolean supportsVoiceSearch()
    {
      return true;
    }

    @Override
    protected boolean showBackButton()
    {
      return false;
    }

    @Override
    public void onUpClick()
    {
      requireActivity().onBackPressed();
    }
  }
}
