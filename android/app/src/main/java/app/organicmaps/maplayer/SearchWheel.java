package app.organicmaps.maplayer;

import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import app.organicmaps.R;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.search.SearchEngine;
import app.organicmaps.search.SearchPageViewModel;
import app.organicmaps.util.Graphics;
import app.organicmaps.util.UiUtils;

/// Volt: navigation search bar. A vertical pill of category shortcuts stays above the search button
/// while navigating (it replaces the circular wheel that had to be opened first). Tapping the active
/// category, or the search button, clears the results.
public class SearchWheel implements View.OnClickListener
{
  private final View mFrame;

  @Nullable
  private View mSearchLayout;
  private final ImageView mSearchButton;

  @NonNull
  private final View.OnClickListener mOnSearchPressedListener;
  @NonNull
  private final View.OnClickListener mOnSearchCanceledListener;
  private final MapButtonsViewModel mMapButtonsViewModel;
  private final SearchPageViewModel mSearchPageViewModel;

  public enum SearchOption
  {
    CHARGING(R.id.search_charging, R.drawable.ic_volt_charging, R.string.volt_category_charging),
    PARKING(R.id.search_parking, R.drawable.ic_volt_parking, R.string.category_parking),
    EAT(R.id.search_eat, R.drawable.ic_volt_food, R.string.category_eat);

    @IdRes
    private final int mResId;
    @DrawableRes
    private final int mDrawable;
    @StringRes
    private final int mQueryId;

    SearchOption(@IdRes int resId, @DrawableRes int drawable, @StringRes int queryId)
    {
      this.mResId = resId;
      this.mDrawable = drawable;
      this.mQueryId = queryId;
    }

    @Nullable
    public static SearchOption fromResId(@IdRes int resId)
    {
      for (SearchOption searchOption : SearchOption.values())
      {
        if (searchOption.mResId == resId)
          return searchOption;
      }
      return null;
    }
  }

  public SearchWheel(View frame, @NonNull View.OnClickListener onSearchPressedListener,
                     @NonNull View.OnClickListener onSearchCanceledListener, MapButtonsViewModel mapButtonsViewModel,
                     SearchPageViewModel searchPageViewModel)
  {
    mFrame = frame;
    mMapButtonsViewModel = mapButtonsViewModel;
    mSearchPageViewModel = searchPageViewModel;
    mOnSearchPressedListener = onSearchPressedListener;
    mOnSearchCanceledListener = onSearchCanceledListener;
    mSearchButton = mFrame.findViewById(R.id.btn_search);
    mSearchButton.setOnClickListener(this);
    initSearchLayout();
  }

  private boolean initSearchLayout()
  {
    if (mSearchLayout != null)
      return true;

    mSearchLayout = mFrame.findViewById(R.id.search_frame);
    if (mSearchLayout == null)
      return false;

    for (SearchOption searchOption : SearchOption.values())
      mSearchLayout.findViewById(searchOption.mResId).setOnClickListener(this);
    refreshOptions();
    return true;
  }

  public void show(boolean show)
  {
    UiUtils.showIf(show, mSearchButton);
    if (initSearchLayout())
      UiUtils.showIf(show, mSearchLayout);
  }

  public void reset()
  {
    resetSearchButtonImage();
    refreshOptions();
  }

  public void onResume()
  {
    if (mMapButtonsViewModel.getSearchOption().getValue() != null)
    {
      refreshSearchButtonImage();
      return;
    }

    final String query = SearchEngine.INSTANCE.getQuery();
    if (TextUtils.isEmpty(query))
    {
      resetSearchButtonImage();
      return;
    }

    if (RoutingController.get().isNavigating())
      refreshSearchButtonImage();
    else
      resetSearchButtonImage();
  }

  private void refreshOptions()
  {
    if (mSearchLayout == null)
      return;
    final SearchOption active = mMapButtonsViewModel.getSearchOption().getValue();
    for (SearchOption searchOption : SearchOption.values())
    {
      final ImageView button = mSearchLayout.findViewById(searchOption.mResId);
      final boolean isActive = searchOption == active;
      button.setSelected(isActive);
      // Volt: the charging shortcut always wears the energy green.
      final int tint = searchOption == SearchOption.CHARGING ? R.color.volt_energy
                                                             : (isActive ? R.color.volt_brand : R.color.volt_icon);
      ImageViewCompat.setImageTintList(button, ContextCompat.getColorStateList(button.getContext(), tint));
    }
  }

  private void resetSearchButtonImage()
  {
    mSearchButton.setImageDrawable(Graphics.tint(mSearchButton.getContext(), R.drawable.ic_volt_search));
  }

  private void refreshSearchButtonImage()
  {
    final SearchOption searchOption = mMapButtonsViewModel.getSearchOption().getValue();
    mSearchButton.setImageDrawable(Graphics.tint(
        mSearchButton.getContext(), searchOption == null ? R.drawable.ic_volt_p2ui_close : searchOption.mDrawable,
        androidx.appcompat.R.attr.colorAccent));
    refreshOptions();
  }

  @Override
  public void onClick(View v)
  {
    final int id = v.getId();
    if (id == R.id.btn_search)
    {
      onSearchButtonClick(v);
      return;
    }
    final SearchOption option = SearchOption.fromResId(id);
    if (option == null)
      return;
    if (option == mMapButtonsViewModel.getSearchOption().getValue())
      mOnSearchCanceledListener.onClick(v);
    else
      startSearch(option);
  }

  private void onSearchButtonClick(View v)
  {
    final Boolean searchEnabled = mSearchPageViewModel.getSearchEnabled().getValue();
    final boolean enabled = searchEnabled != null && searchEnabled;
    if (!RoutingController.get().isNavigating())
    {
      if (!enabled)
        showSearchInParent();
      else
        mOnSearchCanceledListener.onClick(v);
      return;
    }

    if (mMapButtonsViewModel.getSearchOption().getValue() != null
        || !TextUtils.isEmpty(SearchEngine.INSTANCE.getQuery()) || enabled)
    {
      mOnSearchCanceledListener.onClick(v);
      return;
    }

    showSearchInParent();
  }

  private void showSearchInParent()
  {
    mOnSearchPressedListener.onClick(mSearchButton);
    mMapButtonsViewModel.setSearchOption(null);
  }

  private void startSearch(SearchOption searchOption)
  {
    mMapButtonsViewModel.setSearchOption(searchOption);
    final String query = mFrame.getContext().getString(searchOption.mQueryId);
    // Category request from the navigation search bar.
    SearchEngine.INSTANCE.searchInteractive(mFrame.getContext(), query, true, System.nanoTime(), false);
    SearchEngine.INSTANCE.setQuery(query);
    refreshSearchButtonImage();
  }
}
