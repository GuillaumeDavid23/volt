package app.organicmaps.sdk.car.renderer;

/// Volt: what the host shows over the map, read from the area it leaves visible, as the library tells nothing else.
/// Its buttons come on the right after a touch and leave after a while: the trip card can be folded without them.
/// Folding is only allowed once the host has been seen doing so, or the card could never come back.
final class HostCards
{
  private static final double MIN_BUTTONS = 0.05;
  private static final long SOON_MS = 1500;
  private static final int MAX_REACTIONS = 2;

  private int mWidth;
  private int mHeight;
  private CardsPlace mPlace = CardsPlace.UNKNOWN;
  private boolean mButtons;
  private boolean mButtonsSeen;
  private boolean mFolded;
  private long mFoldedAt;
  // Folding itself brings the buttons on this host: it would fold and unfold for ever.
  private int mReactions;

  CardsPlace getPlace()
  {
    return mPlace;
  }

  boolean canFold()
  {
    return mPlace == CardsPlace.LEFT_COLUMN && mButtonsSeen && !mButtons && mReactions < MAX_REACTIONS;
  }

  void setFolded(boolean folded, long nowMs)
  {
    if (folded && !mFolded)
      mFoldedAt = nowMs;
    mFolded = folded;
  }

  /// @return true when the place or the right to fold changed.
  boolean update(int left, int right, int bottom, int width, int height, long nowMs)
  {
    final CardsPlace oldPlace = mPlace;
    final boolean couldFold = canFold();
    final boolean resized = width != mWidth || height != mHeight;
    mWidth = width;
    mHeight = height;
    final CardsPlace place = CardsPlace.of(left, bottom, width, height);
    // Without the trip card, the host may count the space under its other card as visible.
    if (place != CardsPlace.UNKNOWN || resized || !mFolded)
      mPlace = place;
    if (right > 0 && width > 0)
    {
      final boolean buttons = width - right >= width * MIN_BUTTONS;
      if (buttons && !mButtons && mFolded && nowMs - mFoldedAt < SOON_MS)
        ++mReactions;
      mButtons = buttons;
      mButtonsSeen |= buttons;
    }
    return oldPlace != mPlace || couldFold != canFold();
  }
}
