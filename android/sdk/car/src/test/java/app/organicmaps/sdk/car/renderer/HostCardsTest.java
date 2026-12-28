package app.organicmaps.sdk.car.renderer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/// A screen of 960 x 480 with a column of cards of 380 on the left.
public class HostCardsTest
{
  private final HostCards mCards = new HostCards();

  @Test
  public void theSpaceOfTheMissingTripCardDoesNotBringItBack()
  {
    assertTrue(mCards.update(380, 470, 960, 480));
    mCards.setTripDrawn(true);
    assertFalse(mCards.update(0, 470, 960, 480));
    assertEquals(CardsPlace.LEFT_COLUMN, mCards.getPlace());
    // With the card of the host on screen, the area is believed again.
    mCards.setTripDrawn(false);
    assertTrue(mCards.update(0, 470, 960, 480));
    assertEquals(CardsPlace.UNKNOWN, mCards.getPlace());
  }

  @Test
  public void aSharedScreenIsSeenWhileTheTripIsDrawn()
  {
    mCards.update(380, 470, 960, 480);
    mCards.setTripDrawn(true);
    assertTrue(mCards.update(0, 390, 568, 480));
    assertEquals(CardsPlace.BARS, mCards.getPlace());
  }

  @Test
  public void aNewSizeForgetsThePlace()
  {
    mCards.update(380, 470, 960, 480);
    mCards.setTripDrawn(true);
    assertTrue(mCards.update(0, 720, 1280, 720));
    assertEquals(CardsPlace.UNKNOWN, mCards.getPlace());
  }
}
