package app.organicmaps.routing;

import static app.organicmaps.sdk.util.Utils.dimen;

import android.location.Location;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;
import app.organicmaps.MwmApplication;
import app.organicmaps.R;
import app.organicmaps.maplayer.MapButtonsViewModel;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.Router;
import app.organicmaps.sdk.bookmarks.data.MapObject;
import app.organicmaps.sdk.maplayer.traffic.TrafficManager;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.util.StringUtils;
import app.organicmaps.sdk.widget.roadshield.RoadShieldUtils;
import app.organicmaps.sdk.widgets.lanes.LanesView;
import app.organicmaps.sdk.widgets.speedlimit.CombinedSpeedView;
import app.organicmaps.sdk.widgets.speedlimit.CombinedSpeedViewController;
import app.organicmaps.sdk.widgets.speedlimit.Shape;
import app.organicmaps.util.UiUtils;
import app.organicmaps.util.Utils;
import app.organicmaps.util.WindowInsetUtils;
import app.organicmaps.util.WindowInsetUtils.BaselinePaddingInsetsListener;
import app.organicmaps.widget.menu.NavMenu;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import fr.hexoria.volt.app.VoltGuidanceSignal;
import fr.hexoria.volt.app.VoltJunctionOverlay;
import fr.hexoria.volt.ev.nav.GuidanceSignal;

public class NavigationController implements TrafficManager.TrafficCallback, NavMenu.NavMenuListener
{
  private final View mFrame;

  private final ImageView mNextTurnImage;
  private final TextView mNextTurnDistance;

  private final View mNextNextTurnFrame;
  private final ImageView mNextNextTurnImage;
  // Volt (Alpha 4.5): street of the « Then » line of the banner.
  private final TextView mNextNextStreet;

  private final View mStreetFrame;
  private final TextView mNextStreet;
  @Nullable
  private String mManeuverText;
  @NonNull
  private final TextView mManeuverTextView;

  @NonNull
  private final LanesView mLanesView;
  @NonNull
  private final CombinedSpeedView mSpeedView;
  @NonNull
  private final CombinedSpeedViewController mSpeedController;

  private final MapButtonsViewModel mMapButtonsViewModel;
  private final ViewGroup mTopFrame;
  private final View mNextTurnContainer;

  private final NavMenu mNavMenu;
  // Volt: the road ahead at the forks of fast roads.
  @NonNull
  private final VoltJunctionOverlay mJunctionView;
  private boolean mRestoreExpanded;
  View.OnClickListener mOnSettingsClickListener;
  View.OnClickListener mOnVoiceSettingsClickListener;

