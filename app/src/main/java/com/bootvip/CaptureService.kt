package com.bootvip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class CaptureService : Service() {
    companion object {
        const val ACTION_START = "com.bootvip.START"
        const val ACTION_STOP = "com.bootvip.STOP"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "resultData"
        private const val CHANNEL = "bootvip_capture"
        private const val NOTIFICATION_ID = 71
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var interpreter: Interpreter? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val busy = AtomicBoolean(false)
    private var lastRun = 0L
    private var screenW = 0
    private var screenH = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startForeground(NOTIFICATION_ID, notification("يعمل: التقاط الشاشة وتحليل YOLO"))
        if (projection == null) startCapture(intent)
        return START_NOT_STICKY
    }

    private fun notification(message: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "BootVIP capture", NotificationManager.IMPORTANCE_LOW)
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("BootVIP Vision").setContentText(message)
            .setOngoing(true).build()
    }

    private fun startCapture(intent: Intent?) {
        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: return
        val data = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") (intent.getParcelableExtra(EXTRA_DATA) as? Intent)
        if (data == null) { stopSelf(); return }

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(metrics)
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels

        worker = HandlerThread("BootVIP-Inference").also { it.start() }
        handler = Handler(worker!!.looper)
        try {
            val model = assets.open("yolov8n_int8.tflite").use { it.readBytes() }
            val buffer = ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder())
            buffer.put(model).rewind()
            interpreter = Interpreter(buffer, Interpreter.Options().setNumThreads(2))
        } catch (e: Exception) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification("خطأ تحميل النموذج: ${e.message}"))
            stopSelf(); return
        }

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(code, data)
        reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ r ->
            val now = System.currentTimeMillis()
            if (now - lastRun < 250 || !busy.compareAndSet(false, true)) {
                r.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val image = r.acquireLatestImage() ?: run { busy.set(false); return@setOnImageAvailableListener }
            lastRun = now
            handler?.post {
                try { analyze(image) } catch (_: Exception) { } finally { image.close(); busy.set(false) }
            } ?: run { image.close(); busy.set(false) }
        }, handler)

        display = projection?.createVirtualDisplay(
            "BootVIP", screenW, screenH, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface, null, handler
        )
    }

    private fun analyze(image: Image) {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * screenW
        val padded = Bitmap.createBitmap(screenW + rowPadding / pixelStride, screenH, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(buffer)
        val frame = Bitmap.createBitmap(padded, 0, 0, screenW, screenH)
        padded.recycle()

        val size = 320
        val scale = min(size.toFloat() / screenW, size.toFloat() / screenH)
        val nw = max(1, (screenW * scale).toInt())
        val nh = max(1, (screenH * scale).toInt())
        val resized = Bitmap.createScaledBitmap(frame, nw, nh, true)
        val input = ByteBuffer.allocateDirect(1 * 3 * size * size * 4).order(ByteOrder.nativeOrder())
        val padX = (size - nw) / 2
        val padY = (size - nh) / 2
        val pixels = IntArray(nw * nh)
        resized.getPixels(pixels, 0, nw, 0, 0, nw, nh)
        // Model input is FLOAT32 NCHW [1,3,320,320], normalized to [0,1].
        val chw = FloatArray(3 * size * size)
        for (y in 0 until nh) for (x in 0 until nw) {
            val c = pixels[y * nw + x]
            val p = (y + padY) * size + (x + padX)
            chw[p] = ((c shr 16) and 255) / 255f
            chw[size * size + p] = ((c shr 8) and 255) / 255f
            chw[2 * size * size + p] = (c and 255) / 255f
        }
        chw.forEach { input.putFloat(it) }
        input.rewind()
        val output = Array(1) { Array(6) { FloatArray(2100) } }
        interpreter?.run(input, output)
        val detections = decode(output[0], scale, padX, padY)
        // Detection count is logged for diagnostics; no taps or game input are generated.
        android.util.Log.i("BootVIP", "YOLO detections=${detections.size}")
        frame.recycle(); resized.recycle()
    }

    private data class Det(val cls: Int, val score: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    private fun decode(out: Array<FloatArray>, scale: Float, px: Int, py: Int): List<Det> {
        val raw = ArrayList<Det>()
        for (i in 0 until 2100) {
            val s0 = out[4][i]; val s1 = out[5][i]
            val cls = if (s0 >= s1) 0 else 1
            val score = max(s0, s1)
            if (score < 0.35f) continue
            val cx = out[0][i]; val cy = out[1][i]; val w = out[2][i]; val h = out[3][i]
            val x1 = ((cx - w / 2f) - px) / scale
            val y1 = ((cy - h / 2f) - py) / scale
            val x2 = ((cx + w / 2f) - px) / scale
            val y2 = ((cy + h / 2f) - py) / scale
            raw.add(Det(cls, score, x1, y1, x2, y2))
        }
        val kept = ArrayList<Det>()
        for (d in raw.sortedByDescending { it.score }) {
            if (kept.none { it.cls == d.cls && iou(it, d) > 0.45f }) kept.add(d)
        }
        return kept
    }

    private fun iou(a: Det, b: Det): Float {
        val iw = max(0f, min(a.x2, b.x2) - max(a.x1, b.x1))
        val ih = max(0f, min(a.y2, b.y2) - max(a.y1, b.y1))
        val inter = iw * ih
        val aa = max(0f, a.x2-a.x1) * max(0f, a.y2-a.y1)
        val ab = max(0f, b.x2-b.x1) * max(0f, b.y2-b.y1)
        return inter / (aa + ab - inter + 1e-6f)
    }

    override fun onDestroy() {
        display?.release(); reader?.close()
        projection?.stop()
        interpreter?.close()
        worker?.quitSafely()
        super.onDestroy()
    }
}
