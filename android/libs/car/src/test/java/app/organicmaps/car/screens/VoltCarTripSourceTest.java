package app.organicmaps.car.screens;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.nav.NavTripSummary;
import fr.hexoria.volt.ev.nav.StopAhead;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.After;
import org.junit.Test;

/// Android Auto must show the phone's arrival: 2 h of driving and a planned 40 min charge is 2 h 40, not 2 h.
public class VoltCarTripSourceTest
{
  private static final int DRIVE_S = 7200;
  private static final long CHARGE_S = 2400;

  @After
  public void clear()
  {
    VoltCarTripSource.set(null);
  }

  @Test
  public void theArrivalCountsThePlannedChargeLikeThePhone() throws ReflectiveOperationException
  {
    final RoutingInfo info = info(DRIVE_S);
    final NavTripSummary phone = NavTripSummary.Companion.compute(
        0L, DRIVE_S, 150.0, List.of(new StopAhead("IONITY", 80.0, 12.0, CHARGE_S)), null);
    VoltCarTripSource.set(i -> phone);
    assertEquals(DRIVE_S + CHARGE_S, VoltCarTripSource.destinationSeconds(info));
    assertEquals(phone.getTimes().getTotalSeconds(), VoltCarTripSource.destinationSeconds(info));
  }

  @Test
  public void withoutAPlanTheRouterTimeIsKept() throws ReflectiveOperationException
  {
    final RoutingInfo info = info(DRIVE_S);
    assertEquals(DRIVE_S, VoltCarTripSource.destinationSeconds(info));
    VoltCarTripSource.set(i -> null);
    assertEquals(DRIVE_S, VoltCarTripSource.destinationSeconds(info));
  }

  private static RoutingInfo info(int totalSeconds) throws ReflectiveOperationException
  {
    final RoutingInfo info = mock(RoutingInfo.class);
    final Field field = RoutingInfo.class.getDeclaredField("totalTimeInSeconds");
    field.setAccessible(true);
    field.setInt(info, totalSeconds);
    return info;
  }
}
