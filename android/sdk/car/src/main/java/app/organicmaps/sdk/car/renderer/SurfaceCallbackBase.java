package app.organicmaps.sdk.car.renderer;

import android.graphics.Rect;
import android.os.SystemClock;
import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.SurfaceCallback;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.Map;
import app.organicmaps.sdk.util.concurrency.UiThread;
import app.organicmaps.sdk.util.log.Logger;

abstract class SurfaceCallbackBase implements SurfaceCallback
{
  @NonNull
  private final String TAG;

  @NonNull
  protected final CarContext mCarContext;

  // The engine answers a touch once it knows that it is not a double one.
  private static final long TOUCH_MS = 2000;
  private long mTouchedAtMs;

  @NonNull
  protected Rect mVisibleArea = new Rect();

  public SurfaceCallbackBase(@NonNull CarContext carContext)
  {
    TAG = getClass().getSimpleName();
    mCarContext = carContext;
  }

  @CallSuper
  @Override
  public void onVisibleAreaChanged(@NonNull Rect visibleArea)
  {
    Logger.d(TAG, "Visible area changed. visibleArea: " + visibleArea);
    mVisibleArea = visibleArea;

    showVisibleArea();
  }

  /// Volt: tells the engine where the map is free, so where it may put the car.
  protected final void showVisibleArea()
  {
    if (mVisibleArea.isEmpty())
      return;
    final int left = mVisibleArea.left;
    final int top = mVisibleArea.top;
    final int right = mVisibleArea.right;
    final int bottom = mVisibleArea.bottom - getCoveredBottom();
    UiThread.runLater(() -> Framework.nativeSetVisibleRect(left, top, right, bottom));
  }

  /// Volt: the driver moved or zoomed the map.
  protected abstract void onMapMoved();

  /// @return the height that VoltNav draws over at the bottom of the visible area, in pixels.
  protected int getCoveredBottom()
  {
    return 0;
  }

  @CallSuper
  @Override
  public void onStableAreaChanged(@NonNull Rect stableArea)
  {
    Logger.d(TAG, "Stable area changed. stableArea: " + stableArea);

    if (!mVisibleArea.isEmpty())
      showVisibleArea();
    else if (!stableArea.isEmpty())
      UiThread.runLater(
          () -> Framework.nativeSetVisibleRect(stableArea.left, stableArea.top, stableArea.right, stableArea.bottom));
  }

  @Override
  public void onScroll(float distanceX, float distanceY)
  {
    Logger.d(TAG, "distanceX: " + distanceX + ", distanceY: " + distanceY);
    Map.onScroll(distanceX, distanceY);
    onMapMoved();
  }

  @Override
  public void onFling(float velocityX, float velocityY)
  {
    Logger.d(TAG, "velocityX: " + velocityX + ", velocityY: " + velocityY);
    // TODO: Implement fling in the native code.
  }

  @Override
  public void onScale(float focusX, float focusY, float scaleFactor)
  {
    Logger.d(TAG, "focusX: " + focusX + ", focusY: " + focusY + ", scaleFactor: " + scaleFactor);
    float x = focusX;
    float y = focusY;

    if (!mVisibleArea.isEmpty())
    {
      // If a focal point value is negative, use the center point of the visible area.
      if (x < 0)
        x = mVisibleArea.centerX();
      if (y < 0)
        y = mVisibleArea.centerY();
    }

    final boolean animated = Float.compare(scaleFactor, 2f) == 0;

    Map.onScale(scaleFactor, x, y, animated);
    onMapMoved();
  }

  @Override
  public void onClick(float x, float y)
  {
    Logger.d(TAG, "x: " + x + ", y: " + y);
    mTouchedAtMs = SystemClock.elapsedRealtime();
    Map.onClick(x, y);
  }

  final boolean takeMapTouch()
  {
    // A touch may also select nothing: it must not be taken for the cause of a later request.
    final boolean recent = mTouchedAtMs != 0 && SystemClock.elapsedRealtime() - mTouchedAtMs < TOUCH_MS;
    mTouchedAtMs = 0;
    return recent;
  }
}
