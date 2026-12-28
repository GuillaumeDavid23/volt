package app.organicmaps.car.screens;

import static fr.hexoria.volt.ev.CarTripText.OriginTag.MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.NOT_MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.SIMULATED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.Distance;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.testing.TestCarContext;
import app.organicmaps.car.R;
import app.organicmaps.sdk.car.renderer.CardsPlace;
import app.organicmaps.sdk.car.renderer.DrawnTrip;
import app.organicmaps.sdk.car.renderer.TripBadge;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.nav.NextStop;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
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
  private final TestCarContext mCar = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());

  private static CarTripText.Arrival arrival(double soc, boolean low, CarTripText.OriginTag origin)
  {
    return new CarTripText.Arrival(soc, low, origin);
  }

  private VoltCarTripLine line(CarTripText text)
  {
    return VoltCarTrip.toLine(mContext, text, null);
  }

  private TripBadge badge(CarTripText text)
  {
    return VoltCarTrip.toBadge(mContext, text, mCar.isDarkMode());
  }

  private VoltCarTrip.Shown shown(CarTripText text, double remainingKm, CardsPlace place)
  {
    return VoltCarTrip.show(mCar, text, remainingKm, null, place);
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
  public void theBatteryIconFollowsTheLevel()
  {
    assertEquals(R.drawable.ic_volt_car_battery_quarter, line(arrival(18, true, MEASURED)).icon());
    assertEquals(R.drawable.ic_volt_car_battery_half, line(arrival(30, true, MEASURED)).icon());
    assertEquals(R.drawable.ic_volt_car_battery_three_quarters, line(arrival(64, true, MEASURED)).icon());
    assertEquals(R.drawable.ic_volt_car_battery_full, line(arrival(85, true, MEASURED)).icon());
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
    assertEquals(List.of("SIM Arrivée juste : 8 %", "SIM Arrivée 8 %"), variants(line(arrival(8, true, SIMULATED))));
    assertEquals(List.of("✎ Arrivée juste : 8 %", "✎ Arrivée 8 %"), variants(line(arrival(8, true, NOT_MEASURED))));
    assertEquals("SIM 48 %", badge(arrival(48, false, SIMULATED)).text());
    assertEquals("✎ 48 %", badge(arrival(48, false, NOT_MEASURED)).text());
    assertEquals("✎ 85\u00A0km", badge(new CarTripText.ChargingStop(85L, NOT_MEASURED)).text());
    assertEquals(List.of("📍 ✎ 48 %"), variants(shown(arrival(48, false, NOT_MEASURED), 12, CardsPlace.BARS).line()));
  }

  @Test
  public void everyBatteryFigureSaysItIsTheArrival()
  {
    final CarTripText low = arrival(8, true, MEASURED);
    final List<String> texts = variants(line(low));
    texts.addAll(variants(shown(low, 12, CardsPlace.BARS).line()));
    for (String text : texts)
    {
      assertTrue(text, text.contains("📍") || text.toLowerCase(Locale.FRENCH).contains("arrivée"));
      assertFalse(text, text.contains("≈"));
    }
    assertEquals(TripBadge.Kind.ARRIVAL, badge(low).kind());
  }

  @Test
  public void theDrawnTripSaysTheHourTheTimeAndDistanceLeftAndTheBattery()
  {
    final TripBadge battery = badge(arrival(48, false, MEASURED));
    final DrawnTrip trip = VoltCarTrip.draw(mCar, 32 * 60 + 10, "24 km", battery);
    assertEquals("32\u00A0min · 24 km", trip.left());
    assertTrue(trip.arrival(), trip.arrival().matches("\\d{1,2}:\\d{2}.*"));
    assertEquals(battery, trip.battery());
    assertEquals("À l'arrivée", trip.batteryLabel());
    // 85 km with the words of the arrival would be a lie.
    final TripBadge stop = badge(new CarTripText.ChargingStop(85L, MEASURED));
    assertEquals("Prochaine recharge", VoltCarTrip.draw(mCar, 60, "24 km", stop).batteryLabel());
    assertEquals("1\u00A0h\u00A005 · 90 km", VoltCarTrip.draw(mCar, 65 * 60, "90 km", null).left());
    assertEquals("1\u00A0min · 90 m", VoltCarTrip.draw(mCar, 5, "90 m", null).left());
  }

  @Test
  public void theColorOfTheArrivalFollowsTheMargin()
  {
    for (boolean dark : new boolean[] {true, false})
    {
      final int normal = VoltCarTrip.toBadge(mContext, arrival(48, false, MEASURED), dark).iconColor();
      final int tight = VoltCarTrip.toBadge(mContext, arrival(12, true, MEASURED), dark).iconColor();
      final int critical = VoltCarTrip.toBadge(mContext, arrival(3, true, MEASURED), dark).iconColor();
      assertEquals(3, new HashSet<>(List.of(normal, tight, critical)).size());
    }
  }

  /// Never a row of the host's card only for the battery, unless it runs out.
  @Test
  public void onTheFullScreenTheArrivalIsBesideTheCard()
  {
    for (CarTripText t :
         List.of(arrival(48, false, MEASURED), arrival(8, true, MEASURED), new CarTripText.ChargingStop(85L, MEASURED)))
    {
      final VoltCarTrip.Shown shown = shown(t, 12, CardsPlace.LEFT_COLUMN);
      assertNull(shown.line());
      assertEquals(badge(t), shown.badge());
    }
    assertEquals("48 %", badge(arrival(48.2, false, MEASURED)).text());
    assertEquals(48, badge(arrival(48.2, false, MEASURED)).levelPercent());
    assertEquals("85\u00A0km", badge(new CarTripText.ChargingStop(85L, MEASURED)).text());
    assertEquals("Recharge prévue", badge(new CarTripText.ChargingStop(null, MEASURED)).text());

    final VoltCarTrip.Shown shortfall = shown(new CarTripText.Shortfall(-1, MEASURED), 12, CardsPlace.LEFT_COLUMN);
    assertNull(shortfall.badge());
    assertEquals(CarColor.RED, shortfall.line().tint());
  }

  @Test
  public void onASharedScreenTheArrivalContinuesTheMinutes()
  {
    assertEquals(List.of("📍 48 %"), variants(shown(arrival(48, false, MEASURED), 12, CardsPlace.BARS).line()));
    assertEquals(List.of("⚡ 85\u00A0km"),
                 variants(shown(new CarTripText.ChargingStop(85L, MEASURED), 12, CardsPlace.BARS).line()));
    assertNull(shown(arrival(48, false, MEASURED), 12, CardsPlace.BARS).badge());
  }

  /// Without the place of the cards, a normal arrival stays in the action strip.
  @Test
  public void anUnknownScreenOnlyGetsWhatMatters()
  {
    for (CardsPlace place : new CardsPlace[] {CardsPlace.UNKNOWN, null})
    {
      assertEquals(VoltCarTrip.Shown.NOTHING, shown(arrival(51, false, MEASURED), 12, place));
      assertEquals(CarColor.YELLOW, shown(arrival(8, true, MEASURED), 12, place).line().tint());
      assertEquals(CarColor.GREEN, shown(new CarTripText.ChargingStop(85L, MEASURED), 12, place).line().tint());
    }
  }

  @Test
  public void atTheDoorTheArrivalIsTheCurrentLevel()
  {
    for (CardsPlace place : CardsPlace.values())
    {
      assertEquals(VoltCarTrip.Shown.NOTHING, shown(arrival(8, true, MEASURED), 0.02, place));
      assertEquals(VoltCarTrip.Shown.NOTHING, shown(arrival(48, false, MEASURED), 0.02, place));
      assertNotNull(shown(new CarTripText.Shortfall(-1, MEASURED), 0.02, place).line());
    }
  }

  /// The library refuses unsupported colors and spans when the estimate is built.
  @Test
  public void theLibraryAcceptsEveryLine()
  {
    for (CarTripText t : List.of(arrival(8, true, MEASURED), new CarTripText.Shortfall(-12.0, MEASURED),
                                 new CarTripText.ChargingStop(85L, MEASURED)))
    {
      final VoltCarTripLine line = line(t);
      final TravelEstimate estimate =
          new TravelEstimate.Builder(Distance.create(20, Distance.UNIT_KILOMETERS), ZonedDateTime.now())
              .setTripText(line.text())
              .setTripIcon(line.carIcon(mCar))
              .build();
      assertEquals(line.tint(), estimate.getTripIcon().getTint());
    }
  }
}
