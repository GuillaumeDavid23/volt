package app.organicmaps.sdk.car.renderer;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/// The areas are those Google's template host gave in the car emulator during guidance (tools/volt-e2e/car.sh).
public class CardsPlaceTest
{
  @Test
  public void aColumnOfCardsIsTheFullScreen()
  {
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(424, 88, 1396, 684, 1408, 792, 160));
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(388, 88, 1908, 612, 1920, 720, 160));
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(344, 88, 1012, 492, 1024, 600, 160));
  }

  /// The battery neither moves nor goes when the driver touches the screen.
  @Test
  public void theButtonsShownAfterATouchDoNotChangeIt()
  {
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(424, 164, 1320, 684, 1408, 792, 160));
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(388, 184, 1808, 612, 1920, 720, 160));
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(344, 164, 936, 492, 1024, 600, 160));
  }

  @Test
  public void aColumnThatLeavesNoRoomGivesTheLineToTheHost()
  {
    assertEquals(CardsPlace.NARROW_COLUMN, CardsPlace.of(344, 88, 720, 440, 740, 480, 160));
    // The same pixels, on a denser screen.
    assertEquals(CardsPlace.NARROW_COLUMN, CardsPlace.of(344, 88, 1012, 492, 1024, 600, 320));
    assertEquals(CardsPlace.NARROW_COLUMN, CardsPlace.of(344, 200, 1012, 340, 1024, 360, 160));
  }

  /// Android Auto on a Desktop Head Unit of 1280x720, the buttons shown left of the cards.
  @Test
  public void androidAutoLeavesTheRoomToo()
  {
    assertEquals(CardsPlace.LEFT_COLUMN, CardsPlace.of(664, 16, 1178, 684, 1190, 700, 160));
  }

  @Test
  public void aBarBelowAMapWithoutColumnIsASharedScreen()
  {
    assertEquals(CardsPlace.BARS, CardsPlace.of(0, 90, 568, 390, 568, 480, 160));
    assertEquals(CardsPlace.BARS, CardsPlace.of(16, 90, 552, 390, 568, 480, 160));
  }

  @Test
  public void nothingIsGuessedWithoutCards()
  {
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(0, 0, 0, 0, 0, 0, 0));
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(0, 0, 0, 0, 960, 480, 160));
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(0, 0, 960, 480, 960, 480, 160));
    assertEquals(CardsPlace.UNKNOWN, CardsPlace.of(16, 16, 944, 464, 960, 480, 160));
  }
}
