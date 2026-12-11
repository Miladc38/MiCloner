package com.milad.micloner.core

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import com.milad.micloner.engine.DeepRewrite
import com.milad.micloner.stub.Json
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * v1.3: the full dex string-pool rewrite (ARSCLib, ~400–500 MB for a big dex) runs here, in its own process
 * (`:dexrw`, largeHeap), so an out-of-memory kills only this helper and the clone build falls back to the v1.2.1
 * behaviour. One request = in.dex + out.dex + a JSON map of old → new strings, all in Mi Cloner's cache dir.
 */
class DexRewriteService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        live++
        thread = HandlerThread("dexrw").apply { start() }
        messenger = Messenger(Handler(thread.looper) { msg -> handle(msg); true })
    }

    private fun handle(msg: Message) {
        val d = msg.data
        val reply = Message.obtain(null, 2)
        val out = Bundle()
        try {
            val t0 = System.currentTimeMillis()
            if (d.getString("mode") == "codepatch") {
                // v1.7.7 "Remove ads" / "Allow screenshots": one dex rewritten with the plan (dexlib2, big heap here)
                val stats = com.milad.micloner.engine.DexPatcher.patchFile(File(d.getString("in")!!), File(d.getString("out")!!), File(d.getString("map")!!).readText())
                out.putString("stats", stats)
            } else {
                val map = Json.obj(Json.parse(File(d.getString("map")!!).readText())).mapValues { it.value.toString() }
                DeepRewrite.fullRewriteFile(File(d.getString("in")!!), File(d.getString("out")!!), map)
            }
            out.putBoolean("ok", true)
            out.putLong("ms", System.currentTimeMillis() - t0)
        } catch (t: Throwable) {
            out.putBoolean("ok", false)
            out.putString("error", "${t.javaClass.simpleName}: ${t.message}")
        }
        out.putInt("pid", Process.myPid())
        reply.data = out
        runCatching { msg.replyTo?.send(reply) }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    /**
     * v1.3.2: the helper ends ITSELF once Mi Cloner unbinds (frees the big heap). Mi Cloner no longer calls
     * Process.killProcess on it — HyperOS logs every cross-process kill as a "debug Manslaughter problem" error.
     */
    override fun onUnbind(intent: Intent?): Boolean {
        Handler(mainLooper).postDelayed({ stopSelf() }, 300)
        return false
    }

    override fun onDestroy() {
        thread.quitSafely()
        live--
        super.onDestroy()
        // Only this private :dexrw process exits (it holds no other components); clean JVM exit, no kill signal.
        // A new bind in the meantime (next clone of a batch) creates a new instance → live > 0 → stay alive.
        Handler(mainLooper).postDelayed({ if (live == 0) System.exit(0) }, 400)
    }

    companion object {
        /** Service instances alive in this (:dexrw) process. Main thread only. */
        private var live = 0

        /** v1.7.7: code patches for one dex in the :dexrw process; returns the stats JSON. */
        fun codePatch(context: Context, input: File, output: File, planJson: String): String {
            val planFile = File(input.parentFile, input.name + ".plan.json").apply { writeText(planJson) }
            try { return call(context, input, output, planFile, "codepatch").getString("stats") ?: "{}" } finally { planFile.delete() }
        }

        /** Blocking call from a worker thread. Throws on any failure (incl. the helper process dying). */
        fun rewrite(context: Context, input: File, output: File, map: Map<String, String>, timeoutMin: Long = 10) {
            val mapFile = File(input.parentFile, input.name + ".map.json").apply { writeText(Json.write(map)) }
            try { call(context, input, output, mapFile, "rewrite", timeoutMin) } finally { mapFile.delete() }
        }

        private fun call(context: Context, input: File, output: File, mapFile: File, mode: String, timeoutMin: Long = 10): Bundle {
            val replyThread = HandlerThread("dexrw-reply").apply { start() }
            val latch = CountDownLatch(1)
            var result: Bundle? = null
            var error: String? = null
            val replyTo = Messenger(Handler(replyThread.looper) { m -> result = m.data; latch.countDown(); true })
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    try {
                        val m = Message.obtain(null, 1)
                        m.data = Bundle().apply { putString("in", input.path); putString("out", output.path); putString("map", mapFile.path); putString("mode", mode) }
                        m.replyTo = replyTo
                        Messenger(binder).send(m)
                        binder?.linkToDeath({ error = "rewrite process died (likely out of memory)"; latch.countDown() }, 0)
                    } catch (t: Throwable) { error = t.toString(); latch.countDown() }
                }
                override fun onServiceDisconnected(name: ComponentName?) { error = error ?: "rewrite process disconnected"; latch.countDown() }
                override fun onBindingDied(name: ComponentName?) { error = error ?: "rewrite binding died"; latch.countDown() }
            }
            val ok = context.bindService(Intent(context, DexRewriteService::class.java), conn, Context.BIND_AUTO_CREATE)
            try {
                if (!ok) throw IllegalStateException("cannot start the rewrite process")
                if (!latch.await(timeoutMin, TimeUnit.MINUTES)) throw IllegalStateException("rewrite timed out")
                val r = result ?: throw IllegalStateException(error ?: "no reply")
                if (!r.getBoolean("ok")) throw IllegalStateException(r.getString("error") ?: "rewrite failed")
                // The helper exits by itself after we unbind (see onUnbind): no killProcess from Mi Cloner.
                return r
            } finally {
                runCatching { context.unbindService(conn) }
                replyThread.quitSafely()
            }
        }
    }
}
