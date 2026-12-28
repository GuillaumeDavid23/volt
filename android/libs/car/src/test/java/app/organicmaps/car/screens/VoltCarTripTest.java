package app.organicmaps.car.screens;

import static fr.hexoria.volt.ev.CarTripText.OriginTag.MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.NOT_MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.SIMULATED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.Distance;
import androidx.car.app.model.ForegroundCarColorSpan;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.testing.TestCarContext;
import androidx.core.graphics.drawable.IconCompat;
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
import java.util.Map;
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
    return VoltCarTrip.toLine(mContext, text, null, null);
  }

  private TripBadge badge(CarTripText text)
  {
    return VoltCarTrip.toBadges(mContext, text, null, null, mCar.isDarkMode()).get(0);
  }

  private VoltCarTrip.Shown shown(CarTripText text, double remainingKm, CardsPlace place)
  {
    return VoltCarTrip.show(mCar, text, remainingKm, null, null, place);
  }

  private static List<String> variants(VoltCarTripLine line)
  {
    final List<String> texts = new ArrayList<>();
    texts.add(line.text().toString());
    for (CharSequence variant : line.text().getVariants())
      texts.add(variant.toString());
    return texts;
  }

  private static List<CarColor> colors(VoltCarTripLine line)
  {
    return line.text().getSpans().stream().map(s -> ((ForegroundCarColorSpan) s.getCarSpan()).getColor()).toList();
  }

  /// Google's trip card: Guillaume's icon and the level in its color, the host's own color for the words.
  @Test
  public void theLineOfTheHostSaysTheArrivalInItsColor()
  {
    final Map<CarTripText, CarColor> cases =
        Map.of(arrival(48, false, MEASURED), CarColor.GREEN, arrival(12, true, MEASURED), CarColor.YELLOW,
               arrival(3, true, MEASURED), CarColor.RED);
    cases.forEach((text, color) -> {
      final VoltCarTripLine line = line(text);
      final String level = badge(text).text();
      assertEquals(List.of(level + " à l'arrivée", "📍 " + level), variants(line));
      assertEquals(List.of(color), colors(line));
      assertEquals(color, line.icon().getTint());
      assertEquals(IconCompat.TYPE_BITMAP, line.icon().getIcon().getType());
    });
  }

  @Test
  public void theLineOfTheHostTellsTheChargerFromTheDestination()
  {
    final NextStop next = new NextStop("Lidl", 85.0, null, 15.4, 1800L);
    final CarTripText.ChargingStop stop = new CarTripText.ChargingStop(85L, MEASURED);
    final VoltCarTripLine line = VoltCarTrip.toLine(mContext, stop, next, 12.0);
    assertEquals(List.of("15 % à la borne · 12 % à l'arrivée", "⚡ 15 % · 📍 12 %"), variants(line));
    assertEquals(List.of(CarColor.GREEN, CarColor.YELLOW), colors(line));
    // The words name the places: one icon would only fit one of them.
    assertNull(line.icon());
  }

  @Test
  public void aShortfallIsRed()
  {
    final VoltCarTripLine shortfall = line(new CarTripText.Shortfall(-12.0, MEASURED));
    assertEquals(List.of("Recharge nécessaire pour arriver", "Recharge nécessaire"), variants(shortfall));
    assertEquals(CarColor.RED, shortfall.tint());
  }

  @Test
  public void aChargingStopIsNamedWhenThereIsRoom()
  {
    final NextStop next = new NextStop("Lidl", 155.4, null, 15.2, 1800L);
    final VoltCarTripLine line = VoltCarTrip.toLine(mContext, new CarTripText.ChargingStop(155L, MEASURED), next, null);
    assertEquals(
        List.of("Recharge\u00A0: Lidl · 155\u00A0km · 15 % prévus", "Recharge dans 155 km", "Recharge : 155 km"),
        variants(line));
    assertEquals(List.of("Recharge prévue"), variants(line(new CarTripText.ChargingStop(null, MEASURED))));
  }

  @Test
  public void theOriginOfTheLevelIsTaggedInEveryForm()
  {
    assertEquals(List.of("SIM 8 % à l'arrivée", "📍 SIM 8 %"), variants(line(arrival(8, true, SIMULATED))));
    assertEquals(List.of("✎ 8 % à l'arrivée", "📍 ✎ 8 %"), variants(line(arrival(8, true, NOT_MEASURED))));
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
    final List<TripBadge> batteries = List.of(badge(arrival(48, false, MEASURED)));
    final DrawnTrip trip = VoltCarTrip.draw(mCar, 32 * 60 + 10, "24 km", null, batteries);
    assertEquals("32\u00A0min · 24 km", trip.left());
    assertTrue(trip.arrival(), trip.arrival().matches("\\d{1,2}:\\d{2}.*"));
    assertEquals(batteries, trip.batteries());
    assertNull(trip.notice());
    assertEquals("À l'arrivée", batteries.get(0).label());
    assertEquals("1\u00A0h\u00A005 · 90 km", VoltCarTrip.draw(mCar, 65 * 60, "90 km", null, List.of()).left());
    assertEquals("1\u00A0min · 90 m", VoltCarTrip.draw(mCar, 5, "90 m", null, List.of()).left());
  }

  /// The card stays where it is: what the host would say on its own is a line above the hour.
  @Test
  public void aWarningIsANoticeOnTheDrawnTrip()
  {
    final VoltCarTripLine shortfall = line(new CarTripText.Shortfall(-12.0, MEASURED));
    final DrawnTrip.Notice red = VoltCarTrip.draw(mCar, 60, "24 km", shortfall, List.of()).notice();
    assertEquals("Recharge nécessaire", red.text());
    final DrawnTrip.Notice yellow =
        VoltCarTrip.draw(mCar, 60, "24 km", line(arrival(8, true, MEASURED)), List.of()).notice();
    assertNotEquals(red.color(), yellow.color());
  }

  @Test
  public void theNextChargerAndTheDestinationAreNeverMixedUp()
  {
    final CarTripText.ChargingStop stop = new CarTripText.ChargingStop(85L, MEASURED);
    final NextStop next = new NextStop("Lidl", 85.0, null, 15.4, 1800L);
    final List<TripBadge> both = VoltCarTrip.toBadges(mContext, stop, next, 42.0, true);
    assertEquals(List.of(TripBadge.Kind.CHARGING_STOP, TripBadge.Kind.ARRIVAL),
                 both.stream().map(TripBadge::kind).toList());
    assertEquals(List.of("15 %", "42 %"), both.stream().map(TripBadge::text).toList());
    assertEquals(List.of("Borne, 85\u00A0km", "À l'arrivée"), both.stream().map(TripBadge::label).toList());
    assertEquals(42, both.get(1).levelPercent());

    // A level nobody worked out is not shown, its distance is.
    final List<TripBadge> unknown =
        VoltCarTrip.toBadges(mContext, stop, new NextStop("Lidl", 85.0, null, null, null), null, true);
    assertEquals(1, unknown.size());
    assertEquals("85\u00A0km", unknown.get(0).text());
    assertEquals("Prochaine borne", unknown.get(0).label());

    // As on a direct trip: a tight arrival after the charges is not green.
    assertNotEquals(both.get(1).iconColor(), VoltCarTrip.toBadges(mContext, stop, next, 12.0, true).get(1).iconColor());
    assertEquals(List.of("⚡ 15 % · 📍 42 %", "⚡ 85\u00A0km"),
                 variants(VoltCarTrip.show(mCar, stop, 120, next, 42.0, CardsPlace.BARS).line()));
  }

  @Test
  public void theColorOfTheArrivalFollowsTheMargin()
  {
    for (boolean dark : new boolean[] {true, false})
    {
      final int normal =
          VoltCarTrip.toBadges(mContext, arrival(48, false, MEASURED), null, null, dark).get(0).iconColor();
      final int tight =
          VoltCarTrip.toBadges(mContext, arrival(12, true, MEASURED), null, null, dark).get(0).iconColor();
      final int critical =
          VoltCarTrip.toBadges(mContext, arrival(3, true, MEASURED), null, null, dark).get(0).iconColor();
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
      assertEquals(List.of(badge(t)), shown.badges());
    }
    assertEquals("48 %", badge(arrival(48.2, false, MEASURED)).text());
    assertEquals(48, badge(arrival(48.2, false, MEASURED)).levelPercent());
    assertEquals("85\u00A0km", badge(new CarTripText.ChargingStop(85L, MEASURED)).text());
    assertEquals("Recharge prévue", badge(new CarTripText.ChargingStop(null, MEASURED)).text());

    final VoltCarTrip.Shown shortfall = shown(new CarTripText.Shortfall(-1, MEASURED), 12, CardsPlace.LEFT_COLUMN);
    assertEquals(List.of(), shortfall.badges());
    assertEquals(CarColor.RED, shortfall.line().tint());
  }

  @Test
  public void onASharedScreenTheArrivalContinuesTheMinutes()
  {
    assertEquals(List.of("📍 48 %"), variants(shown(arrival(48, false, MEASURED), 12, CardsPlace.BARS).line()));
    assertEquals(List.of("⚡ 85\u00A0km"),
                 variants(shown(new CarTripText.ChargingStop(85L, MEASURED), 12, CardsPlace.BARS).line()));
    assertEquals(List.of(), shown(arrival(48, false, MEASURED), 12, CardsPlace.BARS).badges());
  }

  /// Without our own card, or without the place of the cards: a row of the host's.
  @Test
  public void otherwiseTheBatteryIsOnTheCardOfTheHost()
  {
    for (CardsPlace place : new CardsPlace[] {CardsPlace.UNKNOWN, null})
    {
      final VoltCarTrip.Shown shown = shown(arrival(51, false, MEASURED), 12, place);
      assertEquals(List.of("51 % à l'arrivée", "📍 51 %"), variants(shown.line()));
      assertEquals(List.of(), shown.badges());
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
              .setTripIcon(line.icon())
              .build();
      assertEquals(line.tint(), estimate.getTripIcon().getTint());
    }
  }
}
