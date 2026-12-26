package app.organicmaps.car.screens;

import android.graphics.Bitmap;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.model.CarIcon;
import androidx.core.graphics.drawable.IconCompat;
import app.organicmaps.car.junction.VoltJunctionArt;
import app.organicmaps.car.junction.VoltJunctions;
import app.organicmaps.sdk.routing.JunctionView;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.nav.junction.JunctionScene;
import fr.hexoria.volt.ev.nav.junction.JunctionSceneBuilder;
import java.util.Arrays;

/// Volt: the junction ahead, as the image that Android Auto shows under the guidance step. It is a still one, drawn
/// once for a fork: Google allows no animation on the screen of a car that drives (SA-1), and an image only for lanes
/// and junctions (IU-1). It never says where the car is.
final class VoltCarJunction
{
  /// The largest size that the host shows. More pixels would not be seen, and would weigh on the exchange with the
  /// host.
  private static final int WIDTH = 500;
  private static final int HEIGHT = 312;

  private final CarContext mCarContext;
  private final Runnable mReady;
  @Nullable
  private float[] mShape;
  private boolean mNight;
  @Nullable
  private CarIcon mImage;

  /// @param ready called when the image of the current fork can be shown.
  VoltCarJunction(@NonNull CarContext carContext, @NonNull Runnable ready)
  {
    mCarContext = carContext;
    mReady = ready;
  }

  /// Null when the guidance has nothing sure to show.
  void update(@Nullable RoutingInfo info)
  {
    final JunctionView view = info == null ? null : info.junctionView;
    if (view == null)
    {
      mShape = null;
      mImage = null;
      return;
    }
    final boolean night = mCarContext.isDarkMode();
    if (night == mNight && Arrays.equals(view.route.points, mShape))
      return;
    final float[] shape = view.route.points;
    mShape = shape;
    mNight = night;
    mImage = null;
    final JunctionScene scene = JunctionSceneBuilder.INSTANCE.build(VoltJunctions.convert(view, info.lanes));
    if (scene == null)
      return;
    VoltJunctionArt.still(mCarContext, night, scene, WIDTH, HEIGHT, (Bitmap bitmap) -> {
      if (shape != mShape || night != mNight)
        return;
      mImage = new CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build();
      mReady.run();
    });
  }

  @Nullable
  CarIcon getImage()
  {
    return mImage;
  }
}