  public NavigationController(AppCompatActivity activity, View.OnClickListener onSettingsClickListener,
                              View.OnClickListener onVoiceSettingsClickListener,
                              NavMenu.OnMenuSizeChangedListener onMenuSizeChangedListener)
  {
    mMapButtonsViewModel = new ViewModelProvider(activity).get(MapButtonsViewModel.class);

    mFrame = activity.findViewById(R.id.navigation_frame);
    mNavMenu = new NavMenu(activity, this, onMenuSizeChangedListener);
    mOnSettingsClickListener = onSettingsClickListener;
    mOnVoiceSettingsClickListener = onVoiceSettingsClickListener;

    // Top frame
    mTopFrame = mFrame.findViewById(R.id.nav_top_frame);
    mTopFrame.addOnLayoutChangeListener(
        (v, l, t, r, b, ol, ot, or, ob) -> mMapButtonsViewModel.setTopHeaderHeight(computeNavContentHeight()));
    View turnFrame = mTopFrame.findViewById(R.id.nav_next_turn_frame);
    mNextTurnImage = turnFrame.findViewById(R.id.turn);
    mNextTurnDistance = turnFrame.findViewById(R.id.distance);
    mManeuverTextView = turnFrame.findViewById(R.id.volt_maneuver_text);

    mNextNextTurnFrame = mTopFrame.findViewById(R.id.nav_next_next_turn_frame);
    mNextNextTurnImage = mNextNextTurnFrame.findViewById(R.id.turn);
    mNextNextStreet = mNextNextTurnFrame.findViewById(R.id.volt_nav_then_street);

    mStreetFrame = mTopFrame.findViewById(R.id.street_frame);
    mNextStreet = mStreetFrame.findViewById(R.id.street);

    mLanesView = mTopFrame.findViewById(R.id.lanes);
    mJunctionView = mFrame.findViewById(R.id.volt_junction_view);

    mSpeedView = mTopFrame.findViewById(R.id.nav_speed_limit);
    mSpeedController = new CombinedSpeedViewController(mSpeedView);
    updateCurrentSpeed();
    VoltGuidanceSignal.observe(activity, this::onPositionLostOrBack);

    mJunctionView.setNeighbors(mStreetFrame, mFrame.findViewById(R.id.nav_bottom_sheet));

    // Blank rectangle below the navbar that hides menu content behind it.
    final View navigationBarBackground = mFrame.findViewById(R.id.nav_bottom_sheet_nav_bar);
    final View navBottomSheet = mFrame.findViewById(R.id.nav_bottom_sheet);
    mNextTurnContainer = mFrame.findViewById(R.id.nav_next_turn_container);

    ViewCompat.setOnApplyWindowInsetsListener(mStreetFrame, BaselinePaddingInsetsListener.excludeBottom());

    ViewCompat.setOnApplyWindowInsetsListener(mTopFrame, (v, windowInsets) -> {
      final Insets safeDrawing = windowInsets.getInsets(WindowInsetUtils.TYPE_SAFE_DRAWING);
      // Pad the start edge (LTR: left, RTL: right) so the next-turn container clears side
      // cutouts and system bars regardless of layout direction.
      final boolean isRtl = v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
      final int startInset = isRtl ? safeDrawing.right : safeDrawing.left;
      mNextTurnContainer.setPaddingRelative(startInset, mNextTurnContainer.getPaddingTop(),
                                            mNextTurnContainer.getPaddingEnd(), mNextTurnContainer.getPaddingBottom());
      return windowInsets;
    });

    ViewCompat.setOnApplyWindowInsetsListener(navigationBarBackground, (v, windowInsets) -> {
      final ViewGroup.LayoutParams lp = v.getLayoutParams();
      lp.height = windowInsets.getInsets(WindowInsetUtils.TYPE_SAFE_DRAWING).bottom;
      v.setLayoutParams(lp);
      return windowInsets;
    });

    // navBottomSheet.getWidth() is 0 on the first inset dispatch (layout hasn't run yet),
    // so mirror the width through a layout listener instead of reading it inline.
    navBottomSheet.addOnLayoutChangeListener((v, l, t, r, b, oL, oT, oR, oB) -> {
      final int width = r - l;
      final ViewGroup.LayoutParams lp = navigationBarBackground.getLayoutParams();
      if (lp.width != width)
      {
        lp.width = width;
        navigationBarBackground.setLayoutParams(lp);
      }
    });
  }

  // The search sheet must clear the lowest visible child, including layout offsets and overlaps.
  private int computeNavContentHeight()
  {
    return UiUtils.isVisible(mFrame) ? lowestVisibleChildBottom(mTopFrame) : 0;
  }

  @VisibleForTesting
  static int lowestVisibleChildBottom(@NonNull ViewGroup parent)
  {
    int bottom = 0;
    for (int i = 0; i < parent.getChildCount(); ++i)
    {
      final View child = parent.getChildAt(i);
      if (UiUtils.isVisible(child))
        bottom = Math.max(bottom, child.getBottom());
    }
    return bottom;
  }

  private void updateVehicle(@NonNull RoutingInfo info)
  {
    mNextTurnDistance.setText(Utils.formatDistance(mFrame.getContext(), info.distToTurn));
    mNextTurnImage.setImageResource(info.carDirection.getTurnRes(info.exitNum));
    mManeuverText = fr.hexoria.volt.app.VoltManeuverText.of(mFrame.getContext(), info.carDirection, info.exitNum);
    ((View) mNextTurnImage.getParent())
        .setContentDescription(mFrame.getContext().getString(
            R.string.volt_maneuver_in, mManeuverText, Utils.formatDistance(mFrame.getContext(), info.distToTurn)));

    final boolean showNextNextTurn = info.hasNextNextTurn();
    UiUtils.showIf(showNextNextTurn, mNextNextTurnFrame);
    if (showNextNextTurn)
    {
      mNextNextTurnImage.setImageResource(info.nextCarDirection.getTurnRes());
      mNextNextStreet.setText(RoadShieldUtils.createStreetTextWithShields(
          info.nextNextStreet, info.nextNextStreetRoadShields, mNextNextStreet.getTextSize()));
    }

    final Location location = MwmApplication.from(mFrame.getContext()).getLocationHelper().getSavedLocation();
    mJunctionView.update(info, location == null ? 0f : location.getSpeed());
    mLanesView.setLanes(mJunctionView.getShowsLanes() ? null : info.lanes);

    updateSpeedLimit(info);
  }

