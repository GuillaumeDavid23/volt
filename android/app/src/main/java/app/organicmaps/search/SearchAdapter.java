package app.organicmaps.search;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;
import app.organicmaps.R;
import app.organicmaps.sdk.search.SearchResult;
import app.organicmaps.util.Graphics;
import app.organicmaps.util.ThemeUtils;
import app.organicmaps.util.UiUtils;
import fr.hexoria.volt.app.search.VoltSearchList;
import fr.hexoria.volt.app.search.VoltSearchResultRow;
import fr.hexoria.volt.ev.search.ResultRow;
import fr.hexoria.volt.ev.search.ResultSource;
import java.util.List;

class SearchAdapter extends RecyclerView.Adapter<SearchAdapter.SearchDataViewHolder>
{
  private final SearchFragment mSearchFragment;
  @Nullable
  private SearchResult[] mResults;
  // VoltNav: engine position of each row once the list was narrowed while typing; null = rows in engine order.
  @Nullable
  private int[] mEngineOrder;
  // VoltNav: rows that came from the online complement (VoltSearchList), and the engine's latest results, to give a
  // click the engine position of the row touched rather than the position it had when it was bound.
  @Nullable
  private boolean[] mOnline;
  @Nullable
  private SearchResult[] mCore;

  static abstract class SearchDataViewHolder extends RecyclerView.ViewHolder
  {
    SearchDataViewHolder(@NonNull View itemView)
    {
      super(itemView);
    }

    abstract void bind(@NonNull SearchResult result, int position);
  }

  private static abstract class BaseResultViewHolder extends SearchDataViewHolder
  {
    SearchResult mResult;
    // Position within search results
    int mOrder;

    BaseResultViewHolder(@NonNull View view)
    {
      super(view);
      if (view instanceof TextView)
      {
        int tintAttr = getTintAttr();
        if (tintAttr != 0)
          Graphics.tint((TextView) view, tintAttr);
      }
      view.setOnClickListener(v -> processClick(mResult, mOrder));
    }

    @Override
    void bind(@NonNull SearchResult result, int order)
    {
      mResult = result;
      mOrder = order;
      final TextView titleView = getTitleView();

      if (titleView != null)
        titleView.setText(mResult.getFormattedTitle(titleView.getContext()));
    }

    @AttrRes
    int getTintAttr()
    {
      return androidx.appcompat.R.attr.colorAccent;
    }

    abstract TextView getTitleView();

    abstract void processClick(SearchResult result, int order);
  }

  private class SuggestViewHolder extends BaseResultViewHolder
  {
    SuggestViewHolder(@NonNull View view)
    {
      super(view);
    }

    @Override
    TextView getTitleView()
    {
      return (TextView) itemView;
    }

    @Override
    void processClick(SearchResult result, int order)
    {
      mSearchFragment.setQuery(result.suggestion, result.type == SearchResult.TYPE_PURE_SUGGEST);
    }
  }

  private class ResultViewHolder extends BaseResultViewHolder
  {
    @NonNull
    final View mFrame;
    @NonNull
    final TextView mName;
    @NonNull
    final TextView mOpen;
    @NonNull
    final TextView mDescription;
    @NonNull
    final TextView mRegion;
    @NonNull
    final TextView mDistance;
    @NonNull
    final ImageView mIcon;

    @Override
    int getTintAttr()
    {
      return 0;
    }

    ResultViewHolder(@NonNull View view)
    {
      super(view);
      mFrame = view;
      mName = view.findViewById(R.id.title);
      mOpen = view.findViewById(R.id.open);
      mDescription = view.findViewById(R.id.description);
      mRegion = view.findViewById(R.id.region);
      mDistance = view.findViewById(R.id.distance);
      mIcon = view.findViewById(R.id.volt_result_icon);
    }

    @Override
    TextView getTitleView()
    {
      return mName;
    }

