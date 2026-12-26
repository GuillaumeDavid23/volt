package app.organicmaps.car.junction;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import androidx.annotation.NonNull;
import fr.hexoria.volt.ev.nav.junction.JunctionCanvas;

/// Volt: the junction view on an Android canvas, for the phone and for the car screen. Keep one per view: it reuses its
/// objects from one frame to the next.
public final class VoltJunctionCanvas implements JunctionCanvas
{
  private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path mPath = new Path();
  private final Matrix mMatrix = new Matrix();
  private final float[] mValues = new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1};
  private Canvas mCanvas;

  public VoltJunctionCanvas()
  {
    mPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
  }

  @NonNull
  public VoltJunctionCanvas on(@NonNull Canvas canvas)
  {
    mCanvas = canvas;
    return this;
  }

  private Paint fill(int color)
  {
    mPaint.setShader(null);
    mPaint.setStyle(Paint.Style.FILL);
    mPaint.setColor(color);
    return mPaint;
  }

  @Override
  public void polygon(@NonNull float[] xy, int count, int color)
  {
    mPath.rewind();
    mPath.moveTo(xy[0], xy[1]);
    for (int i = 1; i < count; ++i)
      mPath.lineTo(xy[2 * i], xy[2 * i + 1]);
    mPath.close();
    mCanvas.drawPath(mPath, fill(color));
  }

  @Override
  public void verticalGradient(float top, float bottom, int from, int to)
  {
    if (bottom <= top)
      return;
    final Paint paint = fill(Color.BLACK);
    paint.setShader(new LinearGradient(0, top, 0, bottom, from, to, Shader.TileMode.CLAMP));
    mCanvas.drawRect(-mCanvas.getWidth(), top, 2 * mCanvas.getWidth(), bottom, paint);
  }

  @Override
  public void glow(float x, float y, float radius, int color)
  {
    if (radius <= 0)
      return;
    final Paint paint = fill(Color.BLACK);
    paint.setShader(new RadialGradient(x, y, radius, color, color & 0xFFFFFF, Shader.TileMode.CLAMP));
    mCanvas.drawCircle(x, y, radius, paint);
  }

  @Override
  public void ellipse(float x, float y, float rx, float ry, int color)
  {
    mCanvas.drawOval(x - rx, y - ry, x + rx, y + ry, fill(color));
  }

  @Override
  public void transform(float a, float b, float c, float d, float e, float f)
  {
    mValues[Matrix.MSCALE_X] = a;
    mValues[Matrix.MSKEW_Y] = b;
    mValues[Matrix.MSKEW_X] = c;
    mValues[Matrix.MSCALE_Y] = d;
    mValues[Matrix.MTRANS_X] = e;
    mValues[Matrix.MTRANS_Y] = f;
    mMatrix.setValues(mValues);
    mCanvas.save();
    mCanvas.concat(mMatrix);
  }

  @Override
  public void restore()
  {
    mCanvas.restore();
  }

  @Override
  public void roundRect(float x, float y, float w, float h, float radius, float stroke, int color)
  {
    final Paint paint = fill(color);
    if (stroke > 0)
    {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(stroke);
    }
    mCanvas.drawRoundRect(x, y, x + w, y + h, radius, radius, paint);
  }

  @Override
  public void text(@NonNull String text, float x, float y, float size, int color)
  {
    final Paint paint = fill(color);
    paint.setTextSize(size);
    mCanvas.drawText(text, x, y, paint);
  }

  @Override
  public float textWidth(@NonNull String text, float size)
  {
    mPaint.setTextSize(size);
    return mPaint.measureText(text);
  }
}