  private void updatePedestrian(@NonNull RoutingInfo info)
  {
    mNextTurnDistance.setText(Utils.formatDistance(mFrame.getContext(), info.distToTurn));
    mNextTurnImage.setImageResource(info.pedestrianDirection.getTurnRes());
    mManeuverText = null;
    mJunctionView.update(null, 0f);
    UiUtils.hide(mNextNextTurnFrame);
  }

  public void update(@Nullable RoutingInfo info)
  {
    // Track navigation uses its follow profile, which may differ from the selected router.
    final boolean isPedestrian = Router.getRender() == Router.Pedestrian;
    UiUtils.showIf(!isPedestrian, mSpeedView);

    if (info == null)
      return;

    // Volt: no position, or off the route: said so, instead of the last figures or a « straight on » made up.
    final GuidanceSignal signal = VoltGuidanceSignal.of(info);
    mNextTurnImage.setAlpha(signal == GuidanceSignal.LIVE ? 1f : 0.4f);
    if (signal != GuidanceSignal.LIVE)
    {
      showSignal(signal, info);
      return;
    }

    if (isPedestrian)
      updatePedestrian(info);
    else
      updateVehicle(info);

    updateStreetView(info);
    mNavMenu.update(info);
  }

  // Volt: the bottom panel keeps its last figures, dimmed: those of a route being replaced count from its start.
  private void showSignal(@NonNull GuidanceSignal signal, @NonNull RoutingInfo info)
  {
    final String title = VoltGuidanceSignal.title(mFrame.getContext(), signal);
    final String hint = VoltGuidanceSignal.hint(mFrame.getContext(), signal, info);
    if (signal != GuidanceSignal.POSITION_LOST)
      mNextTurnImage.setImageResource(R.drawable.ic_volt_route);
    mNextTurnDistance.setText(title);
    ((View) mNextTurnImage.getParent()).setContentDescription(title + ". " + hint);
    UiUtils.setTextAndShow(mNextStreet, hint);
    UiUtils.hide(mManeuverTextView, mNextNextTurnFrame);
    mLanesView.setLanes(null);
    mJunctionView.update(null, 0f);
    mSpeedController.setSpeedLimit(null);
    mSpeedController.setAlertForced(false);
    if (signal == GuidanceSignal.POSITION_LOST)
      UiUtils.hide(mSpeedView);
    else
      updateCurrentSpeed();
    mNavMenu.showOutdated();
  }

  private void onPositionLostOrBack()
  {
    if (RoutingController.get().isNavigating() && UiUtils.isVisible(mFrame))
      update(Framework.nativeGetRouteFollowingInfo());
  }

  private void updateStreetView(@NonNull RoutingInfo info)
  {
    // Volt: an unnamed road still gets a readable instruction.
    boolean hasStreet = !TextUtils.isEmpty(info.nextStreet) || !TextUtils.isEmpty(mManeuverText);
    // Volt (Alpha 4.5): the banner holds the maneuver too, so only the street line goes when there is none.
    UiUtils.showIf(hasStreet, mNextStreet);
    if (!TextUtils.isEmpty(info.nextStreet))
      mNextStreet.setText(RoadShieldUtils.createStreetTextWithShields(info.nextStreet, info.nextStreetRoadShields,
                                                                      mNextStreet.getTextSize()));
    else if (hasStreet)
      mNextStreet.setText(mManeuverText);
    // Volt: written instruction under the distance, unless the street card already shows it.
    final boolean showManeuverText = !TextUtils.isEmpty(mManeuverText) && !TextUtils.isEmpty(info.nextStreet)
                                  && mFrame.getResources().getBoolean(R.bool.volt_show_maneuver_text);
    UiUtils.showIf(showManeuverText, mManeuverTextView);
    if (showManeuverText)
      mManeuverTextView.setText(mManeuverText);
    final int margin = dimen(mFrame.getContext(), R.dimen.nav_frame_padding) + mStreetFrame.getHeight();
    mMapButtonsViewModel.setTopButtonsMarginTop(margin);
  }

