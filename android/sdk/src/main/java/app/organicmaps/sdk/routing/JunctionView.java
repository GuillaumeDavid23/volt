package app.organicmaps.sdk.routing;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

/** VoltNav: the roads around the next fork of the route, as the map gives them (docs/volt/JUNCTION_VIEW.md). */
// Called from JNI.
@Keep
@SuppressWarnings("unused")
public final class JunctionView
{
  /** A road, as x, y pairs in meters: origin at the fork, y ahead, x to the right, in the driving direction. */
  @Keep
  public static final class Road
  {
    @NonNull
    public final float[] points;
    public final boolean joins;
    public final boolean isLink;
    // 0 when the map does not tell.
    public final int lanes;
    @NonNull
    public final String exit;
    @NonNull
    public final String ref;
    @NonNull
    public final String destinationRef;
    @NonNull
    public final String destination;

    public Road(@NonNull float[] points, boolean joins, boolean isLink, int lanes, @NonNull String exit,
                @NonNull String ref, @NonNull String destinationRef, @NonNull String destination)
    {
      this.points = points;
      this.joins = joins;
      this.isLink = isLink;
      this.lanes = lanes;
      this.exit = exit;
      this.ref = ref;
      this.destinationRef = destinationRef;
      this.destination = destination;
    }
  }

  // Side of the route's road at the fork.
  public final boolean onRight;
  public final double distanceMeters;
  // Point of the route that is the fork.
  public final int forkIndex;
  // Just before the fork, 0 when the map does not tell.
  public final int lanesBefore;
  // Meters before the fork from which the road has its lanes. Further back they may not exist yet.
  public final float lanesSince;
  @NonNull
  public final Road route;
  @NonNull
  public final Road[] others;

  public JunctionView(boolean onRight, double distanceMeters, int forkIndex, int lanesBefore, float lanesSince,
                      @NonNull Road route, @NonNull Road[] others)
  {
    this.onRight = onRight;
    this.distanceMeters = distanceMeters;
    this.forkIndex = forkIndex;
    this.lanesBefore = lanesBefore;
    this.lanesSince = lanesSince;
    this.route = route;
    this.others = others;
  }
}
