package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealPause
import fr.hexoria.volt.ev.trip.MealStop
import fr.hexoria.volt.ev.trip.MealTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The meal of a trip without a charge, as the driver reads it, and what is kept from one trip to the next. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltMealTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun question(open: Boolean, another: Boolean): DriverQuestion.MealStop {
        val stop = MealStop(Meal.LUNCH, FoodPlace(MealKind.BAKERY, "Chez Paul", 60, 80, null), open)
        return DriverQuestion.MealStop(MealPause(stop, 1.0, 2.0, 84.6, LocalTime(3, 12 * 60 + 40), 230.0), another)
    }

    @Test
    fun theQuestionSaysWhenHowFarAndWhatIsNotKnown() {
        val q = question(open = false, another = true)
        assertEquals("S’arrêter manger à Chez Paul ?", VoltQuestionText.title(context, q).replace('\u00a0', ' '))
        val lines = VoltQuestionText.detail(context, q)!!.replace('\u00a0', ' ').lines()
        assertEquals("Vers 12:40, à 85 km, environ 4 min de détour (horaires inconnus)", lines[0])
        assertEquals("Repas de 25 min compté dans l’heure d’arrivée.", lines[1])
        assertEquals(listOf(DriverChoice.ADD_STOP, DriverChoice.ANOTHER, DriverChoice.NO), q.choices)
        assertFalse(DriverChoice.ANOTHER in question(open = true, another = false).choices)
    }

    @Test
    fun theHoursAndTheBrandAreKept() {
        VoltMealBreak.open(context)
        assertEquals(MealTimes(), VoltMealBreak.times)
        assertEquals(emptySet<String>(), VoltMealBreak.brands)
        // The only chain an older version kept.
        context.getSharedPreferences("volt_meal", Context.MODE_PRIVATE).edit(commit = true) {
            putString("brand", "KFC")
        }
        assertEquals(setOf("KFC"), VoltMealBreak.brands)
        VoltMealBreak.times = MealTimes(lunch = 13 * 60, dinner = 21 * 60)
        VoltMealBreak.brands = setOf("Paul", "Lidl")
        assertEquals(MealTimes(13 * 60, 21 * 60), VoltMealBreak.times)
        assertEquals(setOf("Paul", "Lidl"), VoltMealBreak.brands)
        VoltMealBreak.brands = emptySet()
        assertEquals(emptySet<String>(), VoltMealBreak.brands)
    }
}
