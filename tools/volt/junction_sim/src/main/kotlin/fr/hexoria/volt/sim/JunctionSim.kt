package fr.hexoria.volt.sim

import fr.hexoria.volt.ev.nav.junction.JunctionArt
import fr.hexoria.volt.ev.nav.junction.JunctionCanvas
import fr.hexoria.volt.ev.nav.junction.JunctionImage
import fr.hexoria.volt.ev.nav.junction.JunctionPainter
import fr.hexoria.volt.ev.nav.junction.JunctionQuality
import fr.hexoria.volt.ev.nav.junction.JunctionScenario
import fr.hexoria.volt.ev.nav.junction.JunctionSceneBuilder
import fr.hexoria.volt.ev.nav.junction.JunctionTheme
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

/** Loads the scenarios of a file or of a folder. */
fun load(path: File): List<JunctionScenario> {
    val files = if (path.isDirectory) path.listFiles().orEmpty().sorted() else listOf(path)
    return files.flatMap { f -> f.readLines().filter { it.isNotBlank() }.map(JunctionScenario::parse) }
}

private var quality = JunctionQuality.HIGH
private val arts = ConcurrentHashMap<Pair<Boolean, JunctionQuality>, JunctionArt>()

private fun artOf(night: Boolean, level: JunctionQuality = quality) =
    arts.computeIfAbsent(night to level) { JunctionArt(themeOf(night), level) }

private fun themeOf(night: Boolean) = if (night) JunctionTheme.NIGHT else JunctionTheme.DAY

class Frame(
    val width: Int,
    val height: Int,
    val night: Boolean,
    val distance: Float,
    val opening: Float,
    val phase: Float,
    val level: JunctionQuality = quality,
)

fun render(painter: JunctionPainter, frame: Frame): BufferedImage {
    val image = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
    val art = artOf(frame.night, frame.level)
    // It keeps its camera from one call to the next: one image at a time.
    synchronized(painter) {
        painter.draw(
            AwtCanvas(image), frame.width.toFloat(), frame.height.toFloat(), art, frame.distance, frame.opening, frame.phase,
        )
    }
    return image
}

/** The image that Android Auto shows. */
fun renderStill(painter: JunctionPainter, w: Int, h: Int, night: Boolean, level: JunctionQuality): BufferedImage {
    val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    synchronized(painter) { painter.still(AwtCanvas(image), w.toFloat(), h.toFloat(), artOf(night, level)) }
    return image
}

/** One image per frame, from the opening of the view to the road after the fork. */
private fun film(painter: JunctionPainter, id: String, seconds: Int, w: Int, h: Int, night: Boolean, out: File) {
    val frames = seconds * FPS
    for (i in 0 until frames) {
        val t = i.toFloat() / FPS
        val distance = 175f - 260f * i / frames
        val image = render(painter, Frame(w, h, night, distance, t / OPENING_S, t * 0.9f % 1f))
        ImageIO.write(image, "jpg", File(out, "%s_%04d.jpg".format(id, i)))
    }
}

private const val FPS = 30
private const val OPENING_S = 0.9f

/** Times and memory of each scene. The computer is faster than a phone: compare two versions, not two machines. */
private fun bench(s: JunctionScenario) {
    var painter: JunctionPainter? = null
    val build = millis(40) { painter = JunctionPainter(JunctionSceneBuilder.build(s.data) ?: return@millis) }
    val ready = painter ?: return
    val canvas = NoCanvas()
    var at = 150f
    val draw = millis(400) {
        at -= 0.6f
        ready.draw(canvas, 1080f, 1600f, artOf(false), at, 1f, 0.3f)
    }
    val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    canvas.shapes = 0
    val before = bean.getThreadAllocatedBytes(Thread.currentThread().threadId())
    ready.draw(canvas, 1080f, 1600f, artOf(false), 60f, 1f, 0.3f)
    val bytes = bean.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before
    println("%-36s build %.1f ms  frame %.2f ms  %d calls  %d bytes per frame".format(s.id, build, draw, canvas.shapes, bytes))
}

private fun millis(times: Int, block: () -> Unit): Double {
    repeat(times) { block() }
    val start = System.nanoTime()
    repeat(times) { block() }
    return (System.nanoTime() - start) / 1e6 / times
}

/** Counts the shapes and draws nothing: only the time of the painter is left. */
private class NoCanvas : JunctionCanvas {
    var shapes = 0
    override fun add(xy: FloatArray, count: Int) = Unit
    override fun fill(color: Int) {
        shapes++
    }

    override fun texture(image: JunctionImage, toScreen: FloatArray, top: Float, bottom: Float, alpha: Float) {
        shapes++
    }

    override fun clear() = Unit
    override fun verticalGradient(top: Float, bottom: Float, from: Int, to: Int) {
        shapes++
    }

    override fun sprite(image: JunctionImage, x: Float, y: Float, w: Float, h: Float, tint: Int, alpha: Float) {
        shapes++
    }

    override fun layer(left: Float, top: Float, right: Float, bottom: Float, alpha: Float) = Unit
    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = Unit
    override fun restore() = Unit
    override fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, stroke: Float, color: Int) = Unit
    override fun text(text: String, x: Float, y: Float, size: Float, color: Int) = Unit
    override fun textWidth(text: String, size: Float) = text.length * size / 2
}

fun main(args: Array<String>) {
    val options = args.toList().windowed(2, 2, partialWindows = true).associate { it[0].removePrefix("--") to it.getOrElse(1) { "" } }
    val scenarios = load(File(options.getValue("scenarios")))
    val wanted = scenarios.filter { options["only"]?.let { only -> it.id in only.split(',') } ?: true }
    quality = JunctionQuality.valueOf((options["quality"] ?: "high").uppercase())
    val out = File(options["out"] ?: "/tmp/junctions").apply { mkdirs() }
    val (w, h) = (options["size"] ?: "540x620").split('x').map { it.toInt() }
    if ("bench" in options) {
        val made = millis(5) { JunctionArt(JunctionTheme.DAY, quality) }
        println("$quality  materials %.0f ms  %d KB".format(made, JunctionArt(JunctionTheme.DAY, quality).bytes / 1024))
        return wanted.forEach(::bench)
    }
    options["serve"]?.let { port ->
        val folder = File(options["out"] ?: "/tmp/volt-junction-reference")
        return Simulator(wanted, folder).start(port.toIntOrNull() ?: Simulator.PORT)
    }
    for (s in wanted) {
        val scene = JunctionSceneBuilder.build(s.data)
        println("${s.id}\t${if (scene == null) "no scene" else "lanes ${scene.split}"}")
        val painter = JunctionPainter(scene ?: continue)
        options["film"]?.let { seconds ->
            film(painter, s.id, seconds.toInt(), w, h, options["themes"] == "night", out)
            continue
        }
        for (distance in (options["at"] ?: "120").split(',')) {
            for (night in (options["themes"] ?: "day,night").split(',').map { it == "night" }) {
                val image = render(painter, Frame(w, h, night, distance.toFloat(), (options["opening"] ?: "1").toFloat(), 0.3f))
                ImageIO.write(image, "png", File(out, "${s.id}_${distance}_${if (night) "night" else "day"}.png"))
            }
        }
    }
}
