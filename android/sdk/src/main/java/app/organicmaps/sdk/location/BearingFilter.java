package app.organicmaps.sdk.location;

import android.location.Location;
import androidx.annotation.NonNull;

/**
 * Lets the app decide which bearing of a fix reaches the core (VoltNav: no bearing while a car is
 * stopped during guidance, see fr.hexoria.volt.ev.nav.HeadingPolicy).
 */
public interface BearingFilter
{
  /** @return the bearing in degrees, or a negative value for none. */
  float bearing(@NonNull Location location);
}
