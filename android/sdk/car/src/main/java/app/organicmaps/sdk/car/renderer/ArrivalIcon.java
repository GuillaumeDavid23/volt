package app.organicmaps.sdk.car.renderer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import app.organicmaps.sdk.car.R;
import java.util.Objects;

/// Volt: the battery planned at the destination: a place with a bolt, and a gauge under it that follows the level.
/// The same on the phone and in the car.
public final class ArrivalIcon extends Drawable
{
  private static final float GRID = 24;
  private static final float GAUGE_LEFT = 3;
  private static final float GAUGE_TOP = 21.5f;
  private static final float GAUGE_WIDTH = 18;
  private static final float GAUGE_HEIGHT = 2;

  private final Drawable mPin;
  private final Paint mGauge = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final int mSize;
  private final float mGaugeWidth;

  public ArrivalIcon(@NonNull Context context, double levelPercent)
  {
    mPin = Objects.requireNonNull(ContextCompat.getDrawable(context, R.drawable.ic_volt_arrival_pin)).mutate();
    mSize = mPin.getIntrinsicWidth();
    // Never thinner than its round ends: a small level is still a level.
    mGaugeWidth = (float) Math.max(GAUGE_HEIGHT, GAUGE_WIDTH * Math.min(100, levelPercent) / 100);
    mGauge.setColor(Color.WHITE);
  }

  @Override
  public void draw(@NonNull Canvas canvas)
  {
    mPin.draw(canvas);
    final Rect bounds = getBounds();
    canvas.save();
    canvas.translate(bounds.left, bounds.top);
    canvas.scale(bounds.width() / GRID, bounds.height() / GRID);
    canvas.drawRoundRect(GAUGE_LEFT, GAUGE_TOP, GAUGE_LEFT + mGaugeWidth, GAUGE_TOP + GAUGE_HEIGHT, 1, 1, mGauge);
    canvas.restore();
  }

  @Override
  protected void onBoundsChange(@NonNull Rect bounds)
  {
    mPin.setBounds(bounds);
  }

  @Override
  public void setTintList(@Nullable ColorStateList tint)
  {
    mPin.setTintList(tint);
    mGauge.setColor(tint == null ? Color.WHITE : tint.getDefaultColor());
    invalidateSelf();
  }

  @Override
  public int getIntrinsicWidth()
  {
    return mSize;
  }

  @Override
  public int getIntrinsicHeight()
  {
    return mSize;
  }

  @Override
  public void setAlpha(int alpha)
  {}

  @Override
  public void setColorFilter(@Nullable ColorFilter colorFilter)
  {}

  @Override
  public int getOpacity()
  {
    return PixelFormat.TRANSLUCENT;
  }
}
