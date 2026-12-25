package fr.hexoria.volt.app.testers

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.location.LocationListener
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.ReportMarker
import fr.hexoria.volt.ev.testers.ReportSource
import fr.hexoria.volt.ev.testers.TesterReport
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Reporting a problem or an idea to the VoltNav team. Testers of the programme only. */
class VoltReportActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltReportFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_testers_report_title

    companion object {
        const val EXTRA_MARKER = "marker_ms"

        /** [markerMs]: the marked moment to describe; none = now. */
        fun intent(context: Context, markerMs: Long? = null): Intent =
            Intent(context, VoltReportActivity::class.java).apply { markerMs?.let { putExtra(EXTRA_MARKER, it) } }
    }
}

/**
 * The form exists only while the car is stopped. It shows, before sending, every value that leaves; the place is a
 * separate switch, off by default, and a screenshot is only ever one the tester picked. Nothing leaves without the
 * agreement asked for each report, never ticked beforehand.
 */
@Suppress("TooManyFunctions")
class VoltReportFragment : Fragment() {
    /** Kept when the phone turns: what is sent is what was shown when the tester agreed. */
    class Draft : ViewModel() {
        internal var moment: ReportMarker? = null
        internal var fromMarker = false
        internal var category: ReportCategory? = null
        internal var screenshot: ByteArray? = null
        internal var picture: Bitmap? = null
    }

    private val draft by lazy { ViewModelProvider(this)[Draft::class.java] }
    private lateinit var moment: ReportMarker

    /** The app was closed in between: the moment and the picture are new, the agreement was for others. */
    private var lost = false

