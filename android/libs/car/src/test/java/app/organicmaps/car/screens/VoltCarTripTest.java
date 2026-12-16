package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.car.app.model.CarText;
import fr.hexoria.volt.ev.CarTripText;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "fr")
public class VoltCarTripTest
{
  private final Context mContext = RuntimeEnvironment.getApplication();

  private static String longText(CarText text)
  {
    return text.toString();
  }

  private static String shortText(CarText text)
  {
    return text.getVariants().get(0).toString();
  }

  @Test
  public void arrivalHasLongAndShortForms()
  {
    final CarText text = VoltCarTrip.toCarText(mContext, new CarTripText.Arrival(18.2, false, false));
    assertEquals("Arrivée ≈ 18 %", longText(text));
    assertEquals("18 %", shortText(text));
  }

  @Test
  public void lowAndShortfallAreFlagged()
  {
    assertEquals("⚠ 8 %", shortText(VoltCarTrip.toCarText(mContext, new CarTripText.Arrival(8.0, true, false))));
    final CarText shortfall = VoltCarTrip.toCarText(mContext, new CarTripText.Shortfall(-12.0, false));
    assertEquals("⚠ Arrivée ≈ −12 %, recharge nécessaire", longText(shortfall));
    assertEquals("⚠ −12 %", shortText(shortfall));
  }

  @Test
  public void chargingStop()
  {
    final CarText withKm = VoltCarTrip.toCarText(mContext, new CarTripText.ChargingStop(85L, false));
    assertEquals("⚡ Recharge dans 85 km", longText(withKm));
    assertEquals("⚡ 85 km", shortText(withKm));
    assertEquals("⚡ Recharge prévue",
                 longText(VoltCarTrip.toCarText(mContext, new CarTripText.ChargingStop(null, false))));
  }

  @Test
  public void simulatedIsTaggedInBothForms()
  {
    final CarText text = VoltCarTrip.toCarText(mContext, new CarTripText.Arrival(18.0, false, true));
    assertEquals("SIM Arrivée ≈ 18 %", longText(text));
    assertEquals("SIM 18 %", shortText(text));
  }

  @Test
  public void shortFormsFitSmallScreens()
  {
    // Worst cases, SIM tag included: short enough to sit next to an arrival time.
    final CarTripText[] worst = {new CarTripText.Arrival(100.0, true, true), new CarTripText.Shortfall(-35.0, true),
                                 new CarTripText.ChargingStop(999L, true)};
    for (CarTripText t : worst)
    {
      final String s = shortText(VoltCarTrip.toCarText(mContext, t));
      assertTrue(s, s.length() <= 12);
    }
  }
}
