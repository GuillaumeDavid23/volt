package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import app.organicmaps.sdk.routing.CarDirection

/** Localized text for a car maneuver, read by TalkBack and shown when the next street has no name. */
object VoltManeuverText {
    private val TEXTS = mapOf(
        CarDirection.NoTurn to R.string.volt_maneuver_straight,
        CarDirection.GoStraight to R.string.volt_maneuver_straight,
        CarDirection.StartAtEndOfStreet to R.string.volt_maneuver_straight,
        CarDirection.TurnRight to R.string.volt_maneuver_right,
        CarDirection.TurnSharpRight to R.string.volt_maneuver_sharp_right,
        CarDirection.TurnSlightRight to R.string.volt_maneuver_slight_right,
        CarDirection.TurnLeft to R.string.volt_maneuver_left,
        CarDirection.TurnSharpLeft to R.string.volt_maneuver_sharp_left,
        CarDirection.TurnSlightLeft to R.string.volt_maneuver_slight_left,
        CarDirection.UTurnLeft to R.string.volt_maneuver_u_turn,
        CarDirection.UTurnRight to R.string.volt_maneuver_u_turn,
        CarDirection.EnterRoundAbout to R.string.volt_maneuver_roundabout,
        CarDirection.LeaveRoundAbout to R.string.volt_maneuver_leave_roundabout,
        CarDirection.StayOnRoundAbout to R.string.volt_maneuver_stay_roundabout,
        CarDirection.ReachedYourDestination to R.string.volt_maneuver_arrived,
        CarDirection.ExitHighwayToLeft to R.string.volt_maneuver_exit_left,
        CarDirection.ExitHighwayToRight to R.string.volt_maneuver_exit_right,
    )

    @JvmStatic
    fun of(context: Context, direction: CarDirection, exitNum: Int): String {
        if (direction == CarDirection.EnterRoundAbout && exitNum > 0) {
            return context.getString(R.string.volt_maneuver_roundabout_exit, exitNum)
        }
        return context.getString(TEXTS[direction] ?: R.string.volt_maneuver_straight)
    }
}
