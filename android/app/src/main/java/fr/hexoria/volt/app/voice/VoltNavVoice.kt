package fr.hexoria.volt.app.voice

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.sound.TtsPlayer
import app.organicmaps.sdk.util.Config
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.app.voice.natural.NaturalEngine
import fr.hexoria.volt.app.voice.natural.NaturalVoice
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import fr.hexoria.volt.ev.voice.Announcement
import fr.hexoria.volt.ev.voice.AnnouncementKey
import fr.hexoria.volt.ev.voice.AnnouncementKind
import fr.hexoria.volt.ev.voice.AnnouncementVerdict
import fr.hexoria.volt.ev.voice.AudioContext
import fr.hexoria.volt.ev.voice.DropReason
import fr.hexoria.volt.ev.voice.EngineCircuitBreaker
import fr.hexoria.volt.ev.voice.GuidanceGate
import fr.hexoria.volt.ev.voice.ManeuverProximity
import fr.hexoria.volt.ev.voice.NavAnnouncementPlanner
import fr.hexoria.volt.ev.voice.NavVoiceChoice
import fr.hexoria.volt.ev.voice.Phonemizer
import fr.hexoria.volt.ev.voice.RepeatGuard
import fr.hexoria.volt.ev.voice.SecondaryAnnouncementPolicy
import fr.hexoria.volt.ev.voice.SpeechAction
import fr.hexoria.volt.ev.voice.SpeechNormalizer
import fr.hexoria.volt.ev.voice.SpeechQueue
import fr.hexoria.volt.ev.voice.SpeechRequest
import fr.hexoria.volt.ev.voice.SpeechSource
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.TripVoiceGuard
import fr.hexoria.volt.ev.voice.TurnContext
import fr.hexoria.volt.ev.voice.VoiceAvailability
import java.io.File
import java.util.Locale

/**
 * Experimental navigation voice (docs/volt/VOICE.md, option E), off by default. When the driver turns it on
 * in Settings > Voix de navigation, Organic Maps turn notifications go through [TtsPlayer.Delegate] to the
 * chosen installed engine, scheduled by [SpeechQueue] (priorities, expiry, recalculations, calls).
 *
 * Whatever fails, the instruction is still spoken by the unchanged system path: engine not ready, no
 * offline voice for the language, engine error, no start in time (1.5 s for an instruction to act now,
 * 2.5 s at most); after two failures in a row the engine is set aside for 10 minutes
 * ([EngineCircuitBreaker]). The built-in voice is judged harder ([TripVoiceGuard]): stuck in a sentence, heard in
 * pieces or failing twice, it leaves the rest of the trip to the system voice. Everything runs on the main thread.
 */
