package app.organicmaps.car.junction;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import app.organicmaps.sdk.routing.JunctionView;
import app.organicmaps.sdk.routing.LaneInfo;
import app.organicmaps.sdk.routing.LaneWay;
import app.organicmaps.sdk.routing.RoutingInfo;
import fr.hexoria.volt.ev.nav.junction.ForkSide;
import fr.hexoria.volt.ev.nav.junction.JunctionData;
import fr.hexoria.volt.ev.nav.junction.JunctionLabel;
import fr.hexoria.volt.ev.nav.junction.JunctionLane;
import fr.hexoria.volt.ev.nav.junction.JunctionRoad;
import fr.hexoria.volt.ev.tables.RemoteFeature;
import fr.hexoria.volt.ev.tables.RemoteSettings;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/// Volt: from the objects of the engine to the ones of the junction view. It only converts.
public final class VoltJunctions
{
  private VoltJunctions() {}

  /// Null without a junction view, or when the published settings turn it off (docs/volt/REMOTE_UPDATES.md).
  @Nullable
  public static JunctionView of(@Nullable RoutingInfo info)
  {
    return info == null || !RemoteSettings.isOn(RemoteFeature.JUNCTION_VIEW) ? null : info.junctionView;
  }

  @NonNull
  public static JunctionData convert(@NonNull JunctionView view, @Nullable LaneInfo[] lanes)
  {
    final List<JunctionRoad> others = new ArrayList<>();
    for (JunctionView.Road road : view.others)
      others.add(convert(road));
    final List<JunctionLane> junctionLanes = new ArrayList<>();
    if (lanes != null)
      for (LaneInfo lane : lanes)
        junctionLanes.add(convert(lane));
    return new JunctionData(view.onRight ? ForkSide.RIGHT : ForkSide.LEFT, convert(view.route), view.forkIndex, others,
                            junctionLanes, view.lanesBefore, view.lanesSince);
  }

  @NonNull
  private static JunctionRoad convert(@NonNull JunctionView.Road road)
  {
    return new JunctionRoad(road.points, road.joins, road.isLink, road.lanes,
                            new JunctionLabel(road.exit, road.ref, road.destinationRef, road.destination));
  }

  @NonNull
  private static JunctionLane convert(@NonNull LaneInfo lane)
  {
    final Set<fr.hexoria.volt.ev.nav.junction.LaneWay> ways =
        EnumSet.noneOf(fr.hexoria.volt.ev.nav.junction.LaneWay.class);
    for (LaneWay way : lane.mLaneWays)
      if (convert(way) != null)
        ways.add(convert(way));
    return new JunctionLane(ways, convert(lane.mActiveLaneWay));
  }

  @Nullable
  private static fr.hexoria.volt.ev.nav.junction.LaneWay convert(@NonNull LaneWay way)
  {
    return switch (way)
    {
      case None -> null;
      case ReverseLeft, SharpLeft, Left, MergeToLeft, SlightLeft -> fr.hexoria.volt.ev.nav.junction.LaneWay.LEFT;
      case Through -> fr.hexoria.volt.ev.nav.junction.LaneWay.THROUGH;
      case SlightRight, MergeToRight, Right, SharpRight, ReverseRight -> fr.hexoria.volt.ev.nav.junction.LaneWay.RIGHT;
    };
  }
}
