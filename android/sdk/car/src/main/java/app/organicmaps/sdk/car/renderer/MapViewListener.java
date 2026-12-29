package app.organicmaps.sdk.car.renderer;

import android.graphics.Rect;
import androidx.annotation.NonNull;

/** Volt: what a camera computed by VoltNav needs to know about the car's map. Called on the main thread. */
public interface MapViewListener
{
  /**
   * The host left another part of the map free, or the map is drawn again.
   *
   * @param free the part without the host's cards and buttons, in pixels of the map.
   */
  void onMapView(@NonNull Rect free, int width, int height, int dpi);

  /** The driver moved, zoomed or recentred the map. */
  void onMapMoved();
}