object VoltNavVoice :
    TtsPlayer.Delegate,
    TtsEngineSession.Listener {
    const val KEY_MODE = "volt_voice_mode"
    const val KEY_ENGINE = "volt_voice_engine"
    const val KEY_VOICE = "volt_voice_name"
    const val KEY_RATE = "volt_voice_rate"
    const val KEY_LEVEL = "volt_voice_level"
    const val KEY_IN_NAVIGATION = "volt_voice_in_navigation"
    const val KEY_LAST_TRIP = "volt_voice_last_trip"
    private val KEYS =
        setOf(KEY_MODE, KEY_ENGINE, KEY_VOICE, KEY_RATE, KEY_LEVEL, KEY_IN_NAVIGATION, NaturalVoice.KEY_ENABLED)

    private const val TAG = "VoltNavVoice"
    private const val SILENCE_MS = 50L
    private const val NOTICE_VALIDITY_MS = 15_000L
    private const val TICK_MS = 1_000L
    private const val IDLE_CLOSE_MS = 10 * 60_000L

    // Keys of announcements already said are only kept to skip a duplicate still queued: pruned past this size.
    private const val MAX_ALERT_KEYS = 64

    // Only a safety ceiling for utterances whose end is never reported; ends come from real events.
    private const val CEILING_MS_PER_CHAR = 180L

    // After stopping an engine that had started speaking, let its audio drain before the system voice speaks.
    private const val SWITCH_GAP_MS = 200L

    // Longer than any arrival sentence.
    private const val ARRIVAL_CLOSE_MS = 10_000L

    private const val OWN_ID_PREFIX = "volt-sys-"

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var focus: NavAudioFocus? = null
    private var choice = NavVoiceChoice()
    private var session: TtsEngineSession? = null

    // VoltNav Natural (built-in voice), used instead of [session] when chosen; once it failed, not used again
    // before the next trip.
    private var natural: NavSpeechEngine? = null
    private var naturalFailed = false
    private val naturalGuard = TripVoiceGuard()

    /** Replaced in tests, which have no model. */
    @VisibleForTesting
    internal var openNaturalEngine: (File, NaturalEngine.Listener) -> NavSpeechEngine = { dir, listener ->
        NaturalEngine(dir, NaturalVoice.pack, listener, maxRealTimeFactor = TripVoiceGuard.MAX_REAL_TIME_FACTOR)
    }

    // Engine actually used to speak (the session once its offline voice is set; later VoltNav Natural).
    private var engine: NavSpeechEngine? = null
    private var normalizer: SpeechNormalizer? = null
    private val queue = SpeechQueue { SystemClock.elapsedRealtime() }
    private val breaker = EngineCircuitBreaker()
    private val utterances = HashMap<String, SpeechRequest>()
    private var routeVersion = 0
    private var sequence = 0
    private var utteranceSeq = 0
    private var heldForCall = false
    private var stoppingSystem = false

    // System voice utterances started and not ended (ours and Organic Maps' own), from TtsPlayer events.
    private val gate = GuidanceGate()
    private val gateRelease = Runnable {
        if (gate.release(SystemClock.elapsedRealtime())) resumeIfFree()
    }
    private var ownSystem: SpeechRequest? = null
    private var ownSystemId: String? = null
    private var systemSeq = 0
    private var lastSpeechEndAt = 0L
    private val repeats = RepeatGuard()
    private var ownSystemAt = 0L
    private val playStartedAt = HashMap<String, Long>()
    private val audibleIds = HashSet<String>()
    private val alertKeys = HashMap<String, AnnouncementKey>()
    private val systemCeiling = Runnable {
        Log.w(TAG, "System voice end never reported")
        trip.note("fin de la voix système jamais signalée")
        finishOwnSystem()
    }
    private val trip = TripStats()

    /** Voice lab only: receives what the queue and the engines do, to compare with what is heard. */
    var observer: ((String) -> Unit)? = null

    // Strong reference: SharedPreferences keeps its listeners weakly.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        // One change of voice writes several keys: a single reload, or the model would be loaded several times.
        if (key in KEYS) {
            main.removeCallbacks(reloading)
            main.post(reloading)
        }
    }
    private val reloading = Runnable { reload() }
    private val tick = object : Runnable {
        override fun run() = onTick()
    }

    @JvmStatic
    fun init(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        focus = NavAudioFocus(ctx, onRegained = { resumeIfFree() }, onLost = { execute(queue.hold()) })
        // Muting (navigation menu, Android Auto, assistant) does not call stop(): drop what is queued.
        TtsPlayer.addStateChangedListener { main.post { if (!Config.TTS.isEnabled()) flush() } }
        TtsPlayer.sDelegate = this
        // Driving alerts (PR #10) speak only through this queue, never through TtsPlayer.speak.
        DriverAnnouncements.register(VoltDriverAnnouncer)
        prefs(ctx).registerOnSharedPreferenceChangeListener(prefsListener)
        RoutingController.get().addRouteBuiltListener { onRouteBuilt() }
        RoutingController.get().addNavigationStateListener { active -> onNavigation(active) }
        reload()
    }

    fun load(context: Context): NavVoiceChoice {
        val p = prefs(context)
        return NavVoiceChoice.parse(
            p.getString(KEY_MODE, null),
            p.getString(KEY_ENGINE, null),
            p.getString(KEY_VOICE, null),
            p.getFloat(KEY_RATE, 1f),
            p.getString(KEY_LEVEL, null),
        ).copy(inNavigation = p.getBoolean(KEY_IN_NAVIGATION, false))
    }

    fun save(context: Context, c: NavVoiceChoice) = prefs(context).edit {
        putString(KEY_MODE, c.mode.name)
        putString(KEY_ENGINE, c.enginePackage)
        putString(KEY_VOICE, c.voiceName)
        putFloat(KEY_RATE, c.rate)
        putString(KEY_LEVEL, c.level.name)
        putBoolean(KEY_IN_NAVIGATION, c.inNavigation)
    }

    /** Summary of the last navigation with the experimental voice, for the settings screen. */
    fun lastTrip(context: Context): String? = prefs(context).getString(KEY_LAST_TRIP, null)

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    private fun reload() {
        val ctx = app ?: return
        choice = load(ctx)
        // Always installed. Experimental voice on: every spoken message goes through the queue. Off (default):
        // the guidance keeps the Organic Maps path and only VoltNav announcements are queued, never over it.
        closeSession()
        val routing = RoutingController.get()
        if (choice.inNavigation && (routing.isNavigating || routing.isPlanning)) openSession()
    }

    private fun openSession() {
        val ctx = app ?: return
        val pkg = choice.engine ?: return // system voice: the Organic Maps path speaks
        if (pkg == NaturalEngine.ENGINE_ID) return openNatural(ctx)
        if (session?.enginePackage == pkg && session?.state != TtsEngineSession.State.FAILED) return
        closeSession()
        session = TtsEngineSession(ctx, pkg, this)
    }

    private fun openNatural(ctx: Context) {
        if (natural != null || naturalFailed) return
        val dir = NaturalVoice.installedDir(ctx)
        if (!NaturalVoice.isEnabled(ctx) || !NaturalVoice.supported || dir == null) {
            // Switch off, old Android or pack missing: the system voice speaks.
            trip.note("VoltNav Natural indisponible (interrupteur, Android ou modèle absent)")
            naturalFailed = true
            return
        }
        if (guidanceLocale().language != Locale.FRENCH.language) {
            trip.note("VoltNav Natural ne parle que français")
            naturalFailed = true
            return
        }
        if (NaturalVoice.isMemoryShort(ctx)) {
            trip.note("mémoire insuffisante pour VoltNav Natural")
            naturalFailed = true
            return
        }
        natural = openNaturalEngine(dir, naturalListener)
    }

    private fun guidanceLocale(): Locale =
        Locale.forLanguageTag(Config.TTS.getLanguage().ifEmpty { Locale.getDefault().language })

    /** The system voice says everything until the end of the trip. */
    private fun setNaturalAside(why: String) {
        Log.w(TAG, "VoltNav Natural set aside for this trip: $why")
        trip.note("VoltNav Natural écartée jusqu'à la fin du trajet : $why")
        naturalFailed = true
        engine = null
        natural?.close()
        natural = null
    }

    private val naturalListener = object : NaturalEngine.Listener, NavSpeechEngine.Callbacks by this {
        override fun onReady(engine: NavSpeechEngine) {
            if (engine !== natural) return
            normalizer = SpeechNormalizer("fr", Phonemizer.SYSTEM_ENGINE)
            this@VoltNavVoice.engine = engine
            trip.engine = engine.engineId
            trip.coldStartMs = engine.coldStartMs
            Log.i(TAG, "${engine.engineId} ready in ${engine.coldStartMs} ms")
        }

        override fun onInitFailed(engine: NavSpeechEngine, reason: String) {
            if (engine !== natural) return
            setNaturalAside("n'a pas démarré, $reason")
        }
    }

    private fun closeSession() {
        flush()
        engine = null
        natural?.close()
        natural = null
        naturalFailed = false
        naturalGuard.reset()
        session?.close()
        session = null
    }

    override fun onReady(session: TtsEngineSession) {
        if (session !== this.session) return
        val t = session.tts
        t.setAudioAttributes(NavAudioFocus.ATTRIBUTES)
        t.setSpeechRate(choice.rate)
        val locale = guidanceLocale()
        // Only voices that work without a connection: navigation must not depend on the network.
        val offline = runCatching { t.voices.orEmpty() }.getOrDefault(emptySet()).filter {
            it.locale.language == locale.language &&
                it.availability == VoiceAvailability.OFFLINE
        }
        val voice = offline.firstOrNull { it.name == choice.voice } ?: offline.maxByOrNull { it.quality }
        if (voice != null && voice.name != choice.voice && choice.voice != null) {
            trip.note("voix ${choice.voice} indisponible hors ligne, ${voice.name} utilisée")
        }
        val ok = voice != null && t.setVoice(voice) == TextToSpeech.SUCCESS
        if (!ok) {
            // No offline voice for the instructions' language: stay on the system voice.
            Log.w(TAG, "${session.enginePackage} has no offline voice for $locale")
            trip.note("pas de voix hors ligne $locale dans ${session.enginePackage}")
            closeSession()
            return
        }
        normalizer = SpeechNormalizer(locale.language, Phonemizer.SYSTEM_ENGINE)
        engine = session
        trip.engine = session.enginePackage
        trip.coldStartMs = session.coldStartMs
    }

    override fun onInitFailed(session: TtsEngineSession) {
        if (session !== this.session) return
        trip.note("${session.enginePackage} n'a pas démarré")
        breaker.onFailure(SystemClock.elapsedRealtime())
        engine = null
        this.session = null
        session.close()
    }

    override fun playTurnNotifications(turnNotifications: Array<String>): Boolean {
        // Experimental voice off (default): the guidance keeps the unchanged Organic Maps path; VoltNav
        // announcements still wait for it (system voice events). On: every message goes through the queue.
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        if (!choice.inNavigation) {
            holdForGuidance()
            return false
        }
        // Any failure here hands the instruction back to the unchanged Organic Maps path.
        return runCatching { queueGuidance(turnNotifications) }
            .onFailure { Log.e(TAG, "Guidance not queued, system path speaks it", it) }
            .getOrDefault(false)
    }

    /** Organic Maps is about to say an instruction: it replaces ours, and nothing of ours starts over it. */
    private fun holdForGuidance() {
        val wait = gate.onGuidance(SystemClock.elapsedRealtime())
        dropOwnSystem()
        execute(queue.hold())
        scheduleGateRelease(wait)
    }

    private fun scheduleGateRelease(delayMs: Long) {
        main.removeCallbacks(gateRelease)
        main.postDelayed(gateRelease, delayMs)
    }

    private fun queueGuidance(turnNotifications: Array<String>): Boolean {
        val now = SystemClock.elapsedRealtime()
        val turn = turnContext()
        val request = NavAnnouncementPlanner.plan(turnNotifications.toList(), turn, choice.level, now, normalizer)
        if (request == null) {
            trip.skipped++
            return true // assistance level: deliberately silent
        }
        val neural = engineUsable(now)
        if (choice.engine != null && !neural) {
            trip.system++
            if (session == null && natural == null) openSession() // retry for the next instruction
        }
        execute(queue.submit(request, if (neural) SpeechSource.NEURAL else SpeechSource.SYSTEM))
        scheduleTick()
        return true
    }

    /** Other producers still calling [TtsPlayer.speak] go through the queue too (never over the guidance). */
    override fun speak(text: String): Boolean {
        if (!choice.inNavigation || Looper.myLooper() != Looper.getMainLooper()) return false
        val notice = Announcement(AnnouncementKind.NOTICE, text, id = "speak:$text", validForMs = NOTICE_VALIDITY_MS)
        submit(notice) // a refusal (repeat, mute) is final: never bypass the queue
        return true
    }

    private fun engineUsable(now: Long): Boolean {
        val e = engine
        return choice.inNavigation && e != null && e.isReady && breaker.allows(now)
    }

    /**
     * Organic Maps calls this on mute and when navigation ends: always honoured. Its audio focus loss no longer
     * comes here (it only stops the system voice), so our own focus request can never cancel our queue.
     */
    override fun stop() {
        if (stoppingSystem) return // our own call from stopSystemVoice()
        flush()
    }

    private fun flush() {
        utterances.clear()
        playStartedAt.clear()
        audibleIds.clear()
        engine?.cancelAll()
        dropOwnSystem()
        routeVersion++
        execute(queue.onRouteChanged(routeVersion))
        focus?.abandon()
    }

    /**
     * Single entry point for spoken announcements other than the guidance (EV alerts, later VoltNav Natural):
     * same queue, priorities and safety rules. Main thread only. [speedMps] is the current speed if known.
     */
    fun announce(announcement: Announcement, speedMps: Double?): AnnouncementVerdict {
        if (Looper.myLooper() != Looper.getMainLooper()) return AnnouncementVerdict.VOICE_BUSY
        if (!Config.TTS.isEnabled()) return AnnouncementVerdict.MUTED
        val now = SystemClock.elapsedRealtime()
        val verdict = SecondaryAnnouncementPolicy.verdict(
            announcement.kind,
            proximity(speedMps),
            AudioContext(
                voiceBusy = gate.voiceBusy || queue.playing != null,
                msSinceLastSpeech = if (lastSpeechEndAt == 0L) null else now - lastSpeechEndAt,
                musicActive = focus?.isMusicActive == true,
            ),
        )
        return if (verdict == AnnouncementVerdict.QUEUED) submit(announcement) else verdict
    }

    private fun submit(announcement: Announcement): AnnouncementVerdict {
        if (!Config.TTS.isEnabled()) return AnnouncementVerdict.MUTED
        val now = SystemClock.elapsedRealtime()
        if (alertKeys[announcement.id]?.let { queue.isPending(it) } == true) return AnnouncementVerdict.DUPLICATE
        if (repeats.isRepeat(announcement.id, now)) return AnnouncementVerdict.DUPLICATE
        val request = NavAnnouncementPlanner.request(announcement, routeVersion, ++sequence, now, normalizer)
        alertKeys[announcement.id] = request.key
        if (alertKeys.size > MAX_ALERT_KEYS) alertKeys.values.retainAll { queue.isPending(it) }
        repeats.record(announcement.id, now)
        execute(queue.submit(request, if (engineUsable(now)) SpeechSource.NEURAL else SpeechSource.SYSTEM))
        scheduleTick()
        return AnnouncementVerdict.QUEUED
    }

    private fun proximity(speedMps: Double?): ManeuverProximity? {
        if (!RoutingController.get().isNavigating) return null
        val d = runCatching { Framework.nativeGetRouteFollowingInfo()?.distToTurn }.getOrNull() ?: return null
        val factor = when (d.mUnits) {
            Distance.Units.Meters -> 1.0
            Distance.Units.Kilometers -> 1_000.0
            Distance.Units.Feet -> 0.3048
            Distance.Units.Miles -> 1_609.344
            null -> return null
        }
        return ManeuverProximity(d.mDistance * factor, speedMps?.takeIf { it.isFinite() && it >= 0 })
    }

    private fun turnContext(): TurnContext {
        val info = runCatching { Framework.nativeGetRouteFollowingInfo() }.getOrNull()
        return TurnContext(
            routeVersion = routeVersion,
            sequence = ++sequence,
            carDirection = info?.carDirection?.name,
            hasLanes = !info?.lanes.isNullOrEmpty(),
        )
    }

    private fun log(message: () -> String) {
        observer?.invoke(message())
    }

    // Voice lab scenario hooks (VoiceScenario): the same paths as during navigation.
    fun labGuidance(text: String) {
        if (!playTurnNotifications(
                arrayOf(text),
            )
        ) {
            TtsPlayer.INSTANCE.playTurnNotificationsWithSystemVoice(arrayOf(text))
        }
    }

    fun labForce(announcement: Announcement): AnnouncementVerdict = submit(announcement)

    fun labRecalculation() = onRouteBuilt()

    private fun execute(actions: List<SpeechAction>) {
        val synthesized = mutableListOf<AnnouncementKey>()
        for (a in actions) {
            log {
                val k = a.request.key
                val what = "${a::class.simpleName} ${k.kind} #${k.maneuverIndex}"
                when (a) {
                    is SpeechAction.Play -> "$what (${a.source})"
                    is SpeechAction.Dropped -> "$what (${a.reason})"
                    else -> what
                }
            }
            when (a) {
                // Installed engines synthesize while speaking: the request is ready at once.
                is SpeechAction.Synthesize -> synthesized += a.request.key

                is SpeechAction.CancelSynthesis -> Unit

                is SpeechAction.Play -> play(a.request, a.source)

                is SpeechAction.Stop -> stopPlaying(a.request)

                is SpeechAction.Dropped -> trip.dropped(a.reason)
            }
        }
        for (key in synthesized) execute(queue.onSynthesized(key, true))
        if (queue.playing == null && queue.pendingCount == 0) focus?.abandon()
    }

    private fun play(request: SpeechRequest, source: SpeechSource) {
        val f = focus ?: return
        val s = engine
        if (source != SpeechSource.NEURAL || s == null || !s.isReady) {
            // Organic Maps takes its own focus: ours would otherwise see it as an interruption.
            f.abandon()
            playWithSystemVoice(request)
            return
        }
        if (f.inCall || !f.request()) {
            // Phone call or focus refused: wait, the tick resumes when the call is over.
            heldForCall = true
            execute(queue.hold())
            scheduleTick()
            return
        }
        val id = "volt-nav-${++utteranceSeq}"
        utterances[id] = request
        playStartedAt[id] = SystemClock.elapsedRealtime()
        // Same trick as Organic Maps: a short silence wakes a Bluetooth sink that music put to sleep.
        if (f.isMusicActive) s.playSilence(SILENCE_MS, "volt-silence")
        val start = NavAnnouncementPlanner.startTimeoutMs(request.key.kind)
        val total = start + request.text.length * CEILING_MS_PER_CHAR
        if (!s.speak(
                request.text,
                id,
                Config.TTS.getVolume(),
                start,
                total,
            )
        ) {
            onUtteranceFailed(id, SynthesisOutcome.REJECTED)
        }
    }

    private fun playWithSystemVoice(request: SpeechRequest) {
        if (choice.inNavigation && choice.engine != null) trip.fallbacks++
        ownSystem = request
        val sid = "$OWN_ID_PREFIX${++systemSeq}"
        ownSystemId = sid
        ownSystemAt = SystemClock.elapsedRealtime()
        // The queue moves on when the system voice reports the end (TtsPlayer events), not on an estimate.
        if (!TtsPlayer.INSTANCE.playTurnNotificationsWithSystemVoice(arrayOf(request.text), sid)) {
            trip.note("voix système indisponible")
            finishOwnSystem()
            return
        }
        main.removeCallbacks(systemCeiling)
        main.postDelayed(
            systemCeiling,
            NavAnnouncementPlanner.startTimeoutMs(request.key.kind) + request.text.length * CEILING_MS_PER_CHAR,
        )
    }

    private fun finishOwnSystem() {
        val r = ownSystem ?: return
        dropOwnSystem()
        lastSpeechEndAt = SystemClock.elapsedRealtime()
        execute(queue.onPlaybackDone(r.key))
    }

    private fun dropOwnSystem() {
        ownSystem = null
        ownSystemId = null
        main.removeCallbacks(systemCeiling)
    }

    override fun onSystemVoiceStarted(utteranceId: String) {
        main.post {
            val heldBefore = gate.held
            gate.onStarted(utteranceId, ours = utteranceId.startsWith(OWN_ID_PREFIX))
            if (utteranceId == ownSystemId) {
                log { "voix système : début signalé (logiciel) +${SystemClock.elapsedRealtime() - ownSystemAt} ms" }
                trip.systemStart(SystemClock.elapsedRealtime() - ownSystemAt)
                Log.i(TAG, "$utteranceId started by the system voice")
            } else if (gate.held && !heldBefore) {
                // Organic Maps guidance on the system voice: nothing of ours starts over it. If ours was being
                // said by the system voice, Organic Maps has just flushed it: forget it without stopping theirs.
                dropOwnSystem()
                execute(queue.hold())
            }
        }
    }

    override fun onSystemVoiceEnded(utteranceId: String) {
        main.post {
            val wait = gate.onEnded(utteranceId, SystemClock.elapsedRealtime())
            if (utteranceId == ownSystemId) {
                log { "voix système : fin" }
                finishOwnSystem()
            }
            wait?.let(::scheduleGateRelease)
        }
    }

    /** Cuts the system voice if it is still saying something, e.g. an instruction of the previous route. */
    private fun stopSystemVoice() {
        if (ownSystem == null && !gate.anyAudible) return
        dropOwnSystem()
        stoppingSystem = true
        try {
            TtsPlayer.INSTANCE.stop()
        } finally {
            stoppingSystem = false
        }
    }

    private fun stopPlaying(request: SpeechRequest) {
        if (ownSystem?.key == request.key) {
            stopSystemVoice()
            return
        }
        val ids = utterances.filterValues { it.key == request.key }.keys
        if (ids.isEmpty()) return
        ids.forEach {
            utterances.remove(it)
            playStartedAt.remove(it)
            audibleIds.remove(it)
        }
        engine?.cancelAll()
    }

    override fun onUtteranceStart(id: String) {
        val at = playStartedAt.remove(id) ?: return
        audibleIds += id
        trip.engineStart(SystemClock.elapsedRealtime() - at)
        Log.i(TAG, "$id started by ${engine?.engineId} after ${SystemClock.elapsedRealtime() - at} ms")
        log { "moteur : début signalé (logiciel) +${SystemClock.elapsedRealtime() - at} ms" }
    }

    override fun onUtteranceDone(id: String) {
        val request = utterances.remove(id) ?: return
        playStartedAt.remove(id)
        audibleIds.remove(id)
        breaker.onSuccess()
        log { "moteur : fin" }
        Log.i(TAG, "$id said by ${engine?.engineId}")
        if (natural?.tooSlow == true) setNaturalAside("trop lente")
        lastSpeechEndAt = SystemClock.elapsedRealtime()
        trip.engineSpoken++
        execute(queue.onPlaybackDone(request.key))
    }

    override fun onUtteranceFailed(id: String, outcome: SynthesisOutcome) {
        val request = utterances.remove(id) ?: return
        playStartedAt.remove(id)
        val wasAudible = audibleIds.remove(id)
        log { "moteur : échec $outcome, voix système" }
        Log.w(TAG, "Utterance failed ($outcome) on ${engine?.engineId}, system voice takes over")
        if (natural == null) {
            breaker.onFailure(SystemClock.elapsedRealtime())
        } else if (naturalGuard.onFailure(outcome)) {
            setNaturalAside(outcome.name)
        }
        if (outcome == SynthesisOutcome.TIMEOUT) trip.timeouts++ else trip.failures++
        if (wasAudible) {
            // The engine was speaking: no overlap with the system voice.
            main.postDelayed({ execute(queue.onPlaybackFailed(request.key)) }, SWITCH_GAP_MS)
        } else {
            execute(queue.onPlaybackFailed(request.key))
        }
    }

    private fun resumeIfFree() {
        if (focus?.inCall == true || gate.held) return
        heldForCall = false
        execute(queue.resume())
    }

    private fun scheduleTick() {
        main.removeCallbacks(tick)
        main.postDelayed(tick, TICK_MS)
    }

    private fun onTick() {
        if (heldForCall && focus?.inCall == false) resumeIfFree()
        execute(queue.tick())
        if (queue.pendingCount > 0) scheduleTick()
    }

    private fun onRouteBuilt() {
        // New route or recalculation: what was queued or is being said may now be wrong. With the experimental
        // voice on, the system voice is cut too, whether it says our fallback or Organic Maps' own instruction.
        utterances.clear()
        playStartedAt.clear()
        audibleIds.clear()
        engine?.cancelAll()
        // Experimental voice on: our queue says every instruction, so what the system voice still says is
        // obsolete. Off: only our own announcements are cut, Organic Maps keeps its default behaviour.
        if (choice.inNavigation || ownSystem != null) stopSystemVoice()
        routeVersion++
        execute(queue.onRouteChanged(routeVersion))
        if (choice.inNavigation) {
            openSession()
            main.postDelayed({ if (!RoutingController.get().isNavigating) closeSession() }, IDLE_CLOSE_MS)
        }
    }

    private fun onNavigation(active: Boolean) {
        if (active) {
            trip.reset()
            if (choice.inNavigation) openSession()
            return
        }
        app?.let { ctx -> if (choice.inNavigation) prefs(ctx).edit { putString(KEY_LAST_TRIP, trip.summary()) } }
        alertKeys.clear()
        // The arrival is said to its end; a stop asked by the driver comes through stop().
        if (queue.playing?.key?.kind == AnnouncementKind.ARRIVAL) {
            main.postDelayed({ if (!RoutingController.get().isNavigating) closeSession() }, ARRIVAL_CLOSE_MS)
        } else {
            closeSession()
        }
    }

    /** Whether the VoltNav Natural model is loaded (native memory), for the memory samples. */
    val naturalLoaded: Boolean get() = natural?.isReady == true

    /**
     * Memory pressure with no guidance (VoltMemory): the speech engine goes, VoltNav Natural's ONNX model with it.
     * It is opened again when the next guidance starts. Never while navigating. Main thread.
     */
    @JvmStatic
    fun releaseIdle(): Boolean {
        if (RoutingController.get().isNavigating || (natural == null && session == null)) return false
        closeSession()
        return true
    }

    /** Counters of one navigation, saved at its end so the driver can check what was really used. */
    private class TripStats {
        private companion object {
            const val MAX_SAMPLES = 500
        }

        var engine: String? = null
        var coldStartMs = -1L
        var engineSpoken = 0
        var failures = 0
        var timeouts = 0
        private val engineStarts = mutableListOf<Long>()
        private val systemStarts = mutableListOf<Long>()
        var fallbacks = 0
        var system = 0
        var skipped = 0
        private var expired = 0
        private var interrupted = 0
        private val notes = mutableListOf<String>()

        fun dropped(reason: DropReason) {
            when (reason) {
                DropReason.EXPIRED -> expired++
                DropReason.INTERRUPTED -> interrupted++
                else -> Unit
            }
        }

        /** Time from our play call to the start reported by the engine (not yet a microphone measurement). */
        fun engineStart(ms: Long) {
            if (engineStarts.size < MAX_SAMPLES) engineStarts += ms
        }

        fun systemStart(ms: Long) {
            if (systemStarts.size < MAX_SAMPLES) systemStarts += ms
        }

        private fun pct(values: List<Long>, p: Int): String =
            if (values.isEmpty()) "-" else values.sorted()[(values.size - 1) * p / 100].toString()

        fun note(text: String) {
            if (notes.size < 3) notes += text
        }

        fun reset() {
            engineSpoken = 0
            failures = 0
            timeouts = 0
            engineStarts.clear()
            systemStarts.clear()
            fallbacks = 0
            system = 0
            skipped = 0
            expired = 0
            interrupted = 0
            notes.clear()
        }

        fun summary() = "moteur=${engine ?: "-"} démarrage=${coldStartMs}ms dites_par_le_moteur=$engineSpoken " +
            "échecs=$failures délais_dépassés=$timeouts replis_voix_système=${fallbacks + system} " +
            "début_moteur_p50/p95=${pct(engineStarts, 50)}/${pct(engineStarts, 95)}ms " +
            "début_voix_système_p50/p95=${pct(systemStarts, 50)}/${pct(systemStarts, 95)}ms " +
            "non_dites_niveau=$skipped " +
            "périmées=$expired interrompues=$interrupted" + notes.joinToString("") { " ; $it" }
    }
}
