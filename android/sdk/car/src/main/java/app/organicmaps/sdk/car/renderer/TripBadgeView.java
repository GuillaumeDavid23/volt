package app.organicmaps.sdk.car.renderer;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/// Volt: draws a TripBadge as a small card, in the colors of the host's own.
public final class TripBadgeView extends TextView
{
  private static final int CARD_DARK = 0xFF1F242B;
  private static final int CARD_LIGHT = 0xFFFFFFFF;
  private static final int ICON_DP = 36;

  @Nullable
  private TripBadge mBadge;

  public TripBadgeView(@NonNull Context context, @Nullable AttributeSet attrs)
  {
    super(context, attrs);
    setGravity(Gravity.CENTER_VERTICAL);
    setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
    setSingleLine();
    setMinHeight(dp(48));
    setPadding(dp(12), 0, dp(16), 0);
    setCompoundDrawablePadding(dp(8));
    setVisibility(GONE);
  }

  public void setBadge(@Nullable TripBadge badge)
  {
    if (badge != null && badge.equals(mBadge))
      return;
    mBadge = badge;
    setVisibility(badge == null ? GONE : VISIBLE);
    if (badge == null)
      return;
    final GradientDrawable card = new GradientDrawable();
    card.setCornerRadius(dp(16));
    card.setColor(badge.dark() ? CARD_DARK : CARD_LIGHT);
    setBackground(card);
    final TripBadgeIcon icon = new TripBadgeIcon(badge.kind(), badge.levelPercent(), badge.iconColor());
    icon.setBounds(0, 0, dp(ICON_DP), dp(ICON_DP));
    setCompoundDrawablesRelative(icon, null, null, null);
    setText(badge.text());
    setTextColor(badge.textColor());
  }

  @VisibleForTesting
  @Nullable
  public TripBadge getBadge()
  {
    return mBadge;
  }

  private int dp(int value)
  {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
