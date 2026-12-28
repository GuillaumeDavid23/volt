package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mockStatic;

import androidx.car.app.model.CarColor;
import androidx.car.app.navigation.model.Maneuver;
import androidx.car.app.navigation.model.Step;
import androidx.car.app.testing.TestCarContext;
import app.organicmaps.sdk.car.RoutingHelpers;
import app.organicmaps.sdk.car.RoutingUtils;
import app.organicmaps.sdk.routing.CarDirection;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.util.Distance;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Objects;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/// The second instruction: one line, which the host cuts.
@RunWith(RobolectricTestRunner.class)
public class VoltCarNextStepTest
{
  private final TestCarContext mContext = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());

  /// @return the instructions sent to the car.
  private List<String> cues(String street, CarDirection turn, String nextStreet) throws ReflectiveOperationException
  {
    final Distance km = new Distance(6.5, "6,5", (byte) Distance.Units.Kilometers.ordinal());
    final Constructor<?> constructor = RoutingInfo.class.getDeclaredConstructors()[0];
    constructor.setAccessible(true);
    final RoutingInfo info = (RoutingInfo) constructor.newInstance(
        km, km, "", street, null, nextStreet, null, 10.0, CarDirection.EnterRoundAbout, turn,
        app.organicmaps.sdk.routing.PedestrianDirection.NoTurn, 1, 420, null, 0.0, false, false, null);
    try (MockedStatic<RoutingHelpers> helpers = mockStatic(RoutingHelpers.class))
    {
      helpers.when(() -> RoutingHelpers.createDistance(any()))
          .thenReturn(androidx.car.app.model.Distance.create(6.5, androidx.car.app.model.Distance.UNIT_KILOMETERS));
      helpers.when(() -> RoutingHelpers.createManeuver(any(), any(), anyInt()))
          .thenReturn(new Maneuver.Builder(Maneuver.TYPE_STRAIGHT).build());
      return RoutingUtils.createTrip(mContext, info, null, CarColor.BLUE)
          .getSteps()
          .stream()
          .map(Step::getCue)
          .map(cue -> Objects.requireNonNull(cue).toString())
          .toList();
    }
  }

  @Test
  public void straightOnIsNotASecondInstruction() throws ReflectiveOperationException
  {
    assertEquals(List.of("Rue A"), cues("Rue A", CarDirection.GoStraight, "Rue A"));
    assertEquals(List.of("Rue A"), cues("Rue A", CarDirection.NoTurn, "> Arras, Lille"));
    assertEquals(List.of("Rue A"), cues("Rue A", CarDirection.TurnLeft, ""));
  }

  @Test
  public void aTurnShowsOneDirectionOnly() throws ReflectiveOperationException
  {
    assertEquals(List.of("Rue A", "Arras"), cues("Rue A", CarDirection.TurnLeft, "> Arras, Lille, Douai"));
    assertEquals(List.of("Rue A", "A 16 Arras"), cues("Rue A", CarDirection.TurnLeft, "A 16 > Arras, Lille"));
    assertEquals(List.of("Rue A", "12 : A 1 Paris"), cues("Rue A", CarDirection.TurnLeft, "12 : A 1 > Paris"));
    assertEquals(List.of("Rue A", "Rue B"), cues("Rue A", CarDirection.TurnLeft, "Rue B"));
  }
}
