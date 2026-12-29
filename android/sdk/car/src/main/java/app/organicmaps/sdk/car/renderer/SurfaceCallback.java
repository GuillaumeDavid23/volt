package app.organicmaps.sdk.car.renderer;

import android.graphics.Rect;
import android.hardware.display.VirtualDisplay;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.SurfaceContainer;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.MapRenderingListener;
import app.organicmaps.sdk.display.DisplayManager;
import app.organicmaps.sdk.location.LocationHelper;
import app.organicmaps.sdk.util.log.DiagnosticSink;
import app.organicmaps.sdk.util.log.Logger;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

final class SurfaceCallback extends SurfaceCallbackBase
{
  private static final String TAG = SurfaceCallback.class.getSimpleName();

  private static final String VIRTUAL_DISPLAY_NAME = "OM_Android_Auto_Display";

  @NonNull
  private final LifecycleOwner mLifecycleOwner;

  @NonNull
  private final LocationHelper mLocationHelper;

  @NonNull
  private final MapRenderingListener mMapRenderingListener;

  @NonNull
  private final DisplayManager mDisplayManager;

  @Nullable
  private VirtualDisplay mVirtualDisplay;
  @Nullable
  private CarPresentation mPresentation;

  private int mCurrentSpeed = 0;
  @NonNull
  private String mSpeedUnits = "";
  @Nullable
  private Integer mSpeedLimit;
  @Framework.SpeedLimitSignType
  private int mSpeedLimitSignType = Framework.SpeedLimitSignType.VIENNA;
  private boolean mAlertForced = false;
  private int mSurfaceWidth;
  private int mSurfaceHeight;
  private int mSurfaceDpi;
  // The host moved its cards over the badges once on this surface: the battery does not come and go with them.
  private boolean mNoRoomForBadges;
  @NonNull
  private CardsPlace mCardsPlace = CardsPlace.UNKNOWN;
  @NonNull
  private List<TripBadge> mTripBadges = List.of();
  private int mShownCoveredBottom = 0;
  @Nullable
  private Runnable mHostCardsListener;
  private final List<MapViewListener> mMapViewListeners = new CopyOnWriteArrayList<>();

  public SurfaceCallback(@NonNull CarContext carContext, @NonNull LifecycleOwner lifecycleOwner,
                         @NonNull LocationHelper locationHelper, @NonNull MapRenderingListener mapRenderingListener,
                         @NonNull DisplayManager displayManager)
  {
    super(carContext);
    mLifecycleOwner = lifecycleOwner;
    mLocationHelper = locationHelper;
    mMapRenderingListener = mapRenderingListener;
    mDisplayManager = displayManager;
  }

  @Override
  public void onSurfaceAvailable(@NonNull SurfaceContainer surfaceContainer)
  {
    Logger.d(TAG, "Surface available " + surfaceContainer);
    DiagnosticSink.event("AA surface available " + surfaceContainer.getWidth() + "x" + surfaceContainer.getHeight()
                         + " dpi " + surfaceContainer.getDpi()
                         + (mVirtualDisplay == null ? "" : " (reused display)"));
    DiagnosticSink.state("aa.surface", "available");

    if (mSurfaceWidth != surfaceContainer.getWidth() || mSurfaceHeight != surfaceContainer.getHeight())
      mNoRoomForBadges = false;
    mSurfaceWidth = surfaceContainer.getWidth();
    mSurfaceHeight = surfaceContainer.getHeight();
    mSurfaceDpi = surfaceContainer.getDpi();
    updateHostCards();

    if (mVirtualDisplay == null)
    {
      final android.hardware.display.DisplayManager displayManager =
          ContextCompat.getSystemService(mCarContext, android.hardware.display.DisplayManager.class);
      mVirtualDisplay =
          Objects.requireNonNull(displayManager)
              .createVirtualDisplay(VIRTUAL_DISPLAY_NAME, surfaceContainer.getWidth(), surfaceContainer.getHeight(),
                                    surfaceContainer.getDpi(), surfaceContainer.getSurface(), 0);
    }
    else
    {
      mVirtualDisplay.setSurface(surfaceContainer.getSurface());
      mVirtualDisplay.resize(surfaceContainer.getWidth(), surfaceContainer.getHeight(), surfaceContainer.getDpi());
    }

    if (mPresentation == null)
      createPresentation();
    startPresenting();
  }

  @Override
  public void onVisibleAreaChanged(@NonNull Rect visibleArea)
  {
    super.onVisibleAreaChanged(visibleArea);
    updateHostCards();
    if (mPresentation != null)
      mPresentation.setVisibleArea(visibleArea);
    tellMapView();
  }

  @Override
  public void onSurfaceDestroyed(@NonNull SurfaceContainer surfaceContainer)
  {
    Logger.d(TAG, "Surface destroyed");
    DiagnosticSink.event("AA surface destroyed");
    DiagnosticSink.state("aa.surface", "destroyed");

    stopPresenting();
    if (mVirtualDisplay != null)
      mVirtualDisplay.setSurface(null);
  }

