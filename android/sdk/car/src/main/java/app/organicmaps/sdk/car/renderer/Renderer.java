package app.organicmaps.sdk.car.renderer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.Framework;
import java.util.List;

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

  /** Volt: whether what is being selected on the map comes from a finger, and not from a request. Said once. */
  boolean takeMapTouch();

  /** Volt: where the host's cards are now. */
  @NonNull
  CardsPlace getCardsPlace();

  /** Volt: draws these beside the host's trip card while there is room, including on a later presentation. */
  void setTripBadges(@NonNull List<TripBadge> badges);

  /** Volt: called when getCardsPlace() changes. */
  void setHostCardsListener(@Nullable Runnable listener);

  /** Volt: told at once too when the map is already there. */
  void addMapViewListener(@NonNull MapViewListener listener);

  void removeMapViewListener(@NonNull MapViewListener listener);

  /** Volt: a button of the car moved the map. */
  void onMapMoved();
}
