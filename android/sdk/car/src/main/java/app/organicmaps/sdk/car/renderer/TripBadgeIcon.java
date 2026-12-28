package app.organicmaps.sdk.car.renderer;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/// Volt: the icon of a TripBadge, on a grid of 24. Drawn by code because the battery fills with the level.
final class TripBadgeIcon extends Drawable
{
  private static final float GRID = 24;
  private static final float FULL_WIDTH = 13;
  private static final float MIN_WIDTH = 1.6f;

  @NonNull
  private final TripBadge.Kind mKind;
  private final float mFillWidth;
  private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path mBolt = new Path();

  TripBadgeIcon(@NonNull TripBadge.Kind kind, int levelPercent, @ColorInt int color)
  {
    mKind = kind;
    mFillWidth = Math.max(MIN_WIDTH, FULL_WIDTH * Math.min(100, levelPercent) / 100);
    mFill.setColor(color);
    mStroke.setColor(color);
    mStroke.setStyle(Paint.Style.STROKE);
    mStroke.setStrokeCap(Paint.Cap.ROUND);
    mBolt.moveTo(13, 2);
    mBolt.lineTo(4.5f, 13.5f);
    mBolt.lineTo(11, 13.5f);
    mBolt.lineTo(10, 22);
    mBolt.lineTo(19.5f, 9.5f);
    mBolt.lineTo(13, 9.5f);
    mBolt.close();
  }

  @Override
  public void draw(@NonNull Canvas canvas)
  {
    canvas.save();
    canvas.translate(getBounds().left, getBounds().top);
    canvas.scale(getBounds().width() / GRID, getBounds().height() / GRID);
    if (mKind == TripBadge.Kind.CHARGING_STOP)
      canvas.drawPath(mBolt, mFill);
    else
      drawArrival(canvas);
    canvas.restore();
  }

  private void drawArrival(@NonNull Canvas canvas)
  {
    mStroke.setStrokeWidth(2);
    canvas.drawRoundRect(1.2f, 12.2f, 19.8f, 22.6f, 2.6f, 2.6f, mStroke);
    canvas.drawRoundRect(20.9f, 15.4f, 22.9f, 19.4f, 1, 1, mFill);
    canvas.drawRoundRect(3.6f, 14.6f, 3.6f + mFillWidth, 20.2f, 0.8f, 0.8f, mFill);

    // The checkered flag, planted on the battery.
    mStroke.setStrokeWidth(1.8f);
    canvas.drawLine(8, 1.4f, 8, 11.2f, mStroke);
    for (int row = 0; row < 3; ++row)
      for (int column = row % 2; column < 3; column += 2)
        canvas.drawRect(8.9f + 3 * column, 1.4f + 2.6f * row, 11.9f + 3 * column, 4 + 2.6f * row, mFill);
    mStroke.setStrokeWidth(0.7f);
    canvas.drawRect(8.9f, 1.4f, 17.9f, 9.2f, mStroke);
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
