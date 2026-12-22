package com.mom.bus

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.mom.bus.core.Announcer
import com.mom.bus.core.AppConfig
import com.mom.bus.core.Arrival
import com.mom.bus.core.Arrivals
import com.mom.bus.core.Direction
import com.mom.bus.core.EtaParams
import com.mom.bus.core.LineConfig
import com.mom.bus.core.Route
import com.mom.bus.core.Schedule
import com.mom.bus.core.Stop
import com.mom.bus.data.ConfigStore
import com.mom.bus.data.HttpBusSource
import com.mom.bus.location.Locator
import com.mom.bus.ui.Views
import com.mom.bus.update.Updater
import com.mom.bus.voice.Speaker
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The whole app: pick a direction, then see and hear when the nearest vehicle reaches the stop
 * closest to the phone. The answer keeps updating while it is on screen.
 */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var views: Views
    private lateinit var speaker: Speaker
    private lateinit var locator: Locator
    private lateinit var config: AppConfig
    private val store by lazy { ConfigStore(this) }
    private val updater by lazy { Updater(this) }
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.CHINA)
    private val tick = Runnable { refreshWatch() }

    /** The line to ask about; null while there are several to choose from. */
    private var line: LineConfig? = null
    private var screen: View? = null
    private var busy = false
    private var afterPermission: (() -> Unit)? = null

    /** The stop shown on the result screen; null everywhere else. */
    private var watch: Watch? = null

    /** A newer version of the app, downloaded and waiting to be installed. */
    private var update: File? = null
    private var checkedRelease: Long = 0

    /** False once it turns out that the phone has no speech engine that speaks Chinese. */
    private var voiceAvailable = true

    /** One answer from the interface. */
    private class Answer(
        val stop: Stop,
        val walkMeters: Int?,
        val arrivals: List<Arrival>,
        val headway: Int?,
        val inService: Boolean,
    )

    /** What the result screen shows between two updates. */
    private class Watch(val line: LineConfig, val direction: Direction, var stop: Stop, var walkMeters: Int?) {
        var arrivals: List<Arrival> = emptyList()
        var headway: Int? = null
        var inService = true
        var updatedAt = 0L
        var stale = false
        var saidArriving = false
    }

    private class NoPositionException : Exception("no usable position")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val edges = edges(insets)
            view.setPadding(edges[0], edges[1], edges[2], edges[3])
            insets
        }
        views = Views(this)
        locator = Locator(this)
        config = try {
            store.load()
        } catch (error: Exception) {
            setContentView(views.text("配置文件读不出来，请重新安装。\n\n${error.message}", 28f))
            return
        }
        speaker = Speaker(this)
        // Whoever sets the phone up needs to see it when there is no voice to be had.
        speaker.onSettled = { available ->
            if (!isDestroyed) {
                voiceAvailable = available
                if (watch == null && !busy) {
                    showHome()
                    promptUpdate()
                }
            }
        }
        line = config.lines.singleOrNull()
        showHome()
        speaker.speak(Announcer.greeting())
        raiseVolumeIfMuted()

        val atStart = config
        executor.execute {
            val newer = store.refresh(atStart)
            if (newer != null) main.post { if (!isDestroyed) configured(newer) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (watch != null) refreshWatch()
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        executor.shutdownNow()
        speaker.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION) afterPermission?.let { afterPermission = null; it() }
    }

    /** Room for the status and navigation bars, which the app draws behind. */
    private fun edges(insets: WindowInsets): IntArray =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            intArrayOf(bars.left, bars.top, bars.right, bars.bottom)
        } else {
            @Suppress("DEPRECATION")
            intArrayOf(
                insets.systemWindowInsetLeft,
                insets.systemWindowInsetTop,
                insets.systemWindowInsetRight,
                insets.systemWindowInsetBottom,
            )
        }

    private fun configured(newer: AppConfig) {
        config = newer
        raiseVolumeIfMuted()
        if (watch == null) {
            line = newer.lines.firstOrNull { it.id == line?.id } ?: newer.lines.singleOrNull()
            showHome()
        }
        checkForUpdate()
    }

    // ---- updating the app itself -------------------------------------------------

    /** Downloads the version the configuration publishes when it is newer than this one. */
    private fun checkForUpdate() {
        val release = config.release ?: return
        val published = release.versionCode
        if (published <= updater.currentVersionCode() || published == checkedRelease) return
        checkedRelease = published
        executor.execute {
            val file = runCatching { updater.download(release) }.getOrNull()
            main.post {
                if (!isDestroyed && file != null) {
                    update = file
                    promptUpdate()
                }
            }
        }
    }

    /** Offers the update, but never over an answer someone is waiting for. */
    private fun promptUpdate() {
        val file = update ?: return
        if (busy || watch != null) return
        setScreen(
            views.column().apply {
                addView(views.stretched(views.text("🎉", 110f), 1f))
                addView(views.block(views.text("有新版本", 56f)))
                addView(views.stretched(views.button("更新", "⬆️", RED, 64f) { install(file) }, 1.5f))
                addView(views.stretched(views.button("以后再说", "", SLATE, 32f) { update = null; showHome() }, 0.6f))
            },
        )
        speaker.speak("有新版本。请按红色的更新按钮。")
    }

    private fun install(file: File) {
        if (!updater.canInstall()) {
            speaker.speak("请先允许安装应用。")
            updater.askToAllowInstalls()
            return
        }
        try {
            updater.install(file)
            speaker.speak("正在更新。请按屏幕上的安装。")
        } catch (error: Exception) {
            speaker.speak("没有更新成功。请稍后再按一次。")
            showHome()
        }
    }

    /** Someone who cannot read will not find the volume slider: the voice must simply be audible. */
    @Suppress("DEPRECATION")
    private fun raiseVolumeIfMuted() {
        val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val wanted = (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * config.minVolumePercent).roundToInt()
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) < wanted) {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, wanted, 0) }
        }
    }

    private fun setScreen(view: View) {
        screen?.let { root.removeView(it) }
        screen = view
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    // ---- home ------------------------------------------------------------------

    private fun showHome() {
        busy = false
        watch = null
        main.removeCallbacks(tick)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val content = views.column()
        val current = line
        if (current == null) {
            content.addView(views.block(views.text("先点要坐的车", 36f, GRAY, bold = false)))
            for (item in config.lines) {
                content.addView(
                    views.stretched(views.button("${item.name}路", "🚌", ORANGE, 60f) { line = item; showHome() }, 1f),
                )
            }
        } else {
            content.addView(views.block(views.text("${current.name}路", 64f)))
            for (direction in current.directions) {
                content.addView(
                    views.stretched(views.button(direction.name, direction.emoji, direction.color, 60f) { query(direction) }, 1f),
                )
            }
        }
        if (!voiceAvailable) {
            content.addView(views.block(views.text("⚠️ 这台手机没有能说中文的语音引擎，请安装一个", 26f, YELLOW, bold = false)))
        }
        setScreen(content)
    }

    // ---- asking ----------------------------------------------------------------

    private fun query(direction: Direction) {
        val current = line ?: return
        if (busy) return
        busy = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setScreen(
            views.column().apply {
                addView(views.stretched(views.text("🔊", 120f), 1f))
                addView(views.block(views.text("正在查车", 56f)))
                addView(views.block(views.text("${direction.emoji} ${direction.name}方向 · 请稍等", 36f)))
                addView(views.stretched(View(this@MainActivity), 1f, margin = false))
            },
        )
        speaker.speak(Announcer.searching(current.name, direction.name))
        withLocationPermission {
            val app = config
            // Every ask starts from where the phone is now.
            val position = locator.refresh(POSITION_TIMEOUT_MS)
            executor.execute {
                val outcome = runCatching { ask(app, current, direction, position) }
                main.post {
                    if (isDestroyed) return@post
                    busy = false
                    val answer = outcome.getOrNull()
                    if (answer != null) showAnswer(current, direction, answer) else failure(direction, outcome.exceptionOrNull() ?: Exception())
                }
            }
        }
    }

    private fun withLocationPermission(action: () -> Unit) {
        if (locator.hasPermission()) {
            action()
        } else {
            afterPermission = action
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQUEST_LOCATION,
            )
        }
    }

    /** Asks the interface and works out the arrivals. Blocking. */
    private fun ask(app: AppConfig, current: LineConfig, direction: Direction, position: Locator.Waiter?): Answer {
        val snapshot = HttpBusSource(app.apiUrl, app.appId).fetch(current, direction)
        val route = Route(snapshot.stops, current.isLoop)
        // What recorded traffic says about this stretch of the day sharpens the plain estimate.
        val now = Calendar.getInstance()
        val weekday = Schedule.weekday(now)
        val minute = Schedule.minutesOfDay(now)
        val model = current.model
        val dayType = model.dayType(weekday)
        val cell = model.cell(weekday, minute)
        val params = EtaParams(
            speedKmh = app.eta.speedKmh,
            layoverMinutes = model.layoverMinutes(cell, app.eta.layoverMinutes),
            offRouteMeters = app.eta.offRouteMeters,
            lookAheadMinutes = app.eta.lookAheadMinutes,
            segmentSeconds = { index -> model.segmentSeconds(cell, index) },
            correction = model.correction(cell),
        )
        val (stop, walking) = pickStop(route, direction, position?.await(POSITION_GRACE_MS))
        return Answer(
            stop = stop,
            walkMeters = walking,
            arrivals = Arrivals.compute(route, stop, snapshot.buses, params),
            headway = model.headwayMinutes(cell),
            inService = model.inService(dayType, minute),
        )
    }

    /**
     * The stop of this direction closest to the phone.
     *
     * Without a usable position, because there is none, or it is too rough, or it lies far from the
     * line as one from another town does, the stop is the one the direction names as its default:
     * 长林路口 for route 102. The distance to the stop is only told for a real position.
     */
    private fun pickStop(route: Route, direction: Direction, location: Location?): Pair<Stop, Int?> {
        val range = direction.firstOrder..direction.lastOrder
        if (location != null && location.accuracy <= MAX_LOCATION_ERROR_METERS) {
            val nearest = route.nearestStop(location.latitude, location.longitude, range)
            if (nearest != null && nearest.second <= MAX_STOP_DISTANCE_METERS) {
                return nearest.first to nearest.second.roundToInt()
            }
        }
        val stop = if (direction.defaultStop in range) route.stop(direction.defaultStop) else null
        return Pair(stop ?: throw NoPositionException(), null)
    }

    // ---- result ----------------------------------------------------------------

    private fun showAnswer(current: LineConfig, direction: Direction, answer: Answer) {
        val created = Watch(current, direction, answer.stop, answer.walkMeters)
        created.arrivals = answer.arrivals
        created.headway = answer.headway
        created.inService = answer.inService
        created.updatedAt = System.currentTimeMillis()
        created.saidArriving = answer.arrivals.firstOrNull()?.let(Announcer::isArriving) ?: false
        watch = created
        renderResult(created)
        speaker.speak(
            if (answer.inService) {
                Announcer.result(current.name, direction.name, answer.stop.name, answer.walkMeters, answer.arrivals, answer.headway)
            } else {
                Announcer.outOfService()
            },
        )
        scheduleTick()
    }

    private fun scheduleTick() {
        main.removeCallbacks(tick)
        val shown = watch ?: return
        if (shown.inService) main.postDelayed(tick, REFRESH_MS)
    }

    private fun refreshWatch() {
        val shown = watch ?: return
        main.removeCallbacks(tick)
        val app = config
        // Each update asks where the phone is now, briefly, so the stop on screen follows it.
        val position = locator.refresh(REFRESH_POSITION_TIMEOUT_MS)
        executor.execute {
            val outcome = runCatching { ask(app, shown.line, shown.direction, position) }
            main.post {
                if (!isDestroyed && watch === shown) refreshed(shown, outcome)
            }
        }
    }

    /** A fresh answer for the stop on screen. The screen always follows; the voice only speaks on news. */
    private fun refreshed(shown: Watch, outcome: Result<Answer>) {
        val answer = outcome.getOrNull()
        if (answer == null) {
            // Keep the last answer on screen; the next update may go through.
            shown.stale = true
            renderResult(shown)
            scheduleTick()
            return
        }
        val before = shown.arrivals
        val moved = answer.stop.order != shown.stop.order
        shown.stop = answer.stop
        shown.walkMeters = answer.walkMeters
        shown.arrivals = answer.arrivals
        shown.headway = answer.headway
        shown.updatedAt = System.currentTimeMillis()
        shown.stale = false
        renderResult(shown)
        val follow = Announcer.followUp(
            shown.line.name, shown.direction.name, shown.stop.name, shown.walkMeters,
            before, answer.arrivals, moved, shown.saidArriving, answer.headway,
        )
        shown.saidArriving = follow.saidArriving
        follow.speech?.let { speaker.speak(it) }
        scheduleTick()
    }

    /** Kept short enough for the minutes to be seen on a small phone without scrolling. */
    private fun renderResult(shown: Watch) {
        val content = views.column()
        content.addView(
            views.block(
                views.text("${shown.direction.emoji} ${shown.line.name}路  ${shown.direction.name}方向", 32f)
                    .apply { setBackgroundColor(shown.direction.color) },
            ),
        )
        val body = views.column()
        val first = shown.arrivals.firstOrNull()
        // Most important first, so that the stop and the minutes are on screen whatever the
        // lengths of the names further down.
        body.addView(views.block(views.text("🚏 在这一站上车", 28f, GRAY, bold = false)))
        body.addView(views.block(views.fitText(shown.stop.name, 60f, 32f)))
        shown.walkMeters?.let {
            val words = if (it < 30) "车站就在你身边" else "离你约 ${roundedTen(it)} 米"
            body.addView(views.block(views.text(words, 28f, GRAY, bold = false)))
        }
        if (shown.stale) {
            val stamp = timeFormat.format(Date(shown.updatedAt))
            body.addView(views.block(views.text("网络不好，这是 $stamp 查到的", 26f, YELLOW, bold = false)))
        }
        when {
            !shown.inService -> body.addView(views.block(views.text("🌙 已经收班", 52f)))
            first == null -> {
                body.addView(views.block(views.fitText("🚌 现在没有车过来", 48f, 30f)))
                shown.headway?.let { body.addView(views.block(views.text("平时大约每 $it 分钟一班", 30f, GRAY))) }
            }
            first.atStop -> body.addView(views.block(views.fitText("🚌 车现在到站", 60f, 36f, YELLOW)))
            else -> {
                body.addView(views.block(views.fitText("约 ${Announcer.minutesShown(first.minutes)} 分钟到", 64f, 40f, YELLOW)))
                body.addView(views.block(views.text("还有 ${first.remainingStops} 站", 40f)))
                val where = when {
                    first.remainingStops > 1 -> "🚌 快到 ${first.nextStop} 站"
                    first.atTerminus -> "🚌 在起点站准备发车"
                    else -> "🚌 正开过来"
                }
                body.addView(views.block(views.fitText(where, 30f, 20f)))
            }
        }
        shown.arrivals.getOrNull(1)?.let {
            body.addView(views.block(views.text("下一班 约 ${Announcer.minutesShown(it.minutes)} 分钟", 30f)))
        }
        content.addView(
            ScrollView(this).apply {
                addView(body)
                isVerticalScrollBarEnabled = false
            },
            LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f),
        )
        content.addView(
            rowOf(
                views.share(views.button("再说一遍", "🔊", ORANGE, 32f, pictogramSp = 44f) { repeatAnnouncement() }, 1f),
                views.share(views.button("返回", "⬅", SLATE, 32f, pictogramSp = 44f) { goBack() }, 1f),
            ),
            LinearLayout.LayoutParams(MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        setScreen(content)
    }

    /** Asks afresh, from where the phone is now, and says the answer. */
    private fun repeatAnnouncement() {
        watch?.let { query(it.direction) }
    }

    private fun goBack() {
        showHome()
        speaker.speak(Announcer.choose())
    }

    private fun failure(direction: Direction, error: Throwable) {
        val shown = watch
        if (shown != null && shown.direction == direction) {
            // An update failed: the answer already on screen is still the best there is.
            shown.stale = true
            renderResult(shown)
            scheduleTick()
            return
        }
        val noPosition = error is NoPositionException
        setScreen(
            views.column().apply {
                addView(views.stretched(views.text(if (noPosition) "📍" else "😟", 120f), 1f))
                addView(
                    views.block(
                        views.text(
                            if (noPosition) "不知道你在哪里\n请到室外空旷的地方，再按一次" else "没有查到\n请看看网络，稍后再按一次",
                            40f,
                        ),
                    ),
                )
                addView(views.stretched(View(this@MainActivity), 1f, margin = false))
                addView(
                    rowOf(
                        views.share(views.button("再试一次", "🔄", ORANGE, 36f) { query(direction) }, 1f),
                        views.share(views.button("返回", "⬅", SLATE, 36f) { goBack() }, 1f),
                    ),
                    LinearLayout.LayoutParams(MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            },
        )
        speaker.speak(if (noPosition) Announcer.noPosition() else Announcer.noNetwork())
    }

    private fun rowOf(vararg buttons: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        buttons.forEach { addView(it) }
    }

    private fun roundedTen(meters: Int): Int = (meters / 10.0).roundToInt() * 10

    private companion object {
        const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
        val ORANGE = 0xFFEF6C00.toInt()
        val RED = 0xFFC62828.toInt()
        val SLATE = 0xFF455A64.toInt()
        val YELLOW = 0xFFFFD54F.toInt()
        val GRAY = 0xFFB0BEC5.toInt()
        const val REQUEST_LOCATION = 1
        const val POSITION_TIMEOUT_MS = 8_000L
        const val POSITION_GRACE_MS = 3_000L
        const val REFRESH_POSITION_TIMEOUT_MS = 3_000L
        const val REFRESH_MS = 25_000L
        const val MAX_LOCATION_ERROR_METERS = 800f
        const val MAX_STOP_DISTANCE_METERS = 2_000.0
    }
}
