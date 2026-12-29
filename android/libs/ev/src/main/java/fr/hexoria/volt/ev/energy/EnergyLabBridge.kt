package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.obd.EnergyReportView
import fr.hexoria.volt.ev.obd.MeasuredEnergyIntegrator
import java.util.Locale

/**
 * The OBD2 meter ([MeasuredEnergyIntegrator], P = U × I integrated without bridging gaps) as the in-trip estimator's
 * [ObservedEnergySource]. Null while the current sign is unknown: used and regenerated energy cannot be told apart
 * then, and [InTripEnergy] keeps the SoC drop. The figure is DERIVED by VoltNav from two measured signals, never a
 * consumption reported by the car.
 */
class MeasuredEnergySource(private val integrator: MeasuredEnergyIntegrator) : ObservedEnergySource {
    override fun observed(): ObservedEnergy? = integrator.meter()?.let {
        ObservedEnergy(it.netKwh, it.coverage, it.sigmaKwh)
    }
}

/** The energy lab's read-only view of [EnergyReport]: same figures as the screens, nothing recomputed. */
object EnergyLabViews {
    @JvmStatic
    fun of(report: EnergyReport): EnergyReportView {
        val p = report.prediction
        val sources = buildList {
            add("parameters ${p.paramsOrigin}: " + p.paramSources.joinToString("; "))
            p.weatherKm.entries.sortedByDescending { it.value }.forEach { (source, km) ->
                add("weather $source over ${fmt("%.0f", km)} km")
            }
            add(if (p.elevationKnown) "elevation from the offline map" else "no elevation on this route")
            add("battery level ${report.socSource}, ${fmt("%.3f", report.kwhPerPoint)} kWh per point")
            add(
                "route ${fmt("%.1f", p.distanceKm)} km, central ${fmt("%.2f", p.centralKwh)} kWh, " +
                    "prudent ${fmt("%.2f", p.prudentKwh)} kWh (±${fmt("%.0f", p.uncertaintyShare * PERCENT)} %)",
            )
            report.inTrip?.let {
                val basis = if (it.fromMeter) {
                    "energy derived from OBD2 voltage × current (not a BMS figure)"
                } else {
                    "battery level drop"
                }
                add(
                    "in-trip ratio ${fmt("%.2f", it.ratio)} from $basis: ${fmt("%.2f", it.observedKwh)} kWh " +
                        "used against ${fmt("%.2f", it.predictedKwh)} kWh predicted",
                )
            }
        }
        val c = p.calibration
        val calibration = "calibration ${c.engineVersion}: " +
            (if (c.active) "active" else "not active") +
            ", ${c.trips} windows, ${fmt("%.0f", c.km)} km, factor ${fmt("%.2f", c.globalFactor)}" +
            (if (c.measured) ", from OBD2 levels" else ", from typed or estimated levels") +
            (c.legacyFactor?.let { ", older engine factor ${fmt("%.2f", it)} kept, not applied" } ?: "") +
            (if (c.startFactor > 1) ", started from ${fmt("%.2f", c.startFactor)}" else "")
        return EnergyReportView(
            engineVersion = report.engineVersion,
            predictedKwh = p.centralKwh,
            contributionsWh = p.contributions.asMap(),
            sources = sources,
            fallbacks = p.fallbacks,
            calibration = calibration,
        )
    }

    private fun fmt(pattern: String, v: Double) = String.format(Locale.ROOT, pattern, v)

    private const val PERCENT = 100.0
}
