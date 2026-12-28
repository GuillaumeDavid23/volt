package app.organicmaps.sdk.car.renderer;

/// Volt: where the host's cards are, remembered while VoltNav draws the trip itself: without the trip card, the host
/// may count the space under its other card as visible.
final class HostCards
{
  private int mWidth;
  private int mHeight;
  private CardsPlace mPlace = CardsPlace.UNKNOWN;
  private boolean mTripDrawn;

  CardsPlace getPlace()
  {
    return mPlace;
  }

  void setTripDrawn(boolean drawn)
  {
    mTripDrawn = drawn;
  }

  /// @return true when the place changed.
  boolean update(int left, int bottom, int width, int height)
  {
    final CardsPlace old = mPlace;
    final boolean resized = width != mWidth || height != mHeight;
    mWidth = width;
    mHeight = height;
    final CardsPlace place = CardsPlace.of(left, bottom, width, height);
    if (place != CardsPlace.UNKNOWN || resized || !mTripDrawn)
      mPlace = place;
    return old != mPlace;
  }
}
