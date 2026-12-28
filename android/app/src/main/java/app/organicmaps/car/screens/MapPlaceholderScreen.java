package app.organicmaps.car.screens;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Header;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.LifecycleOwner;
import app.organicmaps.R;
import app.organicmaps.sdk.OrganicMaps;
import app.organicmaps.sdk.car.screens.BaseScreen;
import app.organicmaps.sdk.routing.RoutingController;

public class MapPlaceholderScreen extends BaseScreen
{
  /// Volt: brings VoltNav to the car, true to start the prepared trip at once.
  public interface TakeOver
  {
    void run(boolean startsTrip);
  }

  @NonNull
  private final TakeOver mTakeOver;
  @StringRes
  private int mAction;
  @Nullable
  private VoltCarPreparation.Source mPreparation;
  @NonNull
  private final Runnable mPreparationListener = this::onTripChanged;
  // The guidance started or ended on the phone: the preparation has nothing to say about it.
  @NonNull
  private final RoutingController.NavigationStateListener mNavigationListener = active -> onTripChanged();

  public MapPlaceholderScreen(@NonNull CarContext carContext, @NonNull OrganicMaps organicMapsContext,
                              @NonNull TakeOver takeOver)
  {
    super(carContext, organicMapsContext);
    mTakeOver = takeOver;
  }

  @NonNull
  @Override
  protected Template onGetTemplateImpl()
  {
    // Volt: only the button follows the phone's trip. A new message would count as one more screen for the host.
    mAction = action();
    final boolean startsTrip = mAction == app.organicmaps.car.R.string.volt_car_prepared_start;
    final MessageTemplate.Builder builder = new MessageTemplate.Builder(
        getCarContext().getString(app.organicmaps.car.R.string.volt_car_used_on_the_phone_screen));

    final Header.Builder headerBuilder = new Header.Builder();
    headerBuilder.setStartHeaderAction(Action.APP_ICON);
    headerBuilder.setTitle(getCarContext().getString(app.organicmaps.branding.R.string.app_name));
    builder.setHeader(headerBuilder.build());
    builder.setIcon(
        new CarIcon.Builder(IconCompat.createWithResource(getCarContext(), R.drawable.ic_phone_android)).build());
    builder.addAction(new Action.Builder()
                          .setTitle(getCarContext().getString(mAction))
                          .setOnClickListener(() -> mTakeOver.run(startsTrip))
                          .build());

    return builder.build();
  }

  private void onTripChanged()
  {
    if (mAction != action())
      invalidate();
  }

  @StringRes
  private static int action()
  {
    final RoutingController routing = RoutingController.get();
    if (routing.isNavigating() && !routing.isFollowingTrack())
      return app.organicmaps.car.R.string.volt_car_guidance_resume;
    return PlaceScreen.canStartAtOnce() ? app.organicmaps.car.R.string.volt_car_prepared_start
                                        : R.string.car_continue_in_the_car;
  }

  @Override
  public void onCreate(@NonNull LifecycleOwner owner)
  {
    super.onCreate(owner);
    mPreparation = VoltCarPreparation.get();
    if (mPreparation != null)
      mPreparation.addListener(mPreparationListener);
    RoutingController.get().addNavigationStateListener(mNavigationListener);
  }

  @Override
  public void onDestroy(@NonNull LifecycleOwner owner)
  {
    super.onDestroy(owner);
    if (mPreparation != null)
      mPreparation.removeListener(mPreparationListener);
    RoutingController.get().removeNavigationStateListener(mNavigationListener);
  }
}
