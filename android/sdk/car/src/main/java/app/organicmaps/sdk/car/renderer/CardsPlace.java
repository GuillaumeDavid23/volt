package app.organicmaps.sdk.car.renderer;

/// Volt: where the host puts its cards over the map. The library does not tell it: it is read from the area of the map
/// that the host leaves visible.
public enum CardsPlace
{
  /// Not known yet, or none of the others.
  UNKNOWN,
  /// Cards in a column on the left, and room on their right for the battery and the speed: the full screen.
  LEFT_COLUMN,
  /// Cards in a column that leaves too little of the map.
  NARROW_COLUMN,
  /// Cards as wide as the map, above and below it: a screen shared with another app. The trip card has one line.
  BARS;

  private static final double MIN_COLUMN = 0.2;
  private static final double MIN_BAR = 0.08;
  // Width: TripBadgesView with two lines, a gap and the speed sign. Height: the badges, the car and the road ahead.
  static final int MIN_MAP_WIDTH_DP = 430;
  static final int MIN_MAP_HEIGHT_DP = 250;
  private static final int DP_DPI = 160;

  /// @param left, top, right and bottom of the visible area, width and height of the whole surface, in pixels.
  static CardsPlace of(int left, int top, int right, int bottom, int width, int height, int dpi)
  {
    if (width <= 0 || height <= 0 || bottom <= 0)
      return UNKNOWN;
    if (left >= width * MIN_COLUMN)
      return (right - left) * DP_DPI >= MIN_MAP_WIDTH_DP * dpi && (bottom - top) * DP_DPI >= MIN_MAP_HEIGHT_DP * dpi
        ? LEFT_COLUMN
        : NARROW_COLUMN;
    return height - bottom >= height * MIN_BAR ? BARS : UNKNOWN;
  }
}
