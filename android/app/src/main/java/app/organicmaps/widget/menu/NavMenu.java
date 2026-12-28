package app.organicmaps.widget.menu;

import android.graphics.drawable.Drawable;
import android.location.Location;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.MwmApplication;
import app.organicmaps.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.routing.RoutingInfo;
import app.organicmaps.sdk.sound.TtsPlayer;
import app.organicmaps.util.Graphics;
import app.organicmaps.util.UiUtils;
import app.organicmaps.util.Utils;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import fr.hexoria.volt.app.VoltArrivalShift;
import fr.hexoria.volt.app.VoltChargeOffer;
import fr.hexoria.volt.app.VoltNavPanelView;
import fr.hexoria.volt.app.VoltNavTrip;
import fr.hexoria.volt.app.radar.SpeedAssistCenter;
import fr.hexoria.volt.app.traffic.TrafficCenter;
import fr.hexoria.volt.app.traffic.VoltRouteClosures;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class NavMenu implements DefaultLifecycleObserver
{
  private final BottomSheetBehavior<View> mNavBottomSheetBehavior;
  private final View mBottomSheetBackground;
  private final View mHeaderFrame;

  private final ImageView mTts;
  private final TextView mTimeHourValue;
  private final TextView mTimeHourUnits;
  private final TextView mTimeMinuteValue;
  private final TextView mTimeMinuteUnits;
  private final TextView mTimeEstimate;
  private final TextView mDistanceValue;
  private final TextView mDistanceUnits;
  private final LinearProgressIndicator mRouteProgress;
  private final View mBatteryRow;
  private final View mBottomFrame;
  private final View mDangerZoneRow;
  private final TextView mDangerZoneText;
  private final View mTrafficRow;
  private final View mArrivalRow;
  private static final float ARRIVAL_STILL_SPEED_MPS = 2f;
  private final TextView mTrafficText;
  // Re-checks the battery line while no route update arrives (car stopped), so a stale reading disappears.
  private static final long BATTERY_REFRESH_MS = 15_000;
  @Nullable
  private RoutingInfo mLastInfo;
  private final Runnable mBatteryRefresh = this::refreshBattery;

  private final AppCompatActivity mActivity;
  private final NavMenuListener mNavMenuListener;
  private final Runnable mTtsStateListener = this::refreshTts;

  private int currentPeekHeight = 0;

  public interface OnMenuSizeChangedListener
  {
    void OnMenuSizeChange();
  }

  private final OnMenuSizeChangedListener mOnMenuSizeChangedListener;

  public NavMenu(AppCompatActivity activity, NavMenuListener navMenuListener,
                 OnMenuSizeChangedListener onMenuSizeChangedListener)
  {
    mActivity = activity;
    mNavMenuListener = navMenuListener;
    final View bottomFrame = mActivity.findViewById(R.id.nav_bottom_frame);
    mHeaderFrame = bottomFrame.findViewById(R.id.line_frame);
    mOnMenuSizeChangedListener = onMenuSizeChangedListener;
    mHeaderFrame.setOnClickListener(v -> toggleNavMenu());
    mHeaderFrame.addOnLayoutChangeListener((view, i, i1, i2, i3, i4, i5, i6, i7) -> setPeekHeight());
    mNavBottomSheetBehavior = BottomSheetBehavior.from(mActivity.findViewById(R.id.nav_bottom_sheet));
    // Volt (stabilisation 4.5.1): the opened sheet stops under the manoeuvre banner.
    VoltNavPanelView.capSheet(mActivity, mNavBottomSheetBehavior);
    mBottomSheetBackground = mActivity.findViewById(R.id.nav_bottom_sheet_background);
    mBottomSheetBackground.setOnClickListener(v -> collapseNavBottomSheet());
    mBottomSheetBackground.setVisibility(View.GONE);
    mBottomSheetBackground.setAlpha(0);
    mNavBottomSheetBehavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
      @Override
      public void onStateChanged(@NonNull View bottomSheet, int newState)
      {
        VoltNavPanelView.onExpanded(bottomFrame, newState == BottomSheetBehavior.STATE_EXPANDED);
        if (newState == BottomSheetBehavior.STATE_EXPANDED || newState == BottomSheetBehavior.STATE_COLLAPSED)
          VoltNavPanelView.onSettled(bottomFrame, newState == BottomSheetBehavior.STATE_EXPANDED);
        if (newState == BottomSheetBehavior.STATE_COLLAPSED || newState == BottomSheetBehavior.STATE_HIDDEN)
        {
          mBottomSheetBackground.setVisibility(View.GONE);
          mBottomSheetBackground.setAlpha(0);
        }
        else
        {
          mBottomSheetBackground.setVisibility(View.VISIBLE);
        }
      }

      @Override
      public void onSlide(@NonNull View bottomSheet, float slideOffset)
      {
        mBottomSheetBackground.setAlpha(slideOffset);
      }
    });

    // Bottom frame
    mTimeHourValue = bottomFrame.findViewById(R.id.time_hour_value);
    mTimeHourUnits = bottomFrame.findViewById(R.id.time_hour_dimen);
    mTimeMinuteValue = bottomFrame.findViewById(R.id.time_minute_value);
    mTimeMinuteUnits = bottomFrame.findViewById(R.id.time_minute_dimen);
    mTimeEstimate = bottomFrame.findViewById(R.id.time_estimate);
    mDistanceValue = bottomFrame.findViewById(R.id.distance_value);
    mDistanceUnits = bottomFrame.findViewById(R.id.distance_dimen);
    mRouteProgress = bottomFrame.findViewById(R.id.navigation_progress);
    mBottomFrame = bottomFrame;
    mBatteryRow = bottomFrame.findViewById(R.id.volt_nav_battery);
    mDangerZoneRow = bottomFrame.findViewById(R.id.volt_nav_danger_zone);
    mDangerZoneText = bottomFrame.findViewById(R.id.volt_nav_danger_zone_text);
    mTrafficRow = bottomFrame.findViewById(R.id.volt_nav_traffic);
    mArrivalRow = bottomFrame.findViewById(R.id.volt_nav_arrival_prompt);
    bottomFrame.findViewById(R.id.volt_nav_arrival_end).setOnClickListener(v -> onEndAtDestinationClicked());
    mTrafficText = bottomFrame.findViewById(R.id.volt_nav_traffic_text);
    // Volt (Alpha 4.5): battery to the vehicle screen, « more » button, voice settings and along-route search.
    VoltNavPanelView.install(mActivity, bottomFrame, this::toggleNavMenu,
                             () -> mNavMenuListener.onTtsVoiceSettingsClicked());

    // Volt (Alpha 6): the question waiting for the driver (charge to add, level to confirm).
    fr.hexoria.volt.app.VoltQuestionCard.install(mActivity, bottomFrame);

    // Bottom frame buttons
    // Volt: the icon and its label are one button.
    bottomFrame.findViewById(R.id.volt_nav_cmd_settings).setOnClickListener(v -> onSettingsClicked());
    mTts = bottomFrame.findViewById(R.id.tts_volume);
    bottomFrame.findViewById(R.id.volt_nav_cmd_voice).setOnClickListener(v -> onTtsClicked());
    Button stop = bottomFrame.findViewById(R.id.stop);
    stop.setOnClickListener(v -> onStopClicked());
    // Volt: the colours of Volt.Button.Stop; UiUtils.updateRedButton writes in white, unreadable on the night red.

    TtsPlayer.addStateChangedListener(mTtsStateListener);
    mActivity.getLifecycle().addObserver(this);
    // Volt (Alpha 4): map buttons follow the real panel height.
    fr.hexoria.volt.app.VoltNavButtons.install(mActivity);
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    TtsPlayer.removeStateChangedListener(mTtsStateListener);
  }

  private void onStopClicked()
  {
    // Volt (Alpha 5): Stop asks « Continuer / Arrêter et garder la destination / Terminer », as Back does.
    fr.hexoria.volt.app.VoltNavBack.onStopClicked(mActivity);
  }

  /** Volt (FB-029): the user confirms a probable arrival; the destination stays on the map as after an arrival. */
  private void onEndAtDestinationClicked()
  {
    fr.hexoria.volt.app.VoltArrival.INSTANCE.onRouteFinished(mActivity);
    mNavMenuListener.onStopClicked();
  }

  private void updateArrival()
  {
    // The UI is told about a fix before the core sees it, so the core's answer is one fix late: hide the offer
    // at once when the car drives again (same 2 m/s threshold as kArrivalStillSpeedMpS in volt_arrival.hpp).
    final Location location = MwmApplication.from(mActivity).getLocationHelper().getSavedLocation();
    final boolean driving = location != null && location.hasSpeed() && location.getSpeed() >= ARRIVAL_STILL_SPEED_MPS;
    UiUtils.showIf(!driving && Framework.nativeIsArrivalProbable(), mArrivalRow);
  }

  private void onSettingsClicked()
  {
    mNavMenuListener.onSettingsClicked();
  }

  private void onTtsClicked()
  {
    switch (TtsPlayer.getState())
    {
    case INITIALIZING: return;
    case UNAVAILABLE:
    case NEEDS_LANGUAGE: mNavMenuListener.onTtsVoiceSettingsClicked(); return;
    case READY_ON:
    case READY_OFF: TtsPlayer.setEnabled(!TtsPlayer.isEnabled()); return;
    default: return;
    }
  }

  private void toggleNavMenu()
  {
    if (getBottomSheetState() == BottomSheetBehavior.STATE_EXPANDED)
      collapseNavBottomSheet();
    else
      expandNavBottomSheet();
  }

  public void setPeekHeight()
  {
    int headerHeight = mHeaderFrame.getHeight();
    if (currentPeekHeight != headerHeight)
    {
      currentPeekHeight = headerHeight;
      mNavBottomSheetBehavior.setPeekHeight(currentPeekHeight);
      mOnMenuSizeChangedListener.OnMenuSizeChange();
    }
  }

  public void collapseNavBottomSheet()
  {
    mNavBottomSheetBehavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
  }

  public void expandNavBottomSheet()
  {
    // Volt: a sheet restored open with the activity tells no change of state, its arrow and the dimmed map follow.
    if (getBottomSheetState() == BottomSheetBehavior.STATE_EXPANDED)
      showExpanded();
    mNavBottomSheetBehavior.setState(BottomSheetBehavior.STATE_EXPANDED);
  }

  private void showExpanded()
  {
    VoltNavPanelView.onExpanded(mBottomFrame, true);
    VoltNavPanelView.onSettled(mBottomFrame, true);
    mBottomSheetBackground.setVisibility(View.VISIBLE);
    mBottomSheetBackground.setAlpha(1);
  }

  public int getBottomSheetState()
  {
    return mNavBottomSheetBehavior.getState();
  }

  public void refreshTts()
  {
    final Drawable icon;
    switch (TtsPlayer.getState())
    {
    case READY_ON:
      icon = Graphics.tint(mActivity, R.drawable.ic_voice_on, androidx.appcompat.R.attr.colorAccent);
      break;
    case READY_OFF: icon = Graphics.tint(mActivity, R.drawable.ic_voice_off); break;
    case INITIALIZING:
    case UNAVAILABLE:
    case NEEDS_LANGUAGE:
    default: icon = Graphics.tint(mActivity, R.drawable.ic_voice_off, R.attr.iconTintDisabled); break;
    }
    mTts.setImageDrawable(icon);
  }

  private void updateTime(int seconds)
  {
    updateTimeLeft(seconds);
    updateTimeEstimate(seconds);
  }

  private void updateTimeLeft(int seconds)
  {
    final long totalMinutes = Utils.getRoutingMinutes(seconds);
    final long hours = TimeUnit.MINUTES.toHours(totalMinutes);
    final long minutes = totalMinutes % 60;
    // Volt: minutes always shown, two digits after the hours (« 9 h 00 », not « 9 h » read as a rounded figure).
    mTimeMinuteValue.setText(hours > 0 ? String.format(Locale.ROOT, "%02d", minutes) : String.valueOf(minutes));
    String min = mActivity.getResources().getString(R.string.minute);
    mTimeMinuteUnits.setText(min);
    UiUtils.show(mTimeMinuteUnits, mTimeMinuteValue);
    if (hours == 0)
    {
      UiUtils.hide(mTimeHourUnits, mTimeHourValue);
      return;
    }
    UiUtils.setTextAndShow(mTimeHourValue, String.valueOf(hours));
    String hour = mActivity.getResources().getString(R.string.hour);
    UiUtils.setTextAndShow(mTimeHourUnits, hour);
  }

  private void updateTime(@NonNull VoltNavTrip.Panel panel)
  {
    updateTimeLeft((int) Math.min(Integer.MAX_VALUE, panel.getTotalSeconds()));
    mTimeEstimate.setText(panel.getArrivalClock());
  }

  private void updateTimeEstimate(int seconds)
  {
    mTimeEstimate.setText(Utils.formatArrivalTime(mActivity, seconds));
  }

  public void update(@NonNull RoutingInfo info)
  {
    // Volt: before the panel, which shows what it works out.
    fr.hexoria.volt.app.VoltEnRouteCharge.onNavigationUpdate(mActivity, info);
    // Volt (Alpha 4): destination arrival and time left include the planned charging time.
    final VoltNavTrip.Panel panel = VoltNavTrip.panel(mActivity, info);
    if (panel == null)
      updateTime(info.totalTimeInSeconds);
    else
      updateTime(panel);
    mDistanceValue.setText(info.distToTarget.mDistanceStr);
    mDistanceUnits.setText(info.distToTarget.getUnitsStr(mActivity.getApplicationContext()));
    mRouteProgress.setProgressCompat((int) info.completionPercent, true);
    updateBattery(info, panel);
    updateDangerZone();
    updateTraffic();
    updateArrival();
  }

  /** Volt: no position or no route to follow: the last figures are shown as such, nothing is judged on them. */
  public void showOutdated()
  {
    mBatteryRow.removeCallbacks(mBatteryRefresh);
    VoltNavPanelView.outdated(mBottomFrame, true);
    UiUtils.hide(mDangerZoneRow);
    updateArrival();
  }

  private void updateDangerZone()
  {
    final String banner = SpeedAssistCenter.banner(mActivity);
    if (banner == null)
    {
      UiUtils.hide(mDangerZoneRow);
      return;
    }
    UiUtils.setTextAndShow(mDangerZoneText, banner);
    UiUtils.show(mDangerZoneRow);
  }

  private void updateTraffic()
  {
    final String ahead = TrafficCenter.banner(mActivity);
    final String arrival =
        ahead == null && mLastInfo != null ? VoltArrivalShift.nearTheEnd(mActivity, mLastInfo.distToTarget) : null;
    final String route = arrival != null ? arrival : VoltRouteClosures.whileDriving(mActivity);
    final String banner = ahead != null ? ahead : route;
    if (banner == null)
    {
      UiUtils.hide(mTrafficRow);
      return;
    }
    UiUtils.setTextAndShow(mTrafficText, banner);
    UiUtils.show(mTrafficRow);
  }

  private void refreshBattery()
  {
    if (mLastInfo == null || !RoutingController.get().isNavigating())
      return;
    fr.hexoria.volt.app.VoltEnRouteCharge.onNavigationUpdate(mActivity, mLastInfo);
    updateBattery(mLastInfo, VoltNavTrip.panel(mActivity, mLastInfo));
    // Without a position, the last distance in the zone is no longer true.
    updateDangerZone();
  }

  private void updateBattery(@NonNull RoutingInfo info, @Nullable VoltNavTrip.Panel panel)
  {
    mLastInfo = info;
    VoltChargeOffer.onRouteProgress(mActivity, mBottomFrame);
    fr.hexoria.volt.app.VoltEnRouteFuel.onNavigationUpdate(mActivity, info);
    mBatteryRow.removeCallbacks(mBatteryRefresh);
    mBatteryRow.postDelayed(mBatteryRefresh, BATTERY_REFRESH_MS);
    VoltNavPanelView.bind(mBottomFrame, panel);
    VoltNavPanelView.outdated(mBottomFrame, false);
  }

  public interface NavMenuListener
  {
    void onStopClicked();

    void onSettingsClicked();

    void onTtsVoiceSettingsClicked();
  }
}
