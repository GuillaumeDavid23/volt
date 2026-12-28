package app.organicmaps.sdk.car.renderer;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/// Volt: draws a FoldedTrip: "32 min  10:52" and the battery on arrival.
public final class FoldedTripView extends LinearLayout
{
  private final TextView mRemaining;
  private final TextView mArrival;
  private final TripBadgeView mBattery;
  @Nullable
  private FoldedTrip mTrip;

  public FoldedTripView(@NonNull Context context, @Nullable AttributeSet attrs)
  {
    super(context, attrs);
    setGravity(Gravity.CENTER_VERTICAL);
    setMinimumHeight(dp(48));
    setPadding(dp(16), 0, dp(16), 0);
    mRemaining = addText("sans-serif-medium");
    mArrival = addText("sans-serif");
    ((LayoutParams) mArrival.getLayoutParams()).leftMargin = dp(14);
    mBattery = new TripBadgeView(context, null);
    addView(mBattery, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    setVisibility(GONE);
  }

  public void setTrip(@Nullable FoldedTrip trip)
  {
    if (trip != null && trip.equals(mTrip))
      return;
    mTrip = trip;
    setVisibility(trip == null ? GONE : VISIBLE);
    if (trip == null)
      return;
    final GradientDrawable card = new GradientDrawable();
    card.setCornerRadius(dp(16));
    card.setColor(trip.dark() ? TripBadgeView.CARD_DARK : TripBadgeView.CARD_LIGHT);
    setBackground(card);
    mRemaining.setText(trip.remaining());
    mRemaining.setTextColor(trip.dark() ? 0xFFFFFFFF : 0xFF12181F);
    mArrival.setText(trip.arrival());
    mArrival.setTextColor(trip.dark() ? 0xFFC3CBD5 : 0xFF4A5563);
    mBattery.setBadge(trip.battery());
    // On this card already.
    mBattery.setBackground(null);
    mBattery.setPadding(dp(14), 0, 0, 0);
  }

  @NonNull
  private TextView addText(@NonNull String font)
  {
    final TextView text = new TextView(getContext());
    text.setTypeface(Typeface.create(font, Typeface.NORMAL));
    text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
    text.setSingleLine();
    addView(text, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    return text;
  }

  private int dp(int value)
  {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
