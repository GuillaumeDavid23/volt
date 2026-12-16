package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RouteProfileCacheTest {
    private fun route(km: Int) = RouteCorridor(
        (0..km).map { RoutePoint(47.0 + it / Geo.KM_PER_DEGREE_LAT, 2.0, it * 1000.0, it * 36.0) },
    )

    private var fetches = 0
    private fun fetcher(c: RouteCorridor?): () -> RouteCorridor? = {
        fetches++
        c
    }

    @Test
    fun sameRouteIsFetchedOnce() {
        val cache = RouteProfileCache()
        val r = route(100)
        cache.corridor(1, 100.0, fetcher(r))
        val again = cache.corridor(1, 60.0, fetcher(r))
        assertSame(r, again)
        assertEquals(1, fetches)
    }

    @Test
    fun everyRouteBuildRefreshes() {
        val cache = RouteProfileCache()
        cache.corridor(1, 100.0, fetcher(route(100)))
        val rerouted = route(80)
        assertSame(rerouted, cache.corridor(2, 80.0, fetcher(rerouted)))
        assertEquals(2, fetches)
    }

    @Test
    fun remainingLongerThanTheCachedRouteRefreshes() {
        // A build the generation counter missed: the remaining distance gives it away.
        val cache = RouteProfileCache()
        cache.corridor(1, 50.0, fetcher(route(50)))
        val longer = route(120)
        assertSame(longer, cache.corridor(1, 120.0, fetcher(longer)))
    }

    @Test
    fun missingProfileIsRetriedOnNextBuild() {
        val cache = RouteProfileCache()
        assertNull(cache.corridor(1, 50.0, fetcher(null)))
        assertNull(cache.corridor(1, 50.0, fetcher(null)))
        assertEquals(2, fetches)
        cache.clear()
        cache.corridor(1, 50.0, fetcher(route(50)))
        assertEquals(3, fetches)
    }
}
