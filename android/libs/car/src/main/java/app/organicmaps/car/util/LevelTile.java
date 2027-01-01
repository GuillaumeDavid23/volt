package app.organicmaps.car.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import androidx.annotation.NonNull;
import androidx.car.app.model.CarIcon;
import androidx.core.graphics.drawable.IconCompat;
import fr.hexoria.volt.ev.ArrivalEstimate;

/// Volt: a battery level as a round gauge with its figure, on its own disc like the other tiles.
public final class LevelTile
{
  private static final int SIZE_PX = 256;
  private static final float STROKE = SIZE_PX * 0.09f;
  private static final int DISC = 0xFF20262E;
  private static final int TRACK = 0xFF475569;
  private static final int GREEN = 0xFF34D399;
  private static final int YELLOW = 0xFFFFC83D;
  private static final int RED = 0xFFFF7B72;
  private static final int CRITICAL_PERCENT = 5;

  private LevelTile() {}

  @NonNull
  public static CarIcon of(int percent)
  {
    return new CarIcon.Builder(IconCompat.createWithBitmap(draw(percent))).build();
  }

  @NonNull
  public static Bitmap draw(int percent)
  {
    final Bitmap bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888);
    final Canvas canvas = new Canvas(bitmap);
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final float center = SIZE_PX / 2f;
    paint.setColor(DISC);
    canvas.drawCircle(center, center, center, paint);

    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(STROKE);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setColor(TRACK);
    canvas.drawCircle(center, center, center - STROKE / 2, paint);
    paint.setColor(color(percent));
    canvas.drawArc(STROKE / 2, STROKE / 2, SIZE_PX - STROKE / 2, SIZE_PX - STROKE / 2, -90, 360f * percent / 100, false,
                   paint);

    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0xFFFFFFFF);
    paint.setTypeface(Typeface.DEFAULT_BOLD);
    paint.setTextAlign(Paint.Align.CENTER);
    // Three figures keep clear of the gauge.
    paint.setTextSize(SIZE_PX * (percent < 100 ? 0.44f : 0.34f));
    canvas.drawText(String.valueOf(percent), center, center - (paint.ascent() + paint.descent()) / 2, paint);
    return bitmap;
  }

  private static int color(int percent)
  {
    if (percent < CRITICAL_PERCENT)
      return RED;
    return percent < ArrivalEstimate.Companion.getLOW_ARRIVAL_SOC_PERCENT() ? YELLOW : GREEN;
  }
}
