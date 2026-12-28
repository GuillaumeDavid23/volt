package app.organicmaps.sdk.car.renderer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.Framework;

public interface Renderer
{
  boolean isRenderingActive();

  void enable();
  void disable();

  void onZoomIn();
  void onZoomOut();

  /** Volt: speed to pass while there is no position; it hides the speed sign, rather than showing an old speed. */
  int UNKNOWN_SPEED = -1;

  /** Retains the current speed and localized units, including while no presentation exists. */
  void setCurrentSpeed(int speed, @NonNull String units);

  /** Retains the limit in the current speed units; null hides the limit. */
  void setSpeedLimit(@Nullable Integer speedLimit);

  /** Retains the region's sign type, including while no presentation exists. */
  void setSpeedLimitSignType(@Framework.SpeedLimitSignType int type);

  /** Retains an alert override, e.g. when a speed-camera limit is exceeded. */
  void setAlertForced(boolean alertForced);

  /** Volt: where the host's cards are now. */
  @NonNull
  CardsPlace getCardsPlace();

  /** Volt: draws this in place of the host's trip card, including on a later presentation; null hides it. */
  void setDrawnTrip(@Nullable DrawnTrip trip);

  /** Volt: called when getCardsPlace() changes. */
  void setHostCardsListener(@Nullable Runnable listener);
}
