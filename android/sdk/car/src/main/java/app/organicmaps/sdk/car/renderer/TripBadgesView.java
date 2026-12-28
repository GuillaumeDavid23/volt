package app.organicmaps.sdk.car.renderer;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.car.R;
import java.util.List;

/// Volt: the battery at the destination, and at the next charge before it, in a card on the map beside the host's trip
/// card. As high as that card, and dark by day too, as the card of the turns.
public final class TripBadgesView extends LinearLayout
{
  private static final int CARD = 0xFF16191D;
  private static final int BORDER = 0xFF43474D;
  private static final int LABEL = 0xFFC3CBD5;
  // Measured on Google's template host: a trip card without a line of ours.
  private static final int HEIGHT_DP = 88;
  private static final int GAP_DP = 8;

  @NonNull
  private List<TripBadge> mBadges = List.of();

  public TripBadgesView(@NonNull Context context, @Nullable AttributeSet attrs)
  {
    super(context, attrs);
    setOrientation(VERTICAL);
    setGravity(Gravity.CENTER_VERTICAL);
    setMinimumHeight(dp(HEIGHT_DP));
    setPadding(dp(14), 0, dp(18), 0);
    final GradientDrawable card = new GradientDrawable();
    card.setCornerRadius(dp(20));
    card.setColor(CARD);
    card.setStroke(dp(1), BORDER);
    setBackground(card);
    setVisibility(GONE);
  }

  /// @param badges in the order of the road; empty hides the card.
  public void setBadges(@NonNull List<TripBadge> badges)
  {
    if (badges.equals(mBadges))
      return;
    mBadges = badges;
    setVisibility(badges.isEmpty() ? GONE : VISIBLE);
    removeAllViews();
    // Two places take one line each: the card keeps its height.
    final int layout = badges.size() == 1 ? R.layout.volt_trip_badge : R.layout.volt_trip_badge_line;
    for (TripBadge badge : badges)
    {
      final View row = LayoutInflater.from(getContext()).inflate(layout, this, /* attachToRoot */ false);
      row.<ImageView>findViewById(R.id.volt_trip_badge_icon).setImageDrawable(badge.icon(getContext()));
      setText(row, R.id.volt_trip_badge_value, badge.text(), badge.textColor());
      setText(row, R.id.volt_trip_badge_label, badge.label(), LABEL);
      addView(row);
    }
  }

  /// The height of the map that the badges take, with a gap above.
  static int coveredPx(int dpi)
  {
    return (HEIGHT_DP + GAP_DP) * dpi / DisplayMetrics.DENSITY_DEFAULT;
  }

  private int dp(int value)
  {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private static void setText(@NonNull View parent, int id, @NonNull String value, int color)
  {
    final TextView text = parent.findViewById(id);
    text.setText(value);
    text.setTextColor(color);
  }
}
