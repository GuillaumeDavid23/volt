package fr.hexoria.volt.ev

import kotlin.test.Test

/** Prints the trace into the test report, where tools/volt/compare_model_traces.py reads it. */
class PrintModelTrace {
    @Test
    fun printTrace() = ModelTrace.print()
}