    @Override
    void bind(@NonNull SearchResult result, int order)
    {
      super.bind(result, order);
      setBackground();
      // VoltNav (A5): long press = add as a stop, or the other places of the same name.
      mFrame.setOnLongClickListener(
          v
          -> fr.hexoria.volt.app.search.VoltSearchResultActions.INSTANCE.show(
              v, mResult.name,
              () -> mSearchFragment.addResultAsStop(mResult), name -> mSearchFragment.setQuery(name, false)));

      formatOpeningHours(mResult);
      UiUtils.setTextAndHideIfEmpty(mDescription, mResult.description.description);
      mRegion.setText(mResult.getFormattedAddress(mRegion.getContext()));
      UiUtils.setTextAndHideIfEmpty(mDistance, mResult.description.distance.toString(mFrame.getContext()));
      // VoltNav (A3): hexagonal badge for car chargers, category glyph otherwise; Volt state colors above.
      VoltSearchResultRow.bindIcon(mIcon, mResult.description.localizedFeatureType);
    }

    private void formatOpeningHours(SearchResult result)
    {
      final Resources resources = mSearchFragment.getResources();

      switch (result.description.openNow)
      {
      case SearchResult.OPEN_NOW_YES ->
      {
        if (result.description.minutesUntilClosed < 60) // less than 1 hour
        {
          final String time = result.description.minutesUntilClosed + " " + resources.getString(R.string.minute);
          final String string = resources.getString(R.string.closes_in, time);

          UiUtils.setTextAndShow(mOpen, string);
          mOpen.setTextColor(ContextCompat.getColor(mSearchFragment.getContext(), R.color.volt_warning));
        }
        else
        {
          UiUtils.setTextAndShow(mOpen, resources.getString(R.string.editor_time_open));
          mOpen.setTextColor(ContextCompat.getColor(mSearchFragment.getContext(), R.color.volt_success));
        }
      }
      case SearchResult.OPEN_NOW_NO ->
      {
        if (result.description.minutesUntilOpen < 60) // less than 1 hour
        {
          final String time = result.description.minutesUntilOpen + " " + resources.getString(R.string.minute);
          final String string = resources.getString(R.string.opens_in, time);

          UiUtils.setTextAndShow(mOpen, string);
          mOpen.setTextColor(ContextCompat.getColor(mSearchFragment.getContext(), R.color.volt_warning));
        }
        else
        {
          UiUtils.setTextAndShow(mOpen, resources.getString(R.string.closed));
          mOpen.setTextColor(ContextCompat.getColor(mSearchFragment.getContext(), R.color.volt_danger));
        }
      }
      default -> UiUtils.hide(mOpen);
      }
    }

    private void setBackground()
    {
      final Context context = mSearchFragment.requireActivity();
      final int itemBg = ThemeUtils.getResource(context, R.attr.clickableBackground);
      mFrame.setBackgroundResource(itemBg);
    }

    @Override
    void processClick(SearchResult result, int order)
    {
      mSearchFragment.showSingleResultOnMap(result, orderOf(result, getBindingAdapterPosition(), order));
    }
  }

  SearchAdapter(SearchFragment fragment)
  {
    mSearchFragment = fragment;
  }

