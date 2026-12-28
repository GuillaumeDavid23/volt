package app.organicmaps.sdk.car.renderer;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.car.R;

/// Volt: draws a DrawnTrip.
public final class DrawnTripView extends LinearLayout
{
  private static final int CARD_DARK = 0xFF1F242B;
  private static final int CARD_LIGHT = 0xFFFFFFFF;

  @Nullable
  private DrawnTrip mTrip;

  public DrawnTripView(@NonNull Context context, @Nullable AttributeSet attrs)
  {
    super(context, attrs);
    setOrientation(VERTICAL);
    LayoutInflater.from(context).inflate(R.layout.volt_drawn_trip, this, true);
    this.<TextView>findViewById(R.id.volt_trip_arrival).setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
    setVisibility(GONE);
  }

  public void setTrip(@Nullable DrawnTrip trip)
  {
    if (trip != null && trip.equals(mTrip))
      return;
    mTrip = trip;
    setVisibility(trip == null ? GONE : VISIBLE);
    if (trip == null)
      return;
    final int main = trip.dark() ? 0xFFFFFFFF : 0xFF12181F;
    final int second = trip.dark() ? 0xFFC3CBD5 : 0xFF4A5563;
    final GradientDrawable card = new GradientDrawable();
    card.setCornerRadius(16 * getResources().getDisplayMetrics().density);
    card.setColor(trip.dark() ? CARD_DARK : CARD_LIGHT);
    setBackground(card);
    final DrawnTrip.Notice notice = trip.notice();
    findViewById(R.id.volt_trip_notice).setVisibility(notice == null ? View.GONE : View.VISIBLE);
    if (notice != null)
      setText(this, R.id.volt_trip_notice, notice.text(), notice.color());
    setText(this, R.id.volt_trip_arrival, trip.arrival(), main);
    setText(this, R.id.volt_trip_left, trip.left(), second);

    final LinearLayout batteries = findViewById(R.id.volt_trip_batteries);
    batteries.removeAllViews();
    final int visibility = trip.batteries().isEmpty() ? View.GONE : View.VISIBLE;
    batteries.setVisibility(visibility);
    final View divider = findViewById(R.id.volt_trip_divider);
    divider.setVisibility(visibility);
    divider.setBackgroundColor(second & 0x00FFFFFF | 0x59000000);
    // Two places take one line each: the card keeps its height.
    final boolean alone = trip.batteries().size() == 1;
    for (TripBadge battery : trip.batteries())
    {
      final View row = LayoutInflater.from(getContext())
                           .inflate(alone ? R.layout.volt_drawn_battery : R.layout.volt_drawn_battery_line, batteries,
                                    /* attachToRoot */ false);
      row.<ImageView>findViewById(R.id.volt_trip_battery_icon).setImageDrawable(battery.icon(getContext()));
      setText(row, R.id.volt_trip_battery_value, battery.text(), battery.textColor());
      setText(row, R.id.volt_trip_battery_label, battery.label(), second);
      batteries.addView(row);
    }
  }

  private static void setText(@NonNull View parent, int id, @NonNull String value, int color)
  {
    final TextView text = parent.findViewById(id);
    text.setText(value);
    text.setTextColor(color);
  }
}
