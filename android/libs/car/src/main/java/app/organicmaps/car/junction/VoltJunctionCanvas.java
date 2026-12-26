package app.organicmaps.car.junction;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.SparseArray;
import androidx.annotation.NonNull;
import fr.hexoria.volt.ev.nav.junction.JunctionCanvas;
import fr.hexoria.volt.ev.nav.junction.JunctionImage;
import java.util.Map;
import java.util.WeakHashMap;

/// Volt: the junction view on an Android canvas, for the phone and for the car screen. Keep one per view: it reuses its
/// objects from one frame to the next.
public final class VoltJunctionCanvas implements JunctionCanvas
{
  private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Path mPath = new Path();
  private final RectF mBox = new RectF();
  private final SparseArray<ColorFilter> mFilters = new SparseArray<>();
  private final Map<JunctionImage, BitmapShader> mShaders = new WeakHashMap<>();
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

  /// Both screens share the bitmaps: they are kept by the images themselves.
  private static Bitmap bitmapOf(JunctionImage image)
  {
    return (Bitmap) image.shared(
        pixels -> Bitmap.createBitmap(pixels, image.getWidth(), image.getHeight(), Bitmap.Config.ARGB_8888));
  }

  /// Not shared: a shader keeps its place on the screen, and the car draws from another thread.
  private BitmapShader shaderOf(JunctionImage image)
  {
    BitmapShader shader = mShaders.get(image);
    if (shader == null)
    {
      shader = new BitmapShader(bitmapOf(image), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
      mShaders.put(image, shader);
    }
    return shader;
  }

  private ColorFilter filterOf(int tint)
  {
    ColorFilter filter = mFilters.get(tint);
    if (filter == null)
    {
      filter = new PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_ATOP);
      mFilters.put(tint, filter);
    }
    return filter;
  }

  private Paint paint(int color)
  {
    mPaint.setShader(null);
    mPaint.setColorFilter(null);
    mPaint.setStyle(Paint.Style.FILL);
    mPaint.setColor(color);
    return mPaint;
  }

  @Override
  public void add(@NonNull float[] xy, int count)
  {
    mPath.moveTo(xy[0], xy[1]);
    for (int i = 1; i < count; ++i)
      mPath.lineTo(xy[2 * i], xy[2 * i + 1]);
    mPath.close();
  }

  @Override
  public void fill(int color)
  {
    mCanvas.drawPath(mPath, paint(color));
  }

  @Override
  public void texture(@NonNull JunctionImage image, @NonNull float[] toScreen, float top, float bottom, float alpha)
  {
    final BitmapShader shader = shaderOf(image);
    mMatrix.setValues(toScreen);
    shader.setLocalMatrix(mMatrix);
    final Paint paint = paint(Color.BLACK);
    paint.setShader(shader);
    paint.setAlpha(Math.round(alpha * 255));
    mCanvas.save();
    mCanvas.clipRect(-mCanvas.getWidth(), top, 2 * mCanvas.getWidth(), bottom);
    mCanvas.drawPath(mPath, paint);
    mCanvas.restore();
  }

  @Override
  public void clear()
  {
    mPath.rewind();
  }

  @Override
  public void verticalGradient(float top, float bottom, int from, int to)
  {
    if (bottom <= top)
      return;
    final Paint paint = paint(Color.BLACK);
    paint.setShader(new LinearGradient(0, top, 0, bottom, from, to, Shader.TileMode.CLAMP));
    mCanvas.drawRect(-mCanvas.getWidth(), top, 2 * mCanvas.getWidth(), bottom, paint);
  }

  @Override
  public void sprite(@NonNull JunctionImage image, float x, float y, float w, float h, int tint, float alpha)
  {
    final Paint paint = paint(Color.BLACK);
    paint.setAlpha(Math.round(alpha * 255));
    if (tint >>> 24 != 0)
      paint.setColorFilter(filterOf(tint));
    mBox.set(x, y, x + w, y + h);
    mCanvas.drawBitmap(bitmapOf(image), null, mBox, paint);
  }

  @Override
  public void layer(float left, float top, float right, float bottom, float alpha)
  {
    if (alpha < 1)
      mCanvas.saveLayerAlpha(left, top, right, bottom, Math.round(alpha * 255));
    else
      mCanvas.save();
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
    final Paint paint = paint(color);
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
    final Paint paint = paint(color);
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
