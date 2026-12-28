package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;

import android.location.Location;
import androidx.car.app.model.GridItem;
import androidx.car.app.testing.TestCarContext;
import fr.hexoria.volt.ev.places.PlaceShortcut;
import fr.hexoria.volt.ev.places.ShortcutKind;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "fr")
public class VoltCarPlacesTest
{
  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
  private final PlaceShortcut mHome = new PlaceShortcut(ShortcutKind.HOME, "12 rue des Lilas", 49.8941, 2.2958);

  @Test
  public void notSetTileSaysToSetItOnThePhone()
  {
    final GridItem item = VoltCarPlaces.createItem(mContext, ShortcutKind.WORK, null, null, () -> {});
    assertEquals("Travail", item.getTitle().toString());
    assertEquals("À définir", item.getText().toString());
  }

  @Test
  public void setTileShowsTheApproximateDistanceOrTheName()
  {
    assertEquals("12 rue des Lilas", VoltCarPlaces.subtitle(mContext, mHome, null));
    final Location here = new Location("test");
    here.setLatitude(49.8941);
    here.setLongitude(2.2558); // about 2.9 km west
    assertEquals("Domicile",
                 VoltCarPlaces.createItem(mContext, ShortcutKind.HOME, mHome, here, () -> {}).getTitle().toString());
    final String text = VoltCarPlaces.subtitle(mContext, mHome, here);
    assertEquals(true, text.endsWith(" km") && text.startsWith("≈ 2"));
  }

  @Test
  public void routeTargetIsThePlaceUnderItsOwnName()
  {
    final var object = VoltCarPlaces.toMapObject(mContext, mHome);
    assertEquals("Domicile", object.getTitle());
    assertEquals(49.8941, object.getLat(), 1e-9);
    assertEquals(2.2958, object.getLon(), 1e-9);
    // Set from the current position, where no address was known.
    final PlaceShortcut dated = new PlaceShortcut(ShortcutKind.WORK, "Position du 01/01/2026", 49.9, 2.3);
    assertEquals("Travail", VoltCarPlaces.toMapObject(mContext, dated).getTitle());
  }
}
