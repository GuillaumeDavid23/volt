package app.organicmaps.car.junction;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;
import fr.hexoria.volt.ev.nav.junction.JunctionArt;
import fr.hexoria.volt.ev.nav.junction.JunctionPainter;
import fr.hexoria.volt.ev.nav.junction.JunctionQuality;
import fr.hexoria.volt.ev.nav.junction.JunctionScene;
import fr.hexoria.volt.ev.nav.junction.JunctionTheme;
import java.lang.ref.WeakReference;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/// Volt: makes the images of the junction view out of the main thread. The phone and the car share them, and
/// they leave the memory with the last view that shows them.
public final class VoltJunctionArt
{
  /// Under this memory, a device rarely has a fast graphics chip.
  private static final long MODEST_BYTES = 5L << 30;
  private static final Executor WORKER = Executors.newSingleThreadExecutor(work -> {
    final Thread thread = new Thread(work, "VoltJunctionArt");
    thread.setPriority(Thread.MIN_PRIORITY);
    thread.setDaemon(true);
    return thread;
  });
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  @Nullable
  private static WeakReference<JunctionArt> sLast;

  private VoltJunctionArt() {}

  /// The level to start with. JunctionPace lowers it when the images come too slowly.
  @NonNull
  public static JunctionQuality qualityFor(@NonNull Context context)
  {
    final ActivityManager activities = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
    final PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
    if (activities.isLowRamDevice())
      return JunctionQuality.LOW;
    final ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
    activities.getMemoryInfo(memory);
    final boolean modest = memory.totalMem < MODEST_BYTES || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q;
    final JunctionQuality quality = modest ? JunctionQuality.MEDIUM : JunctionQuality.HIGH;
    return power.isPowerSaveMode() ? quality.getLower() : quality;
  }

  /// The view of a fork as a still image, without the car. Calls back on the main thread.
  @MainThread
  public static void still(@NonNull Context context, boolean night, @NonNull JunctionScene scene, int width, int height,
                           @NonNull Consumer<Bitmap> done)
  {
    load(night, qualityFor(context), art -> WORKER.execute(() -> {
      final Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
      new JunctionPainter(scene).still(new VoltJunctionCanvas().on(new Canvas(image)), width, height, art);
      // It goes to the host with each update of the guidance: one that cannot change is not copied each time.
      final Bitmap fixed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? image.asShared()
                                                                          : image.copy(Bitmap.Config.ARGB_8888, false);
      MAIN.post(() -> done.accept(fixed));
    }));
  }

  /// Calls back on the main thread, at once when the images are already there.
  @MainThread
  public static void load(boolean night, @NonNull JunctionQuality quality, @NonNull Consumer<JunctionArt> done)
  {
    final JunctionArt last = sLast == null ? null : sLast.get();
    if (last != null && last.getTheme().getNight() == night && last.getQuality() == quality)
    {
      done.accept(last);
      return;
    }
    WORKER.execute(() -> {
      final JunctionArt art =
          new JunctionArt(night ? JunctionTheme.Companion.getNIGHT() : JunctionTheme.Companion.getDAY(), quality);
      MAIN.post(() -> {
        sLast = new WeakReference<>(art);
        done.accept(art);
      });
    });
  }
}
