package app.organicmaps.sdk.car.renderer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/// A screen of 960 x 480: a column of cards of 380 on the left, buttons of 90 on the right after a touch.
public class HostCardsTest
{
  private static final long LATER = 10_000;

  private final HostCards mCards = new HostCards();
  private long mNow = LATER;

  private boolean atRest(int left)
  {
    return mCards.update(left, 944, 470, 960, 480, mNow);
  }

  private boolean touched(int left)
  {
    return mCards.update(left, 870, 470, 960, 480, mNow);
  }

  @Test
  public void theCardIsFoldedOnceTheButtonsLeaveAndComesBackWithThem()
  {
    assertTrue(touched(380));
    assertFalse(mCards.canFold());
    assertTrue(atRest(380));
    assertTrue(mCards.canFold());

    mCards.setFolded(true, mNow);
    mNow += LATER;
    assertTrue(touched(380));
    assertFalse(mCards.canFold());
  }

  /// Folded without this proof, the card and its cross could never come back.
  @Test
  public void aHostNeverSeenWithItsButtonsKeepsItsCard()
  {
    atRest(380);
    assertFalse(mCards.canFold());
    mCards.update(0, 0, 0, 960, 480, mNow);
    atRest(380);
    assertFalse(mCards.canFold());
  }

  @Test
  public void theSpaceOfTheFoldedCardDoesNotUnfoldIt()
  {
    touched(380);
    atRest(380);
    mCards.setFolded(true, mNow);
    assertFalse(atRest(0));
    assertEquals(CardsPlace.LEFT_COLUMN, mCards.getPlace());
    assertTrue(mCards.canFold());
    // With the card on screen, the area is believed again.
    mCards.setFolded(false, mNow);
    atRest(0);
    assertEquals(CardsPlace.UNKNOWN, mCards.getPlace());
  }

  @Test
  public void aSharedScreenKeepsTheCardOfTheHost()
  {
    touched(380);
    atRest(380);
    mCards.setFolded(true, mNow);
    assertTrue(mCards.update(0, 560, 390, 568, 480, mNow));
    assertEquals(CardsPlace.BARS, mCards.getPlace());
    assertFalse(mCards.canFold());
  }

  /// On a host that shows its buttons at each change of its cards, folding would never end.
  @Test
  public void aHostThatReactsToFoldingKeepsItsCard()
  {
    touched(380);
    atRest(380);
    for (int i = 0; i < 2; ++i)
    {
      assertTrue(mCards.canFold());
      mCards.setFolded(true, mNow);
      mNow += 300;
      touched(380);
      mCards.setFolded(false, mNow);
      mNow += LATER;
      atRest(380);
    }
    assertFalse(mCards.canFold());
  }

  @Test
  public void touchesOfTheDriverNeverStopTheFolding()
  {
    touched(380);
    for (int i = 0; i < 10; ++i)
    {
      atRest(380);
      assertTrue(mCards.canFold());
      mCards.setFolded(true, mNow);
      mNow += LATER;
      touched(380);
      mCards.setFolded(false, mNow);
    }
  }
}