  @NonNull
  @Override
  public SearchDataViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType)
  {
    final LayoutInflater inflater = LayoutInflater.from(parent.getContext());

    return switch (viewType)
    {
      case SearchResult.TYPE_SUGGEST, SearchResult.TYPE_PURE_SUGGEST ->
        new SuggestViewHolder(inflater.inflate(R.layout.item_search_suggest, parent, false));
      case SearchResult.TYPE_RESULT ->
        new ResultViewHolder(inflater.inflate(R.layout.item_search_result, parent, false));
      default -> throw new IllegalArgumentException("Unhandled view type given");
    };
  }

  @Override
  public void onBindViewHolder(@NonNull SearchDataViewHolder holder, int position)
  {
    holder.bind(mResults[position], mEngineOrder == null ? position : mEngineOrder[position]);
  }

  @Override
  public int getItemViewType(int position)
  {
    return mResults[position].type;
  }

  @Override
  public long getItemId(int position)
  {
    return position;
  }

  @Override
  public int getItemCount()
  {
    int res = 0;
    if (mResults == null)
      return res;

    res += mResults.length;
    return res;
  }

  public void clear()
  {
    refreshData(null);
  }

  void refreshData(@Nullable SearchResult[] results)
  {
    mResults = results;
    mEngineOrder = null;
    mOnline = null;
    mCore = results;
    notifyDataSetChanged();
  }

  /**
   * VoltNav: shows the rows of the stable list (VoltSearchList). Only the rows that changed are rebound, so rows
   * already read do not flash, and an inserted row comes in below them.
   */
  void submit(@NonNull List<ResultRow<SearchResult>> rows, @Nullable SearchResult[] core)
  {
    final SearchResult[] old = mResults == null ? new SearchResult[0] : mResults;
    final SearchResult[] next = new SearchResult[rows.size()];
    final boolean[] online = new boolean[rows.size()];
    // Worked out once a row: the comparison below asks for every pair of rows.
    final String[] oldKeys = new String[old.length];
    final String[] nextKeys = new String[rows.size()];
    for (int i = 0; i < old.length; i++)
      oldKeys[i] = VoltSearchList.key(old[i]);
    for (int i = 0; i < next.length; i++)
    {
      next[i] = rows.get(i).getPayload();
      nextKeys[i] = rows.get(i).getKey();
      online[i] = rows.get(i).getSource() == ResultSource.ONLINE;
    }
    final DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
      @Override
      public int getOldListSize()
      {
        return old.length;
      }

      @Override
      public int getNewListSize()
      {
        return next.length;
      }

      @Override
      public boolean areItemsTheSame(int o, int n)
      {
        return oldKeys[o].equals(nextKeys[n]);
      }

      @Override
      public boolean areContentsTheSame(int o, int n)
      {
        return old[o] == next[n];
      }
    });
    mResults = next;
    mEngineOrder = null;
    mOnline = online;
    mCore = core;
    diff.dispatchUpdatesTo(this);
  }

  /** Stable keys of the rows shown, to keep them when the next search starts (narrowed text). */
  @NonNull
  java.util.Set<String> shownKeys()
  {
    final java.util.Set<String> keys = new java.util.HashSet<>();
    if (mResults != null)
      for (SearchResult r : mResults)
        keys.add(VoltSearchList.key(r));
    return keys;
  }

  /**
   * Engine position of [result] now: past the engine's results for an online row (the core does not know it), its index
   * in the engine's latest results by identity, else the position it was bound with (the engine then matches by name
   * and position, SearchEngine.selectShownResult).
   */
  private int orderOf(@NonNull SearchResult result, int position, int bound)
  {
    if (mOnline != null && position >= 0 && position < mOnline.length && mOnline[position])
      return (mCore == null ? 0 : mCore.length) + position;
    if (mCore != null)
      for (int i = 0; i < mCore.length; i++)
        if (mCore[i] == result)
          return i;
    return bound;
  }

  /**
   * VoltNav: keeps the rows that still answer the text typed since they were found, in their order, until the
   * engine's results for that text replace them. A click still reaches the engine's result by its own position.
   */
  void narrowTo(@NonNull String query)
  {
    if (mResults == null || mResults.length == 0)
      return;
    final java.util.List<java.util.List<String>> rows = new java.util.ArrayList<>(mResults.length);
    for (SearchResult r : mResults)
    {
      final String type = r.description == null ? null : r.description.localizedFeatureType;
      final String address = r.description == null ? null : r.description.region;
      rows.add(java.util.Arrays.asList(r.name, r.suggestion, type, address));
    }
    final int[] keep = fr.hexoria.volt.ev.search.SearchRefine.keep(query, rows);
    if (keep == null)
      return;
    final SearchResult[] narrowed = new SearchResult[keep.length];
    final int[] order = new int[keep.length];
    for (int i = 0; i < keep.length; i++)
    {
      narrowed[i] = mResults[keep[i]];
      order[i] = mEngineOrder == null ? keep[i] : mEngineOrder[keep[i]];
    }
    if (mOnline != null)
    {
      final boolean[] online = new boolean[keep.length];
      for (int i = 0; i < keep.length; i++)
        online[i] = mOnline[keep[i]];
      mOnline = online;
    }
    mResults = narrowed;
    mEngineOrder = order;
    notifyDataSetChanged();
  }
}
