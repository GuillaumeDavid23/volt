package app.organicmaps.sdk;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.util.EnumSet;
import org.junit.After;
import org.junit.Test;
import org.mockito.MockedStatic;

/** A profile the app no longer offers: saved by an earlier version, or asked by a link. */
public class RouterOfferTest
{
  @After
  public void offerEverything()
  {
    Router.offer(EnumSet.allOf(Router.class));
  }

  @Test
  public void onlyTheOfferedProfilesStay()
  {
    for (Router router : Router.values())
      assertEquals(router, router.offered());
    Router.offer(EnumSet.of(Router.Vehicle));
    for (Router router : Router.values())
      assertEquals(Router.Vehicle, router.offered());
  }

  @Test
  public void aSavedWalkGoesBackToTheCar()
  {
    Router.offer(EnumSet.of(Router.Vehicle));
    assertEquals(Router.Vehicle, start(Router.Pedestrian, true));
    assertEquals(Router.Vehicle, start(Router.Vehicle, false));
  }

  @Test
  public void anOfferedProfileIsKept()
  {
    assertEquals(Router.Bicycle, start(Router.Bicycle, false));
  }

  private static Router start(Router saved, boolean replaced)
  {
    try (MockedStatic<Router> router = mockStatic(Router.class, CALLS_REAL_METHODS))
    {
      router.when(Router::get).thenReturn(saved);
      router.when(() -> Router.set(Router.Vehicle)).thenAnswer(call -> null);
      final Router restored = Router.restore();
      router.verify(() -> Router.set(Router.Vehicle), replaced ? times(1) : never());
      return restored;
    }
  }
}
