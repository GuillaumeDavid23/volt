package fr.hexoria.volt.app.ui.home

import android.app.Activity
import app.organicmaps.MwmActivity
import app.organicmaps.R
import app.organicmaps.bookmarks.BookmarkCategoriesActivity
import app.organicmaps.sdk.bookmarks.data.BookmarkCategory

/** What the home sheet can do; every action goes through the existing screens of the app. */
internal object VoltHomeActions {
    fun openSearch(activity: Activity, query: String = "") {
        (activity as? MwmActivity)?.showSearch(query)
    }

    /** Same category request as the charging button of the navigation bar, shown in the search sheet. */
    fun searchChargers(activity: Activity) = openSearch(
        activity,
        activity.getString(R.string.volt_category_charging) + " ",
    )

    fun searchFuel(activity: Activity) = openSearch(activity, activity.getString(R.string.category_fuel) + " ")

    fun openMyPlaces(activity: Activity) = BookmarkCategoriesActivity.start(activity)

    fun openList(activity: Activity, category: BookmarkCategory) = BookmarkCategoriesActivity.start(activity, category)
}
