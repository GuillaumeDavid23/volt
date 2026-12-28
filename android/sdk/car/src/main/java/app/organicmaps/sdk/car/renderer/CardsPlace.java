package app.organicmaps.sdk.car.renderer;

/// Volt: where the host puts its cards over the map. The library does not tell it: it is read from the area of the map
/// that the host leaves visible.
public enum CardsPlace
{
  /// Not known yet, or neither of the two others.
  UNKNOWN,
  /// Cards in a column on the left, the map on their right: the full screen.
  LEFT_COLUMN,
  /// Cards as wide as the map, above and below it: a screen shared with another app. The trip card has one line.
  BARS;

  private static final double MIN_COLUMN = 0.2;
  private static final double MIN_BAR = 0.08;

  /// @param left and bottom of the visible area, width and height of the whole surface, in pixels.
  static CardsPlace of(int left, int bottom, int width, int height)
  {
    if (width <= 0 || height <= 0 || bottom <= 0)
      return UNKNOWN;
    if (left >= width * MIN_COLUMN)
      return LEFT_COLUMN;
    return height - bottom >= height * MIN_BAR ? BARS : UNKNOWN;
  }
}
