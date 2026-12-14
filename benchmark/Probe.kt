package ru.mos.food

import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.Trace
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.navigation.NavHostController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue

// Compiled only in the temporary profiling APK. Every timestamp uses CLOCK_MONOTONIC.
internal object Probe {
    lateinit var list: LazyListState
    lateinit var search: (String) -> Unit
    lateinit var selectOnline: () -> Unit
    lateinit var favorite: () -> Unit
    private lateinit var activity: MainActivity
    private lateinit var mode: String
    private val frames = ConcurrentLinkedQueue<LongArray>()
    private val thread = HandlerThread("Frame samples").apply { start() }
    private val handler = Handler(thread.looper)
    private val listener = Window.OnFrameMetricsAvailableListener { _, f, dropped ->
        frames.add(longArrayOf(f.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
            f.getMetric(FrameMetrics.TOTAL_DURATION), f.getMetric(FrameMetrics.DEADLINE),
            f.getMetric(FrameMetrics.DRAW_DURATION), dropped.toLong(),
            f.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION) + f.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
            f.getMetric(FrameMetrics.ANIMATION_DURATION) + f.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
            f.getMetric(FrameMetrics.DRAW_DURATION) + f.getMetric(FrameMetrics.SYNC_DURATION) +
            f.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)))
    }

    fun event(name: String, vararg fields: Any) {
        val t = System.nanoTime()
        Log.i("FoodBench", "$t $name " + fields.joinToString(" "))
        Trace.beginSection("FoodBench/$name")
        Trace.endSection()
    }

    var startup = false
    fun <T> measure(label: String, block: () -> T): T {
        val start = System.nanoTime()
        Trace.beginSection("FoodBench/$label")
        try { return block() } finally {
            Trace.endSection()
            event(label, (System.nanoTime() - start) / 1e6, Thread.currentThread().name)
        }
    }

    fun schedule(context: android.content.Context) {
        if (startup) measure("schedule") { CatalogSyncWorker.schedule(context) }
    }

    fun attach(owner: MainActivity) {
        activity = owner
        startup = owner.intent.getBooleanExtra("startup", false)
        if (owner.intent.getBooleanExtra("strict", false)) {
            android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.Builder()
                .detectDiskReads().detectDiskWrites().detectNetwork().penaltyListener(
                    java.util.concurrent.Executor { it.run() }
                ) { v -> Log.i("FoodBench", "Strict " + Log.getStackTraceString(v)) }.build())
        }
        mode = owner.intent.getStringExtra("bench") ?: "idle"
        event("create", mode, Process.getStartElapsedRealtime())
        if (mode == "check") {
            owner.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                    owner.lifecycle.removeObserver(this)
                    val context = activity.applicationContext
                    CoroutineScope(Dispatchers.IO).launch {
                        val wm = androidx.work.WorkManager.getInstance(context)
                        val work = androidx.work.OneTimeWorkRequestBuilder<CatalogSyncWorker>().build()
                        event("backgroundStart")
                        wm.enqueue(work).result.get()
                        val info = wm.getWorkInfoByIdFlow(work.id).first { it?.state?.isFinished == true }
                        event("backgroundDone", requireNotNull(info).state)
                    }
                }
            })
        }
        if (mode == "scroll") owner.window.addOnFrameMetricsAvailableListener(listener, handler)
    }

    @Composable fun drawn(name: String, vararg fields: Any) {
        val view = LocalView.current
        DisposableEffect(name) {
            val callback = Runnable { event(name, *fields) }
            val observer = view.viewTreeObserver
            observer.registerFrameCommitCallback(callback)
            onDispose { if (observer.isAlive) observer.unregisterFrameCommitCallback(callback) }
        }
    }

    private suspend fun scroll(down: Boolean) {
        val direction = if (down) "down" else "up"
        val distance = activity.resources.displayMetrics.heightPixels * 0.55f * if (down) 1 else -1
        val start = System.nanoTime()
        val cpu = Process.getElapsedCpuTime()
        var steps = 0
        event("begin", direction)
        do {
            check(++steps <= 100)
            list.animateScrollBy(distance, tween(400, easing = LinearEasing))
            delay(300)
        } while (if (down) list.canScrollForward else list.canScrollBackward)
        val elapsed = Process.getElapsedCpuTime() - cpu
        val end = System.nanoTime()
        val edge = list.layoutInfo.visibleItemsInfo.let { if (down) it.last().key else list.firstVisibleItemIndex }
        event("edge", direction, edge, steps, elapsed)
        delay(300)
        val samples = frames.filter { it[0] in start..end }
        event("frames", direction, samples.size, samples.count { it[1] > it[2] },
            samples.sumOf { it[4] }, samples.count { it[2] <= 0 })
        // Keep the frame samples outside the timed interval.
        samples.chunked(40).forEach { group ->
            event("samples", direction, group.joinToString(";") { it.joinToString(",") })
        }
        frames.clear()
        delay(3000)
    }

    @Composable fun Controls(nav: NavHostController, model: OnlineCatalogModel) {
        drawn("firstFrame")
        LaunchedEffect(Unit) {
            if (mode == "prepare") {
                withContext(Dispatchers.IO) {
                    DiaryDb(activity.applicationContext).use { db ->
                        val day = LocalDate.now().toString()
                        if (db.entries(day).isEmpty()) repeat(20) { db.add(day, Entry(1, 1, "Завтрак")) }
                        db.setFavorite(1, false)
                    }
                }
                event("prepared")
                return@LaunchedEffect
            }
            if (startup && mode in listOf("seed","finish","warm","restore","check")) {
                launch {
                    snapshotFlow { model.cachedRecipes.size == 50 }.first { it }
                    val count = withContext(Dispatchers.IO) {
                        androidx.work.WorkManager.getInstance(activity.applicationContext)
                            .getWorkInfosForUniqueWork("catalog-sync").get().count { !it.state.isFinished }
                    }
                    event("workers", count)
                }
            }
            if (mode == "finish") {
                snapshotFlow { model.cachedRecipes.size == 50 && !model.state.loading }.first { it }
                delay(1400)
                activity.finish()
                return@LaunchedEffect
            }
            if (mode == "offline") {
                snapshotFlow { model.state.error != null && model.cachedRecipes.size == 50 }.first { it }
                delay(600)
                event("offline", model.cachedRecipes.size)
                nav.navigate("online/1")
                return@LaunchedEffect
            }
            if (mode !in listOf("scroll", "actions", "seed")) return@LaunchedEffect
            snapshotFlow { !model.state.loading && model.cachedRecipes.size == 50 }.first { it }
            delay(900)
            selectOnline()
            delay(900)
            when (mode) {
                "scroll" -> {
                    scroll(true)
                    scroll(false)
                }
                "actions" -> {
                    for (id in 1..10) {
                        event("open", id)
                        nav.navigate("online/$id")
                        delay(750)
                        nav.popBackStack()
                        delay(650)
                    }
                    event("returned")
                    delay(3000)
                    event("query")
                    search("pizza")
                    delay(800)
                    search("")
                    delay(600)
                    event("manual")
                    model.refresh()
                    delay(200)
                    snapshotFlow { !model.state.loading }.first { it }
                    delay(600)
                    nav.navigate("recipe/1")
                    delay(800)
                    event("toggle")
                    favorite()
                    delay(650)
                    nav.popBackStack()
                    delay(700)
                    event("day")
                    nav.navigate("diary")
                    delay(900)
                }
            }
            event("done", mode)
        }
    }
}
