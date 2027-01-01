package app.organicmaps.car.screens;

import static fr.hexoria.volt.ev.CarTripText.OriginTag.MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.NOT_MEASURED;
import static fr.hexoria.volt.ev.CarTripText.OriginTag.SIMULATED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
import app.organicmaps.sdk.car.renderer.TripBadge;
import fr.hexoria.volt.ev.CarTripText;
import fr.hexoria.volt.ev.nav.NextStop;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
    return VoltCarTrip.toBadges(mContext, text, null, null).get(0);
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
      assertEquals(List.of(level + " à l'arrivée", "Arr. " + level), variants(line));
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
    assertEquals(List.of("15 % à la borne · 12 % à l'arrivée", "Borne 15 % · Arr. 12 %"), variants(line));
    assertEquals(List.of(CarColor.GREEN, CarColor.YELLOW), colors(line));
    // The words name the places: one icon would only fit one of them.
    assertNull(line.icon());
  }

  /// The words of the phone and of its notification, and never a level.
  @Test
  public void aLostLevelIsSaidAndShowsNoFigureOfTheBattery()
  {
    final NextStop next = new NextStop("Lidl", 85.0, null, null, 1800L);
    for (CardsPlace place : new CardsPlace[] {CardsPlace.BARS, CardsPlace.NARROW_COLUMN, CardsPlace.UNKNOWN})
    {
      final VoltCarTrip.Shown shown = VoltCarTrip.levelLost(mContext, 120, next, place);
      assertEquals(List.of("Niveau de batterie inconnu", "Batterie inconnue"), variants(shown.line()));
      assertEquals(List.of(), shown.badges());
    }
    final VoltCarTrip.Shown beside = VoltCarTrip.levelLost(mContext, 120, next, CardsPlace.LEFT_COLUMN);
    assertNull(beside.line());
    assertEquals(List.of(TripBadge.Kind.BATTERY, TripBadge.Kind.CHARGING_STOP),
                 beside.badges().stream().map(TripBadge::kind).toList());
    assertEquals("Batterie", beside.badges().get(0).text());
    assertEquals("Niveau inconnu", beside.badges().get(0).label());
    assertEquals("85\u00A0km", beside.badges().get(1).text());
    assertEquals(1, VoltCarTrip.levelLost(mContext, 120, null, CardsPlace.LEFT_COLUMN).badges().size());
    assertEquals(VoltCarTrip.Shown.NOTHING, VoltCarTrip.levelLost(mContext, 0.3, null, CardsPlace.LEFT_COLUMN));
  }

  /// The phone said it, the car showed 0 % at the charger and nothing for the destination.
  @Test
  public void aChargerOutOfReachAsksForACharge()
  {
    final NextStop next = new NextStop("Lidl", 85.0, null, 0.0, 1800L);
    final CarTripText.ChargingStop stop = new CarTripText.ChargingStop(85L, MEASURED);
    for (CardsPlace place : new CardsPlace[] {CardsPlace.BARS, CardsPlace.NARROW_COLUMN, CardsPlace.UNKNOWN})
    {
      final VoltCarTrip.Shown shown = VoltCarTrip.outOfReach(mContext, stop, next, place);
      assertEquals(List.of("Recharge nécessaire"), variants(shown.line()));
      assertEquals(List.of(CarColor.RED), colors(shown.line()));
      assertEquals(List.of(), shown.badges());
    }
    final VoltCarTrip.Shown beside = VoltCarTrip.outOfReach(mContext, stop, next, CardsPlace.LEFT_COLUMN);
    assertNull(beside.line());
    assertEquals(List.of("0 %", "Recharge"), beside.badges().stream().map(TripBadge::text).toList());
    assertEquals("Nécessaire pour arriver", beside.badges().get(1).label());
    assertEquals(beside.badges().get(0).textColor(), beside.badges().get(1).textColor());
  }

  @Test
  public void aShortfallIsRed()
  {
    final VoltCarTripLine shortfall = line(new CarTripText.Shortfall(-12.0, MEASURED));
    assertEquals(List.of("Recharge nécessaire"), variants(shortfall));
    assertEquals(CarColor.RED, shortfall.icon().getTint());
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
  public void aSimulatedLevelIsTaggedInEveryForm()
  {
    assertEquals(List.of("SIM 8 % à l'arrivée", "Arr. SIM 8 %"), variants(line(arrival(8, true, SIMULATED))));
    assertEquals(List.of("8 % à l'arrivée", "Arr. 8 %"), variants(line(arrival(8, true, NOT_MEASURED))));
    assertEquals("SIM 48 %", badge(arrival(48, false, SIMULATED)).text());
    assertEquals("48 %", badge(arrival(48, false, NOT_MEASURED)).text());
    assertEquals("85\u00A0km", badge(new CarTripText.ChargingStop(85L, NOT_MEASURED)).text());
    assertEquals(List.of("Arr. 48 %"), variants(shown(arrival(48, false, NOT_MEASURED), 12, CardsPlace.BARS).line()));
  }

  @Test
  public void everyBatteryFigureSaysItIsTheArrival()
  {
    final CarTripText low = arrival(8, true, MEASURED);
    final List<String> texts = variants(line(low));
    texts.addAll(variants(shown(low, 12, CardsPlace.BARS).line()));
    for (String text : texts)
    {
      assertTrue(text, text.contains("Arr.") || text.contains("arrivée"));
      assertFalse(text, text.contains("≈"));
    }
    assertEquals(TripBadge.Kind.ARRIVAL, badge(low).kind());
  }

  @Test
  public void theNextChargerAndTheDestinationAreNeverMixedUp()
  {
    final CarTripText.ChargingStop stop = new CarTripText.ChargingStop(85L, MEASURED);
    final NextStop next = new NextStop("Lidl", 85.0, null, 15.4, 1800L);
    final List<TripBadge> both = VoltCarTrip.toBadges(mContext, stop, next, 42.0);
    assertEquals(List.of(TripBadge.Kind.CHARGING_STOP, TripBadge.Kind.ARRIVAL),
                 both.stream().map(TripBadge::kind).toList());
    assertEquals(List.of("15 %", "42 %"), both.stream().map(TripBadge::text).toList());
    assertEquals(List.of("Borne dans 85\u00A0km", "À l'arrivée"), both.stream().map(TripBadge::label).toList());
    assertEquals(42, both.get(1).levelPercent());

    // A level nobody worked out is not shown, its distance is.
    final List<TripBadge> unknown =
        VoltCarTrip.toBadges(mContext, stop, new NextStop("Lidl", 85.0, null, null, null), null);
    assertEquals(1, unknown.size());
    assertEquals("85\u00A0km", unknown.get(0).text());
    assertEquals("Prochaine borne", unknown.get(0).label());

    // As on a direct trip: a tight arrival after the charges is not green.
    assertNotEquals(both.get(1).iconColor(), VoltCarTrip.toBadges(mContext, stop, next, 12.0).get(1).iconColor());
    assertEquals(List.of("Borne 15 % · Arr. 42 %", "Borne 15 %"),
                 variants(VoltCarTrip.show(mCar, stop, 120, next, 42.0, CardsPlace.BARS).line()));
  }

  @Test
  public void theColorOfTheArrivalFollowsTheMargin()
  {
    final int normal = VoltCarTrip.toBadges(mContext, arrival(48, false, MEASURED), null, null).get(0).iconColor();
    final int tight = VoltCarTrip.toBadges(mContext, arrival(12, true, MEASURED), null, null).get(0).iconColor();
    final int critical = VoltCarTrip.toBadges(mContext, arrival(3, true, MEASURED), null, null).get(0).iconColor();
    assertEquals(3, new HashSet<>(List.of(normal, tight, critical)).size());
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
    assertNull(shortfall.line());
    assertEquals("Recharge", shortfall.badges().get(0).text());
    assertEquals("Nécessaire pour arriver", shortfall.badges().get(0).label());
  }

  @Test
  public void onASharedScreenTheArrivalContinuesTheMinutes()
  {
    assertEquals(List.of("Arr. 48 %"), variants(shown(arrival(48, false, MEASURED), 12, CardsPlace.BARS).line()));
    assertEquals(List.of("Borne 85\u00A0km"),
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
      assertEquals(List.of("51 % à l'arrivée", "Arr. 51 %"), variants(shown.line()));
      assertEquals(List.of(), shown.badges());
      assertEquals(CarColor.YELLOW, shown(arrival(8, true, MEASURED), 12, place).line().icon().getTint());
      assertEquals(CarColor.GREEN,
                   shown(new CarTripText.ChargingStop(85L, MEASURED), 12, place).line().icon().getTint());
    }
  }

  @Test
  public void atTheDoorTheArrivalIsTheCurrentLevel()
  {
    for (CardsPlace place : CardsPlace.values())
    {
      assertEquals(VoltCarTrip.Shown.NOTHING, shown(arrival(8, true, MEASURED), 0.02, place));
      assertEquals(VoltCarTrip.Shown.NOTHING, shown(arrival(48, false, MEASURED), 0.02, place));
      assertNotEquals(VoltCarTrip.Shown.NOTHING, shown(new CarTripText.Shortfall(-1, MEASURED), 0.02, place));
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
      assertEquals(line.icon(), estimate.getTripIcon());
    }
  }
}
