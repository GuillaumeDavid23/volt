package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import androidx.car.app.model.CarIcon;
import androidx.car.app.testing.TestCarContext;
import app.organicmaps.sdk.routing.JunctionView;
import app.organicmaps.sdk.routing.RoutingInfo;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/// Volt: the car gets one still image for a fork, and none when nothing is sure.
@RunWith(RobolectricTestRunner.class)
public class VoltCarJunctionTest
{
  private int mReady;
  private final VoltCarJunction mJunction =
      new VoltCarJunction(TestCarContext.createCarContext(RuntimeEnvironment.getApplication()), () -> mReady++);

  private static JunctionView.Road road(float... points)
  {
    return new JunctionView.Road(points, false, true, 0, "", "", "", "");
  }

  private static RoutingInfo at(double meters, float farX) throws Exception
  {
    final JunctionView view = new JunctionView(true, meters, 1, 0, 0f, road(0, -180, 0, 0, 10, 60, farX, 200),
                                               new JunctionView.Road[] {road(0, 0, 0, 100, 0, 250)});
    final RoutingInfo info = mock(RoutingInfo.class);
    final Field field = RoutingInfo.class.getField("junctionView");
    field.setAccessible(true);
    field.set(info, view);
    return info;
  }

  private void waitForImage(int count) throws Exception
  {
    for (int i = 0; i < 200 && mReady < count; ++i)
    {
      Thread.sleep(20);
      shadowOf(Looper.getMainLooper()).idle();
    }
    assertEquals(count, mReady);
  }

  @Test
  public void oneImageForAFork() throws Exception
  {
    assertNull(mJunction.getImage());
    mJunction.update(at(400, 60));
    waitForImage(1);
    final CarIcon image = mJunction.getImage();
    assertNotNull(image);

    mJunction.update(at(200, 60));
    shadowOf(Looper.getMainLooper()).idle();
    assertSame(image, mJunction.getImage());

    mJunction.update(at(450, 80));
    assertNull("the image of the last fork must not stay", mJunction.getImage());
    waitForImage(2);
    assertNotNull(mJunction.getImage());
  }

  @Test
  public void noImageAfterTheForkOrWithoutAPosition() throws Exception
  {
    mJunction.update(at(400, 60));
    waitForImage(1);
    mJunction.update(null);
    assertNull(mJunction.getImage());

    // The image that arrives too late is not shown either.
    mJunction.update(at(400, 90));
    mJunction.update(null);
    Thread.sleep(500);
    shadowOf(Looper.getMainLooper()).idle();
    assertNull(mJunction.getImage());
  }
}
