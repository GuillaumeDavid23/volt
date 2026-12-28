package app.organicmaps.car.screens;

import static fr.hexoria.volt.ev.CarTripText.OriginTag.MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.NOT_MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.SIMULATED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.Distance;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.testing.TestCarContext;
import app.organicmaps.car.R;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.nav.NextStop;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

  private static CarTripText.Arrival arrival(double soc, boolean low, CarTripText.OriginTag origin)
  {
    return new CarTripText.Arrival(soc, low, origin);
  }

  private VoltCarTripLine line(CarTripText text)
  {
    return VoltCarTrip.toLine(mContext, text, null);
  }

  private static List<String> variants(VoltCarTripLine line)
  {
    final List<String> texts = new ArrayList<>();
    texts.add(line.text().toString());
    for (CharSequence variant : line.text().getVariants())
      texts.add(variant.toString());
    return texts;
  }

  @Test
  public void arrivalReadsAsASentence()
  {
    final VoltCarTripLine line = line(arrival(18.2, false, MEASURED));
    assertEquals(List.of("18 % à l’arrivée", "Arrivée 18 %"), variants(line));
    assertEquals(CarColor.GREEN, line.tint());
  }

  @Test
  public void theBatteryIconFollowsTheLevel()
  {
    assertEquals(R.drawable.ic_volt_car_battery_quarter, line(arrival(18, false, MEASURED)).icon());
    assertEquals(R.drawable.ic_volt_car_battery_half, line(arrival(30, false, MEASURED)).icon());
    assertEquals(R.drawable.ic_volt_car_battery_three_quarters, line(arrival(64, false, MEASURED)).icon());
    assertEquals(R.drawable.ic_volt_car_battery_full, line(arrival(85, false, MEASURED)).icon());
  }

  @Test
  public void aTightArrivalIsYellowAndAShortfallIsRed()
  {
    final VoltCarTripLine low = line(arrival(8, true, MEASURED));
    assertEquals(List.of("Arrivée juste : 8 %", "Arrivée 8 %"), variants(low));
    assertEquals(CarColor.YELLOW, low.tint());

    final VoltCarTripLine shortfall = line(new CarTripText.Shortfall(-12.0, MEASURED));
    assertEquals(List.of("Recharge nécessaire pour arriver", "Recharge nécessaire"), variants(shortfall));
    assertEquals(CarColor.RED, shortfall.tint());
  }

  @Test
  public void aChargingStopIsNamedWhenThereIsRoom()
  {
    final NextStop next = new NextStop("Lidl", 155.4, null, 15.2, 1800L);
    final VoltCarTripLine line = VoltCarTrip.toLine(mContext, new CarTripText.ChargingStop(155L, MEASURED), next);
    assertEquals(
        List.of("Recharge\u00A0: Lidl · 155\u00A0km · 15 % prévus", "Recharge dans 155 km", "Recharge : 155 km"),
        variants(line));
    assertEquals(List.of("Recharge prévue"), variants(line(new CarTripText.ChargingStop(null, MEASURED))));
  }

  @Test
  public void theOriginOfTheLevelIsTaggedInEveryForm()
  {
    assertEquals(List.of("SIM 18 % à l’arrivée", "SIM Arrivée 18 %"), variants(line(arrival(18, false, SIMULATED))));
    assertEquals(List.of("✎ 18 % à l’arrivée", "✎ Arrivée 18 %"), variants(line(arrival(18, false, NOT_MEASURED))));
  }

  @Test
  public void everyBatteryFigureSaysItIsTheArrival()
  {
    for (CarTripText t : List.of(arrival(18, false, MEASURED), arrival(8, true, MEASURED)))
      for (String text : variants(line(t)))
      {
        assertTrue(text, text.toLowerCase(Locale.FRENCH).contains("arrivée"));
        assertFalse(text, text.contains("≈"));
      }
  }

  @Test
  public void onlyALevelOnArrivalToWatchTakesTheRow()
  {
    assertFalse(VoltCarTrip.isUseful(arrival(51, false, MEASURED), 12));
    assertTrue(VoltCarTrip.isUseful(arrival(8, true, MEASURED), 0.5));
    assertFalse(VoltCarTrip.isUseful(arrival(8, true, MEASURED), 0.02));
    assertTrue(VoltCarTrip.isUseful(new CarTripText.ChargingStop(0L, MEASURED), 0.02));
    assertTrue(VoltCarTrip.isUseful(new CarTripText.Shortfall(-1, MEASURED), 0.02));
  }

  /// The library refuses unsupported colors and spans when the estimate is built.
  @Test
  public void theLibraryAcceptsEveryLine()
  {
    final TestCarContext car = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
    for (CarTripText t :
         List.of(arrival(64, false, MEASURED), arrival(8, true, MEASURED), new CarTripText.Shortfall(-12.0, MEASURED),
                 new CarTripText.ChargingStop(85L, MEASURED)))
    {
      final VoltCarTripLine line = line(t);
      final TravelEstimate estimate =
          new TravelEstimate.Builder(Distance.create(20, Distance.UNIT_KILOMETERS), ZonedDateTime.now())
              .setTripText(line.text())
              .setTripIcon(line.carIcon(car))
              .build();
      assertEquals(line.tint(), estimate.getTripIcon().getTint());
    }
  }
}
