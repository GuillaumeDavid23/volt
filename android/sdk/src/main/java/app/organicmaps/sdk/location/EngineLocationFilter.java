package app.organicmaps.sdk.location;

import android.location.Location;
import androidx.annotation.NonNull;

/**
 * Lets the app give the core the position of the car instead of the phone's (VoltNav: the driver walks away while the
 * car charges, see fr.hexoria.volt.ev.trip.ParkedCar). Listeners and the saved location always get the phone's.
 */
public interface EngineLocationFilter
{
  /** @return {@code location} itself, or the one the core is to use instead. */
  @NonNull
  Location forEngine(@NonNull Location location);
}