  void destroy()
  {
    clearPresentation();

    if (mVirtualDisplay != null)
    {
      mVirtualDisplay.release();
      mVirtualDisplay = null;
    }
  }

  void stopPresenting()
  {
    if (mPresentation != null)
      mPresentation.stopPresenting();
  }

  void startPresenting()
  {
    if (mPresentation != null && mDisplayManager.isCarDisplayUsed())
      mPresentation.startPresenting();
  }

  void setCurrentSpeed(int speed, @NonNull String units)
  {
    mCurrentSpeed = speed;
    mSpeedUnits = units;
    if (mPresentation != null)
      mPresentation.setCurrentSpeed(speed, units);
  }

  void setSpeedLimit(@Nullable Integer speedLimit)
  {
    mSpeedLimit = speedLimit;
    if (mPresentation != null)
      mPresentation.setSpeedLimit(speedLimit);
  }

  void setSpeedLimitSignType(@Framework.SpeedLimitSignType int type)
  {
    mSpeedLimitSignType = type;
    if (mPresentation != null)
      mPresentation.setSpeedLimitSignType(type);
  }

  void setAlertForced(boolean alertForced)
  {
    mAlertForced = alertForced;
    if (mPresentation != null)
      mPresentation.setAlertForced(alertForced);
  }

  @NonNull
  CardsPlace getCardsPlace()
  {
    return mCardsPlace;
  }

  void setTripBadges(@NonNull List<TripBadge> badges)
  {
    mTripBadges = badges;
    showTripBadges();
  }

  void setHostCardsListener(@Nullable Runnable listener)
  {
    mHostCardsListener = listener;
  }

  void addMapViewListener(@NonNull MapViewListener listener)
  {
    mMapViewListeners.add(listener);
    tellMapView(listener);
  }

  void removeMapViewListener(@NonNull MapViewListener listener)
  {
    mMapViewListeners.remove(listener);
  }

  void tellMapView()
  {
    mMapViewListeners.forEach(this::tellMapView);
  }

  private void tellMapView(@NonNull MapViewListener listener)
  {
    if (!mVisibleArea.isEmpty() && mSurfaceWidth > 0 && mSurfaceHeight > 0)
      listener.onMapView(new Rect(mVisibleArea), mSurfaceWidth, mSurfaceHeight, mSurfaceDpi);
  }

  @Override
  protected void onMapMoved()
  {
    mMapViewListeners.forEach(MapViewListener::onMapMoved);
  }

  // Only right of a column of cards: elsewhere there is no trip card at its left. At once when the host moves its
  // cards.
  private void showTripBadges()
  {
    final int covered = getCoveredBottom();
    if (mPresentation != null)
      mPresentation.setTripBadges(mCardsPlace == CardsPlace.LEFT_COLUMN ? mTripBadges : List.of());
    if (covered != mShownCoveredBottom)
    {
      mShownCoveredBottom = covered;
      showVisibleArea();
    }
  }

  // The car stays above the badges.
  @Override
  protected int getCoveredBottom()
  {
    return mCardsPlace == CardsPlace.LEFT_COLUMN && !mTripBadges.isEmpty() ? TripBadgesView.coveredPx(mSurfaceDpi) : 0;
  }

  private void updateHostCards()
  {
    final CardsPlace old = mCardsPlace;
    mCardsPlace = CardsPlace.of(mVisibleArea.left, mVisibleArea.top, mVisibleArea.right, mVisibleArea.bottom,
                                mSurfaceWidth, mSurfaceHeight, mSurfaceDpi);
    // Only with badges: the lists of the other screens are wider than the cards of the guidance.
    mNoRoomForBadges |=
        old == CardsPlace.LEFT_COLUMN && !mTripBadges.isEmpty() && mCardsPlace == CardsPlace.NARROW_COLUMN;
    if (mNoRoomForBadges && mCardsPlace == CardsPlace.LEFT_COLUMN)
      mCardsPlace = CardsPlace.NARROW_COLUMN;
    DiagnosticSink.state(
        "aa.area", mVisibleArea.toShortString() + " of " + mSurfaceWidth + "x" + mSurfaceHeight + " " + mCardsPlace);
    if (old == mCardsPlace)
      return;
    showTripBadges();
    if (mHostCardsListener != null)
      mHostCardsListener.run();
  }

  private void createPresentation()
  {
    if (mVirtualDisplay == null)
      return;

    mPresentation = new CarPresentation(mCarContext, mVirtualDisplay.getDisplay(), mLifecycleOwner, mLocationHelper,
                                        mMapRenderingListener);
    mPresentation.create();
    mPresentation.setVisibleArea(mVisibleArea);
    mPresentation.setCurrentSpeed(mCurrentSpeed, mSpeedUnits);
    mPresentation.setSpeedLimit(mSpeedLimit);
    mPresentation.setSpeedLimitSignType(mSpeedLimitSignType);
    mPresentation.setAlertForced(mAlertForced);
    showTripBadges();
  }

  private void clearPresentation()
  {
    if (mPresentation != null)
    {
      mPresentation.destroy();
      mPresentation = null;
    }
  }
}
