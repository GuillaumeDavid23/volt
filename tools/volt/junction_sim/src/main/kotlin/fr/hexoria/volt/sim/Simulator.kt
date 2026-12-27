package fr.hexoria.volt.sim

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import fr.hexoria.volt.ev.nav.junction.JunctionPainter
import fr.hexoria.volt.ev.nav.junction.JunctionQuality
import fr.hexoria.volt.ev.nav.junction.JunctionScenario
import fr.hexoria.volt.ev.nav.junction.JunctionSceneBuilder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * A page to drive through the junctions on a computer: load one, move on, stop, and compare with captures kept before a
 * change. Each image is drawn by the code of the app. For development only, and only for this computer.
 */
class Simulator(scenarios: List<JunctionScenario>, private val reference: File) {
    private class Loaded(val scenario: JunctionScenario, val painter: JunctionPainter, val lanes: Boolean)

    private val loaded = scenarios.mapNotNull { s ->
        JunctionSceneBuilder.build(s.data)?.let { Loaded(s, JunctionPainter(it), it.hasLanes) }
    }

    fun start(port: Int) {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0)
        server.executor = Executors.newFixedThreadPool(2)
        on(server, "/") { page() }
        on(server, "/scenarios") { list() }
        on(server, "/frame") { frame(it) }
        on(server, "/keep") { keep() }
        on(server, "/compare") { compare() }
        on(server, "/capture") { capture(it) }
        server.start()
        println("http://localhost:${server.address.port}")
    }

    private class Answer(val type: String, val body: ByteArray)

    private fun on(server: HttpServer, path: String, answer: (Map<String, String>) -> Answer) {
        server.createContext(path) { exchange ->
            exchange.use { x ->
                val a = runCatching { if (x.requestURI.path == path) answer(query(x)) else null }
                    .onFailure { println(it) }.getOrNull()
                if (a == null) {
                    x.sendResponseHeaders(404, -1)
                } else {
                    x.responseHeaders["Content-Type"] = a.type
                    x.responseHeaders["Cache-Control"] = "no-store"
                    x.sendResponseHeaders(200, a.body.size.toLong())
                    x.responseBody.write(a.body)
                }
            }
        }
    }

    private fun query(x: HttpExchange) = x.requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }
        .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }

    private fun page() = Answer(
        "text/html; charset=utf-8",
        checkNotNull(javaClass.getResourceAsStream("/simulator.html")).readBytes(),
    )

    private fun json(text: String) = Answer("application/json; charset=utf-8", text.toByteArray())

    private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun list() = json(
        loaded.joinToString(",", "[", "]") {
            """{"id":${quoted(it.scenario.id)},"title":${quoted(it.scenario.title)},"lanes":${it.lanes}}"""
        },
    )

    private fun frame(q: Map<String, String>): Answer {
        val painter = loaded.first { it.scenario.id == q["id"] }.painter
        val (w, h) = q.getValue("size").split('x').map { it.toInt().coerceIn(100, 2000) }
        val night = q["theme"] == "night"
        val level = JunctionQuality.valueOf(q.getValue("quality"))
        fun number(name: String) = q.getValue(name).toFloat()
        val image = if (q["still"] == "true") {
            renderStill(painter, w, h, night, level)
        } else {
            render(painter, Frame(w, h, night, number("at"), number("opening"), number("phase"), level))
        }
        return image(image, "jpg")
    }

    private fun image(image: BufferedImage, format: String): Answer {
        val out = ByteArrayOutputStream()
        ImageIO.write(image, format, out)
        return Answer(if (format == "jpg") "image/jpeg" else "image/png", out.toByteArray())
    }

    // ---- captures ----

    private inner class Shot(val of: Loaded, val distance: Int, val night: Boolean) {
        val name = "${of.scenario.id}_${distance}_${if (night) "night" else "day"}.png"
        val file = File(reference, name)
        fun draw() = render(
            of.painter,
            Frame(SHOT_W, SHOT_H, night, distance.toFloat(), 1f, 0.3f, JunctionQuality.HIGH),
        )
    }

    private val shots = loaded.flatMap { l -> SHOTS_AT.flatMap { at -> listOf(false, true).map { Shot(l, at, it) } } }

    /** The captures to compare the next versions with. */
    private fun keep(): Answer {
        reference.mkdirs()
        for (s in shots) ImageIO.write(s.draw(), "png", s.file)
        return json("""{"kept":${shots.size},"folder":${quoted(reference.path)}}""")
    }

    /** The captures that changed, the most changed first. */
    private fun compare(): Answer {
        val changed = shots.map { it to if (it.file.isFile) differences(ImageIO.read(it.file), it.draw()) else -1 }
        val missing = changed.count { it.second < 0 }
        val rows = changed.filter { it.second > SAME }.sortedByDescending { it.second }
        return json(
            """{"total":${shots.size},"missing":$missing,"changed":""" +
                rows.joinToString(",", "[", "]") { (s, n) -> """{"name":${quoted(s.name)},"pixels":$n}""" } + "}",
        )
    }

    private fun capture(q: Map<String, String>): Answer {
        val shot = shots.first { it.name == q["name"] }
        return image(if (q["which"] == "before") ImageIO.read(shot.file) else shot.draw(), "png")
    }

    private fun differences(a: BufferedImage, b: BufferedImage): Int {
        if (a.width != b.width || a.height != b.height) return b.width * b.height
        var n = 0
        for (y in 0 until b.height) {
            for (x in 0 until b.width) {
                val p = a.getRGB(x, y)
                val q = b.getRGB(x, y)
                if ((0..16 step 8).any { abs((p shr it and 0xFF) - (q shr it and 0xFF)) > NOISE }) n++
            }
        }
        return n
    }

    companion object {
        const val PORT = 8765
        private const val SHOT_W = 412
        private const val SHOT_H = 560
        private val SHOTS_AT = listOf(250, 120, 60, 5)

        /** As compare_screens.py: what the eye does not see. */
        private const val NOISE = 24
        private const val SAME = 30
    }
}
