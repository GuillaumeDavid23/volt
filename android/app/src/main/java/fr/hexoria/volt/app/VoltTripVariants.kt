package fr.hexoria.volt.app

import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState

/** When the other routes of the trip prepared by [VoltTripPrep] are planned, and when they have to be asked again. */
internal object VoltTripVariants {
    /** They come after the first route: planned for the request in progress, whose own plan is not redone. */
    fun onReady() {
        val ctx = VoltTripPrep.appContext ?: return
        // Nothing to plan for a car with an engine, but the car screen shows its routes too.
        if (!VoltTripPrep.applies()) return VoltTripPrep.notifyChanged()
        val gen = VoltTripPrep.prep.state.generation
        val battery = VoltTripPrep.batteryInput(VoltTripPrep.finishKey()) as? BatteryInput.Use ?: return
        if (!VoltTripPrep.stillAsked(gen)) return
        val configured = VoltTripPrep.prep.configured
        VoltRouteAlternatives.refresh(ctx, gen, battery.socPercent, configured, VoltTripPrep.excluded, true)
    }

    /**
     * Same destination with other options (« éviter les péages »): the chargers on the route were chosen on the older
     * roads, and the router looks for the other routes of a trip on its direct route only.
     */
    fun optionsChanged(chargers: List<String>): Boolean {
        if (chargers.isEmpty()) return false
        val asked = VoltTripPrep.appContext?.let(VoltTripInputs::asked) ?: return false
        val before = VoltTripPrep.prep.key ?: return false
        return before.finish == asked.finish && before.routing != asked.routing
    }

    /** The driver changed what matters to them: the choice is made again, whatever was picked before. */
    fun preferencesChanged() {
        VoltPreferredRoute.forget()
        considerPreferred()
    }

    /** Shows the route that beats the active one once charging is counted ([VoltPreferredRoute]). */
    fun considerPreferred() {
        val prep = VoltTripPrep.prep
        if (prep.state !is PrepState.Ready) return
        // The smart planner judges the whole price: asked again once the tolls being worked out are known.
        VoltTolls.whenReady(this) { considerPreferred() }
        val better = VoltPreferredRoute.toShow(prep.key, VoltTripPrep.options) ?: return
        VoltTripPrep.main.post {
            val current = better.id.generation == VoltTripPrep.options.generation
            if (!current || !VoltTripPrep.stillAsked(prep.state.generation)) return@post
            VoltPreferredRoute.showing(better.variant)
            VoltTripPrep.select(better)
            VoltTripPrep.appContext?.let(VoltPreferredRoute::tell)
        }
    }
}
