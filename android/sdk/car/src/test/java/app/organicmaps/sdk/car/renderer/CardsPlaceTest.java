package app.organicmaps.sdk.car.renderer;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CardsPlaceTest
{
  @Test
  public void aColumnOfCardsIsTheFullScreen()
  {
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(380, 480, 960, 480));
    // The buttons shown after a touch, or a bar below, do not change it.
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(380, 420, 960, 480));
  }

  @Test
  public void aBarBelowAMapWithoutColumnIsASharedScreen()
  {
    assertEquals(CardsPlace.BARS, CardsPlace.of(0, 390, 568, 480));
    assertEquals(CardsPlace.BARS, CardsPlace.of(16, 390, 568, 480));
  }

  @Test
  public void nothingIsGuessedWithoutCards()
  {
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(0, 0, 0, 0));
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(0, 0, 960, 480));
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(0, 480, 960, 480));
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(16, 464, 960, 480));
  }
}
