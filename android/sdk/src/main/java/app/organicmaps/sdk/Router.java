package app.organicmaps.sdk;

import androidx.annotation.NonNull;
import java.util.EnumSet;
import java.util.Set;

/**
 * Supported route profiles and their native identifiers. Route operations belong on the main thread.
 * Use {@link app.organicmaps.sdk.routing.RoutingController} to build and manage routes.
 */
public enum Router
{
  Vehicle(0),
  Pedestrian(1),
  Bicycle(2),
  Transit(3),
  Ruler(4);

  Router(int type)
  {
    this.type = type;
  }

  @NonNull
  private static volatile Set<Router> sOffered = EnumSet.allOf(Router.class);

  /**
   * VoltNav hook: the profiles the app offers; {@link #Vehicle} always is. Set before the maps are ready, so that a
   * profile saved by an earlier version is replaced too.
   */
  public static void offer(@NonNull Set<Router> routers)
  {
    sOffered = EnumSet.copyOf(routers);
  }

  /**
   * This profile when the app offers it, otherwise {@link #Vehicle}.
   */
  @NonNull
  public Router offered()
  {
    return sOffered.contains(this) ? this : Vehicle;
  }

  /**
   * The installed native profile, replaced first when the app no longer offers it.
   */
  @NonNull
  public static Router restore()
  {
    final Router installed = get();
    final Router router = installed.offered();
    if (router != installed)
      set(router);
    return router;
  }

  /**
   * Sets the native route profile; this alone does not build a route.
   */
  public static void set(@NonNull Router routerType)
  {
    nativeSet(routerType.type);
  }

  public static Router get()
  {
    return valueOf(nativeGet());
  }

  /**
   * The router type to present and gate on: while following a track it is the follow profile
   * (never Transit/Ruler), otherwise the same as {@link #get()}.
   */
  public static Router getRender()
  {
    return valueOf(Framework.nativeGetRenderRouterType());
  }

  /**
   * Returns the profile saved by the native routing framework.
   */
  public static Router getLastUsed()
  {
    return valueOf(nativeGetLastUsed());
  }

  /**
   * Chooses a suggested profile for two WGS84 positions in degrees; this does not build a route.
   */
  public static Router getBest(double srcLat, double srcLon, double dstLat, double dstLon)
  {
    return valueOf(nativeGetBest(srcLat, srcLon, dstLat, dstLon));
  }

  /**
   * Converts a native profile identifier.
   * @throws IllegalArgumentException for an unknown profile identifier
   */
  public static Router valueOf(int type)
  {
    for (Router router : values())
      if (router.type == type)
        return router;
    throw new IllegalArgumentException("Unknown router: " + type);
  }

  /**
   * Returns the native profile identifier used by JNI, rather than the enum ordinal.
   */
  public int getType()
  {
    return type;
  }

  private final int type;

  private static native void nativeSet(int routerType);

  private static native int nativeGet();

  private static native int nativeGetLastUsed();

  private static native int nativeGetBest(double srcLat, double srcLon, double dstLat, double dstLon);
}
