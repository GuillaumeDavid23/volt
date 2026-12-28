package app.organicmaps.car.screens;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.OnClickDelegate;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.testing.TestCarContext;
import androidx.lifecycle.Lifecycle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.robolectric.shadows.ShadowLooper;

/// Volt: a car for the tests of whole trips. It asks the screen on top for its template as Android Auto does, touches
/// its buttons, and refuses what the host refuses: more than five screens in a row, or a list as the fifth. It is not
/// Google's host: the drawing and the exact rule for a refreshed screen are only seen on a head unit (CAR_TESTS.md).
final class VoltCarHost
{
  private static final int MAX_STEPS = 5;

  private record Shown(Screen screen, int step)
  {
  }

  @NonNull
  private final ScreenManager mManager;
  private final List<Shown> mShown = new ArrayList<>();
  private int mMostSteps;

  VoltCarHost(@NonNull TestCarContext context)
  {
    mManager = context.getCarService(ScreenManager.class);
    // Screens pushed from now on get the lifecycle they have in a car.
    context.getLifecycleOwner().mRegistry.setCurrentState(Lifecycle.State.RESUMED);
  }

  /// @return what the car shows now.
  @NonNull
  Template look()
  {
    ShadowLooper.idleMainLooper();
    final Screen top = mManager.getTop();
    final Template template = top.onGetTemplate();
    // Work posted while the screen was drawn may have opened another one.
    ShadowLooper.idleMainLooper();
    if (mManager.getTop() != top)
      return look();
    count(top, template);
    return template;
  }

  /// As TemplateValidator in Google's source: an earlier screen shown again takes its count back, the guidance starts
  /// a new count.
  private void count(@NonNull Screen screen, @NonNull Template template)
  {
    final Template content = content(template);
    int known = mShown.size() - 1;
    while (known >= 0 && mShown.get(known).screen() != screen)
      --known;
    if (known >= 0)
      mShown.subList(known + 1, mShown.size()).clear();
    else
    {
      final int last = mShown.isEmpty() ? 0 : mShown.get(mShown.size() - 1).step();
      mShown.add(new Shown(screen, content instanceof NavigationTemplate ? 1 : last + 1));
    }
    final int step = mShown.get(mShown.size() - 1).step();
    mMostSteps = Math.max(mMostSteps, step);
    assertTrue("The host closes the app: " + mShown, step <= MAX_STEPS);
    assertTrue("The host refuses this as the fifth screen: " + content,
               step < MAX_STEPS || content instanceof PaneTemplate || content instanceof MessageTemplate);
  }

  int mostSteps()
  {
    return mMostSteps;
  }

  @NonNull
  Screen screen()
  {
    look();
    return mManager.getTop();
  }

  void touchTile(@NonNull String title)
  {
    final GridTemplate grid = (GridTemplate) content(look());
    final GridItem tile = Objects.requireNonNull(grid.getSingleList())
                              .getItems()
                              .stream()
                              .map(GridItem.class ::cast)
                              .filter(item -> title.equals(String.valueOf(item.getTitle())))
                              .findFirst()
                              .orElseThrow(() -> new AssertionError("No tile " + title));
    click(tile.getOnClickDelegate());
  }

  /// A button with a text, on a trip or a question.
  void touchButton(@NonNull String title)
  {
    click(buttons()
              .stream()
              .filter(action -> title.equals(String.valueOf(action.getTitle())))
              .findFirst()
              .orElseThrow(() -> new AssertionError("No button " + title))
              .getOnClickDelegate());
  }

  @NonNull
  List<Action> buttons()
  {
    final Template content = content(look());
    return content instanceof MessageTemplate message ? message.getActions()
                                                      : ((PaneTemplate) content).getPane().getActions();
  }

  /// The last button of the guidance, a cross.
  void touchStop()
  {
    final List<Action> strip = Objects.requireNonNull(((NavigationTemplate) look()).getActionStrip()).getActions();
    assertFalse(strip.isEmpty());
    click(strip.get(strip.size() - 1).getOnClickDelegate());
  }

  void type(@NonNull String text)
  {
    ((SearchTemplate) look()).getSearchCallbackDelegate().sendSearchSubmitted(text, new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
  }

  void click(OnClickDelegate delegate)
  {
    Objects.requireNonNull(delegate).sendClick(new OnDoneCallback() {});
    ShadowLooper.idleMainLooper();
  }

  @NonNull
  static Template content(@NonNull Template template)
  {
    return template instanceof MapWithContentTemplate map ? map.getContentTemplate() : template;
  }
}