    private val pick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::load) }

    private val moves = object : LocationListener {
        override fun onLocationUpdated(location: Location) {
            view?.let(::showForSpeed)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_report, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        lost = savedInstanceState != null && draft.moment == null
        val marked = activity?.intent?.getLongExtra(VoltReportActivity.EXTRA_MARKER, 0L) ?: 0L
        moment = draft.moment ?: run {
            val marker = TesterStore(ctx).markers.firstOrNull { it.timeMs == marked }
            draft.fromMarker = marker != null
            (marker ?: ReportContext.now(ctx)).also { draft.moment = it }
        }
        val group = view.findViewById<ChipGroup>(R.id.volt_report_categories)
        ReportCategory.entries.forEach { c ->
            group.addView(
                Chip(ctx).apply {
                    id = View.generateViewId()
                    setText(label(c))
                    isCheckable = true
                    setChipBackgroundColorResource(R.color.volt_choice_chip_bg)
                    setChipStrokeColorResource(R.color.volt_p2sweep_segment_stroke)
                    setChipStrokeWidthResource(R.dimen.volt_stroke)
                    setTextColor(ContextCompat.getColor(ctx, R.color.volt_on_surface))
                    setCheckedIconTintResource(R.color.volt_brand)
                    minHeight = resources.getDimensionPixelSize(R.dimen.volt_row_height)
                    tag = c
                },
            )
        }
        // Not by the view state: the ids of the chips change each time.
        draft.category?.let { group.findViewWithTag<Chip>(it).isChecked = true }
        group.setOnCheckedStateChangeListener { g, ids ->
            draft.category = ids.firstOrNull()?.let { g.findViewById<Chip>(it)?.tag as? ReportCategory }
        }
        view.findViewById<CompoundButton>(R.id.volt_report_context).run {
            isChecked = true
            setOnCheckedChangeListener { _, _ -> preview(view) }
        }
        view.findViewById<CompoundButton>(R.id.volt_report_place).run {
            isEnabled = moment.place.isNotEmpty()
            setOnCheckedChangeListener { _, _ -> preview(view) }
        }
        view.findViewById<View>(R.id.volt_report_shot).setOnClickListener {
            if (draft.screenshot == null) pick.launch("image/*") else show(null, null)
        }
        view.findViewById<View>(R.id.volt_report_send).setOnClickListener { send(view) }
        view.findViewById<View>(R.id.volt_report_mark).setOnClickListener {
            VoltTesterMarks.mark(ctx)
            activity?.finish()
        }
        show(draft.screenshot, draft.picture)
        preview(view)
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        if (lost) view?.let(::askAgain)
    }

    override fun onStart() {
        super.onStart()
        MwmApplication.from(requireContext()).locationHelper.addListener(moves)
        view?.let(::showForSpeed)
    }

    override fun onStop() {
        MwmApplication.from(requireContext()).locationHelper.removeListener(moves)
        super.onStop()
    }

    /** What was typed stays: it is only hidden until the next stop. */
    private fun showForSpeed(view: View) {
        val driving = ReportContext.driving(view.context)
        view.findViewById<View>(R.id.volt_report_driving).isVisible = driving
        view.findViewById<View>(R.id.volt_report_form).isVisible = !driving
    }

    private fun fields(view: View): Map<String, Any?> {
        val context = view.findViewById<CompoundButton>(R.id.volt_report_context).isChecked
        val place = view.findViewById<CompoundButton>(R.id.volt_report_place).isChecked
        return (if (context) moment.context else emptyMap()) + if (place) moment.place else emptyMap()
    }

    /** The agreement is for what was shown when it was given. */
    private fun askAgain(view: View) {
        view.findViewById<CompoundButton>(R.id.volt_report_consent).isChecked = false
    }

    private fun preview(view: View) {
        askAgain(view)
        view.findViewById<TextView>(R.id.volt_report_preview).text =
            ReportContext.preview(view.context, moment.timeMs, fields(view))
    }

    private fun send(view: View) {
        val category = draft.category
        if (category == null) {
            Toast.makeText(context, R.string.volt_testers_report_pick, Toast.LENGTH_SHORT).show()
            return
        }
        if (!view.findViewById<CompoundButton>(R.id.volt_report_consent).isChecked) {
            Toast.makeText(context, R.string.volt_testers_report_consent_missing, Toast.LENGTH_LONG).show()
            return
        }
        val report = TesterReport(
            UUID.randomUUID().toString(),
            moment.timeMs,
            category,
            if (draft.fromMarker) ReportSource.MARKER else ReportSource.FORM,
            view.findViewById<TextView>(R.id.volt_report_comment).text.toString().trim(),
            fields(view),
            BuildConfig.VERSION_CODE,
        )
        val app = requireContext().applicationContext
        val shot = draft.screenshot
        val button = view.findViewById<View>(R.id.volt_report_send).apply { isEnabled = false }
        VoltTesters.background({
            VoltTesters.report(app, report, shot?.let { Base64.encodeToString(it, Base64.NO_WRAP) })
        }) { stored ->
            val text = if (stored) R.string.volt_testers_report_sent else R.string.volt_testers_report_failed
            Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            button.isEnabled = true
            if (stored) {
                VoltTesterMarks.forget(app, moment.timeMs)
                activity?.finish()
            }
        }
    }

    // ---- screenshot ------------------------------------------------------------------------------------------------

    private fun load(uri: Uri) {
        val app = requireContext().applicationContext
        VoltTesters.background({ jpeg(app, uri) }) { bytes ->
            if (isAdded) show(bytes, bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) })
        }
    }

    internal fun show(bytes: ByteArray?, picture: Bitmap?) {
        val v = view ?: return
        draft.screenshot = bytes
        draft.picture = picture
        askAgain(v)
        v.findViewById<ImageView>(R.id.volt_report_shot_view).run {
            setImageBitmap(picture)
            isVisible = picture != null
        }
        v.findViewById<View>(R.id.volt_report_shot_note).isVisible = picture != null
        v.findViewById<MaterialButton>(R.id.volt_report_shot).setText(
            if (picture != null) R.string.volt_testers_report_shot_remove else R.string.volt_testers_report_shot,
        )
    }

    companion object {
        private const val MAX_SIDE = 1600
        private const val JPEG_QUALITY = 80

        /** Drawn again as a new JPEG: smaller, and without the place and the phone a picture file can carry. */
        @Suppress("TooGenericExceptionCaught", "SwallowedException")
        internal fun jpeg(context: Context, uri: Uri): ByteArray? = try {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
            val side = maxOf(size.outWidth, size.outHeight)
            val options = BitmapFactory.Options().apply {
                inSampleSize = generateSequence(1) { it * 2 }.first { side / (it * 2) < MAX_SIDE }
            }
            val b = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            b?.let {
                val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(it.width, it.height))
                val small = Bitmap.createScaledBitmap(
                    it,
                    (it.width * scale).toInt().coerceAtLeast(1),
                    (it.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                ByteArrayOutputStream().also { out ->
                    small.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }.toByteArray()
            }
        } catch (e: Exception) {
            null // a provider can throw anything; the report can go without its picture
        }

        fun label(c: ReportCategory): Int = when (c) {
            ReportCategory.ROUTE -> R.string.volt_testers_cat_route
            ReportCategory.EXIT -> R.string.volt_testers_cat_exit
            ReportCategory.BLOCKED_ROAD -> R.string.volt_testers_cat_blocked_road
            ReportCategory.DESTINATION -> R.string.volt_testers_cat_destination
            ReportCategory.CHARGING -> R.string.volt_testers_cat_charging
            ReportCategory.RANGE -> R.string.volt_testers_cat_range
            ReportCategory.VOICE -> R.string.volt_testers_cat_voice
            ReportCategory.DISPLAY -> R.string.volt_testers_cat_display
            ReportCategory.SUGGESTION -> R.string.volt_testers_cat_suggestion
            ReportCategory.OTHER -> R.string.volt_testers_cat_other
        }
    }
}
