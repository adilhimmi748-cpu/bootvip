package com.bootvip

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private lateinit var captureStatus: TextView
    private lateinit var shizukuStatus: TextView

    private val requestCode = 4107

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread { refreshShizukuState() }
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread {
            shizukuStatus.text = "Shizuku Next: انقطع الاتصال — كنستنى إعادة الاتصال"
        }
    }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == requestCode) {
            runOnUiThread {
                if (result == PackageManager.PERMISSION_GRANTED && Shizuku.pingBinder()) {
                    shizukuStatus.text = "Shizuku Next: متصل ومصرّح به"
                } else {
                    shizukuStatus.text = "Shizuku Next: الإذن مرفوض أو الاتصال غير متاح"
                }
            }
        }
    }

    private val capture = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svc = Intent(this, CaptureService::class.java).apply {
                action = CaptureService.ACTION_START
                putExtra(CaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(CaptureService.EXTRA_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, svc)
            captureStatus.text = "التقاط الشاشة وتحليل YOLO يعملان"
        } else {
            captureStatus.text = "تم إلغاء إذن التقاط الشاشة"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 48, 28, 24)
        }
        val title = TextView(this).apply {
            text = "BootVIP Vision"
            textSize = 25f
        }
        shizukuStatus = TextView(this).apply {
            text = "Shizuku Next: كيتحقق من الاتصال..."
            textSize = 16f
            setPadding(0, 18, 0, 8)
        }
        val connect = Button(this).apply {
            text = "Connect Shizuku Next"
            setOnClickListener { connectShizuku() }
        }
        captureStatus = TextView(this).apply {
            text = "جاهز — نموذج YOLO مدمج داخل التطبيق"
            textSize = 16f
            setPadding(0, 18, 0, 18)
        }
        val start = Button(this).apply {
            text = "Start"
            setOnClickListener {
                val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                capture.launch(manager.createScreenCaptureIntent())
            }
        }
        val stop = Button(this).apply {
            text = "Stop"
            setOnClickListener {
                startService(
                    Intent(this@MainActivity, CaptureService::class.java)
                        .setAction(CaptureService.ACTION_STOP)
                )
                captureStatus.text = "الالتقاط متوقف"
            }
        }

        layout.addView(title)
        layout.addView(shizukuStatus)
        layout.addView(connect)
        layout.addView(captureStatus)
        layout.addView(start)
        layout.addView(stop)
        setContentView(layout)

        refreshShizukuState()
    }

    private fun connectShizuku() {
        if (!Shizuku.pingBinder()) {
            shizukuStatus.text =
                "Shizuku Next غير متصل. شغّل الخدمة من تطبيق Shizuku Next ثم أعد المحاولة."
            return
        }
        if (Shizuku.isPreV11()) {
            shizukuStatus.text = "نسخة Shizuku غير مدعومة: خاص API 11 أو أحدث."
            return
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                shizukuStatus.text = "Shizuku Next: متصل ومصرّح به"
            } else {
                shizukuStatus.text = "كنطلب إذن Shizuku Next..."
                Shizuku.requestPermission(requestCode)
            }
        } catch (e: Exception) {
            shizukuStatus.text = "تعذر التحقق من Shizuku: ${e.javaClass.simpleName}"
        }
    }

    private fun refreshShizukuState() {
        try {
            if (!Shizuku.pingBinder()) {
                shizukuStatus.text = "Shizuku Next: غير متصل"
            } else if (Shizuku.isPreV11()) {
                shizukuStatus.text = "Shizuku Next: إصدار API قديم وغير مدعوم"
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                shizukuStatus.text = "Shizuku Next: متصل ومصرّح به"
            } else {
                shizukuStatus.text = "Shizuku Next: متصل — خاص الإذن"
            }
        } catch (_: Exception) {
            shizukuStatus.text = "Shizuku Next: جاري انتظار Binder"
        }
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }
}