  /** VoltNav: the panel was open before the activity was recreated; {@link #show} may come before or after. */
  public void restoreExpanded()
  {
    mRestoreExpanded = true;
    if (UiUtils.isVisible(mFrame))
      expandOnceLaidOut();
  }

  private void expandOnceLaidOut()
  {
    OneShotPreDrawListener.add(mFrame, () -> {
      if (!mRestoreExpanded || !UiUtils.isVisible(mFrame))
        return;
      mRestoreExpanded = false;
      mNavMenu.expandNavBottomSheet();
    });
  }

  public void show(boolean show)
  {
    if (!show && !RoutingController.get().isNavigating())
      mRestoreExpanded = false;
    if (show && !UiUtils.isVisible(mFrame))
    {
      if (mRestoreExpanded)
        expandOnceLaidOut();
      else
        collapseNavMenu();
      updateSpeedLimitSignType();
      // Seed the panel from the already-built route so it isn't empty until the first GPS fix arrives.
      update(RoutingController.get().getCachedRoutingInfo());
    }
    UiUtils.showIf(show, mFrame);
    mMapButtonsViewModel.setTopHeaderHeight(computeNavContentHeight());
  }

  public boolean isNavMenuCollapsed()
  {
    return mNavMenu.getBottomSheetState() == BottomSheetBehavior.STATE_COLLAPSED;
  }

  public boolean isNavMenuExpanded()
  {
    return mNavMenu.getBottomSheetState() == BottomSheetBehavior.STATE_EXPANDED;
  }

  public boolean isNavMenuHidden()
  {
    return mNavMenu.getBottomSheetState() == BottomSheetBehavior.STATE_HIDDEN;
  }

  public void collapseNavMenu()
  {
    mNavMenu.collapseNavBottomSheet();
  }

  public void refresh()
  {
    mNavMenu.refreshTts();
    // Refresh navigation values on resume in case measurement units changed in Settings.
    if (RoutingController.get().isNavigating())
      update(Framework.nativeGetRouteFollowingInfo());
  }

  @Override
  public void onEnabled()
  {
    // mNavMenu.refreshTraffic();
  }

  @Override
  public void onDisabled()
  {
    // mNavMenu.refreshTraffic();
  }

  @Override
  public void onWaitingData()
  {
    // no op
  }

  @Override
  public void onOutdated()
  {
    // no op
  }

  @Override
  public void onNoData()
  {
    // no op
  }

  @Override
  public void onNetworkError()
  {
    // no op
  }

  @Override
  public void onExpiredData()
  {
    // no op
  }

  @Override
  public void onExpiredApp()
  {
    // no op
  }

  @Override
  public void onSettingsClicked()
  {
    mOnSettingsClickListener.onClick(null);
  }

  @Override
  public void onTtsVoiceSettingsClicked()
  {
    mOnVoiceSettingsClickListener.onClick(null);
  }

  @Override
  public void onStopClicked()
  {
    RoutingController.get().cancel();
  }

  private void updateSpeedLimit(@NonNull final RoutingInfo info)
  {
    updateCurrentSpeed();
    mSpeedController.setSpeedLimit(info.speedLimitMps > 0 ? StringUtils.nativeFormatSpeed(info.speedLimitMps) : null);
    mSpeedController.setAlertForced(info.isSpeedCamLimitExceeded());
  }

  private void updateSpeedLimitSignType()
  {
    final Location location = MwmApplication.from(mFrame.getContext()).getLocationHelper().getSavedLocation();
    @Framework.SpeedLimitSignType
    int type = Framework.SpeedLimitSignType.VIENNA;
    if (location != null)
      type = Framework.nativeGetSpeedLimitSignType(location.getLatitude(), location.getLongitude());
    else
    {
      final MapObject startPoint = RoutingController.get().getStartPoint();
      if (startPoint != null)
        type = Framework.nativeGetSpeedLimitSignType(startPoint.getLat(), startPoint.getLon());
    }
    mSpeedController.setShape(type == Framework.SpeedLimitSignType.MUTCD ? Shape.Square : Shape.Circle);
  }

  private void updateCurrentSpeed()
  {
    final Location location = MwmApplication.from(mFrame.getContext()).getLocationHelper().getSavedLocation();
    mSpeedController.setUnits(StringUtils.nativeGetLocalizedSpeedUnits());
    mSpeedController.setSpeed(
        StringUtils.nativeFormatSpeed(location != null && location.hasSpeed() ? location.getSpeed() : 0));
  }
}
