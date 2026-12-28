package app.organicmaps.car.junction;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.routing.JunctionView;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.nav.junction.JunctionArt;
import fr.hexoria.volt.ev.nav.junction.JunctionMotion;
import fr.hexoria.volt.ev.nav.junction.JunctionPace;
import fr.hexoria.volt.ev.nav.junction.JunctionPainter;
import fr.hexoria.volt.ev.nav.junction.JunctionQuality;
import fr.hexoria.volt.ev.nav.junction.JunctionScene;
import fr.hexoria.volt.ev.nav.junction.JunctionSceneBuilder;
import fr.hexoria.volt.ev.nav.junction.JunctionTheme;
import java.util.Arrays;

/// Volt: the moving junction view, over the map of the phone. The map tips into the road ahead when a fork of a
/// fast road is near, and comes back after it.
public abstract class VoltJunctionView extends View
{
  private static final float FADE = 3;
  private static final long NANOS_PER_MS = 1_000_000;
  /// A screen is never exactly on time: without it, one image out of two would wait for the next turn.
  private static final long EARLY_MS = 4;

  private final VoltJunctionCanvas mCanvas = new VoltJunctionCanvas();
  private final JunctionMotion mMotion = new JunctionMotion(animates());
  private final JunctionPace mPace;
  private final Rect mFree = new Rect();
  private final Choreographer.FrameCallback mNextFrame = this::onFrame;

  @Nullable
  private float[] mShape;
  @Nullable
  private float[] mDismissed;
  @Nullable
  private JunctionScene mScene;
  @Nullable
  private JunctionPainter mPainter;
  /// Null while the images are being made, a part of a second. The map stays until they are there.
  @Nullable
  private JunctionArt mArt;
  /// The images asked for: their quality, null when none is.
  @Nullable
  private JunctionQuality mAsked;
  private boolean mAskedNight;
  /// There is a fork to show, even if its images are still being made.
  private boolean mWanted;
  private boolean mAwaitsFrame;
  private long mLastFrame;

  protected VoltJunctionView(@NonNull Context context, @Nullable AttributeSet attrs, @NonNull JunctionQuality quality)
  {
    super(context, attrs);
    mPace = new JunctionPace(quality);
    setVisibility(GONE);
  }

  /// Where the road is drawn. Only its surroundings go under the rest of the screen.
  protected abstract void measureFree(@NonNull Rect free);

  protected boolean isNight()
  {
    final int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    return mode == Configuration.UI_MODE_NIGHT_YES;
  }

  /// True when the view shows the lanes itself: a lane bar would say the same twice.
  public boolean showsLanes()
  {
    return mWanted && mScene != null && mScene.getHasLanes();
  }

  /// Gives the map back until the next fork.
  public void dismiss()
  {
    mDismissed = mShape;
    close();
  }

  /// Null when the guidance has nothing sure to show.
  public void update(@Nullable RoutingInfo info, float metersPerSecond)
  {
    final JunctionView view = info == null ? null : info.junctionView;
    if (view == null)
    {
      close();
      return;
    }
    if (!Arrays.equals(view.route.points, mShape))
    {
      mShape = view.route.points;
      mDismissed = null;
      mScene = JunctionSceneBuilder.INSTANCE.build(VoltJunctions.convert(view, info.lanes));
      mPainter = mScene == null ? null : new JunctionPainter(mScene);
      mMotion.reset();
    }
    if (mScene == null || mDismissed == mShape)
    {
      close();
      return;
    }
    mWanted = true;
    mMotion.onPosition((float) view.distanceMeters, metersPerSecond);
    askArt();
    if (mArt != null)
      show();
  }

  private void askArt()
  {
    final boolean night = isNight();
    final JunctionQuality quality = mPace.getQuality();
    if (quality == mAsked && night == mAskedNight)
      return;
    mAsked = quality;
    mAskedNight = night;
    VoltJunctionArt.load(night, quality, art -> {
      if (quality != mAsked || night != mAskedNight)
        return;
      mArt = art;
      show();
    });
  }

  private void show()
  {
    if (getVisibility() != VISIBLE)
    {
      setVisibility(VISIBLE);
      mLastFrame = 0;
    }
    invalidate();
  }

  private void close()
  {
    mWanted = false;
    mMotion.close();
    if (getVisibility() != VISIBLE || mMotion.getClosed())
      gone();
    else
      invalidate();
  }

  /// The images take some megabytes, which the map can use until the next fork.
  private void gone()
  {
    if (getVisibility() != GONE)
      setVisibility(GONE);
    mArt = null;
    mAsked = null;
  }

  private void onFrame(long now)
  {
    mAwaitsFrame = false;
    if (now - mLastFrame >= (mPace.getQuality().getFrameMs() - EARLY_MS) * NANOS_PER_MS)
      invalidate();
    else
      awaitFrame();
  }

  private void awaitFrame()
  {
    if (mAwaitsFrame)
      return;
    mAwaitsFrame = true;
    Choreographer.getInstance().postFrameCallback(mNextFrame);
  }

  @Override
  protected void onDetachedFromWindow()
  {
    Choreographer.getInstance().removeFrameCallback(mNextFrame);
    mAwaitsFrame = false;
    gone();
    super.onDetachedFromWindow();
  }

  @Override
  protected void onDraw(@NonNull Canvas canvas)
  {
    if (mPainter == null || mArt == null)
      return;
    final long now = System.nanoTime();
    if (mLastFrame != 0)
    {
      final float seconds = (now - mLastFrame) / 1e9f;
      mMotion.step(seconds);
      if (mPace.onFrame(seconds))
        askArt();
    }
    mLastFrame = now;
    if (mMotion.getClosed())
    {
      post(() -> {
        if (mMotion.getClosed())
          gone();
      });
      return;
    }
    paint(canvas, mPainter, mArt);
    if (mMotion.getStill())
      mLastFrame = 0;
    else
      awaitFrame();
  }

  private void paint(Canvas canvas, JunctionPainter painter, JunctionArt art)
  {
    measureFree(mFree);
    final JunctionTheme theme = art.getTheme();
    // The view fades in over the map while it tips.
    final float fade = Math.min(1, mMotion.getOpening() * FADE);
    final int layer =
        fade < 1 ? canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(fade * 255)) : canvas.save();
    canvas.drawColor(opaque(theme.getGround()));
    canvas.save();
    canvas.clipRect(0, 0, getWidth(), mFree.top + 1);
    canvas.drawColor(opaque(mMotion.getOpening() > 0.5f ? theme.getSkyTop() : theme.getGround()));
    canvas.restore();
    canvas.translate(mFree.left, mFree.top);
    painter.draw(mCanvas.on(canvas), mFree.width(), mFree.height(), art, mMotion.getDistance(), mMotion.getOpening(),
                 mMotion.getPhase());
    canvas.restoreToCount(layer);
  }

  private static int opaque(int rgb)
  {
    return Color.BLACK | rgb;
  }

  private static boolean animates()
  {
    // Before Android 8 the setting cannot be read this way: the call itself would crash.
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled();
  }
}
