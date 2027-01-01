package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.car.app.ScreenManager;

/// The host closes an app that shows more than five different templates in a row, or a list as the fifth. It only
/// counts back when an earlier screen is shown again: popping the stack without showing one gives nothing back.
/// See ANDROID_AUTO.md, « Nombre d'écrans ».
public final class VoltCarSteps
{
  private static final int MAX_STEPS = 5;

  private VoltCarSteps() {}

  /// @param next the longest way on from the top screen, lists included.
  static boolean hasRoomFor(@NonNull ScreenManager manager, int next)
  {
    return manager.getStackSize() + next < MAX_STEPS;
  }

  /// Runs [open] on the home screen, once the host has it back and counts from there.
  public static void fromHome(@NonNull ScreenManager manager, @NonNull Runnable open)
  {
    final boolean isHome = manager.getTop() instanceof MapScreen;
    manager.popToRoot();
    if (!isHome && manager.getTop() instanceof MapScreen home)
      home.runOnceShown(open);
    else
      open.run();
  }
}
