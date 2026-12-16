package app.organicmaps.car.util;

import androidx.car.app.model.CarColor;

public final class Colors
{
  public static final CarColor DEFAULT = CarColor.DEFAULT;
  public static final CarColor DISTANCE = CarColor.BLUE;
  public static final CarColor LOCATION_TINT = CarColor.BLUE;
  public static final CarColor OPENING_HOURS_OPEN = CarColor.GREEN;
  public static final CarColor OPENING_HOURS_CLOSES_SOON = CarColor.YELLOW;
  public static final CarColor OPENING_HOURS_CLOSED = CarColor.RED;
  // Volt: brand blue (volt_brand day/night) and navy maneuver card (volt_toolbar). The host may replace a custom
  // color that fails its contrast check; standard colors stay for text spans, which hosts restrict more.
  public static final CarColor START_NAVIGATION = CarColor.createCustom(0xFF0A72E8, 0xFF2E9BFF);
  public static final CarColor NAVIGATION_TEMPLATE_BACKGROUND = CarColor.createCustom(0xFF0D1726, 0xFF0A111C);
  public static final CarColor BUTTON_ACCEPT = CarColor.GREEN;

  private Colors() {}
}
