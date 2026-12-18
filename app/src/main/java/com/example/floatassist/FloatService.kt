package com.example.floatassist

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class FloatService : AccessibilityService() {

    companion object {
        const val ACTION_SHOW = "com.example.floatassist.SHOW"
        private const val GEMINI_PKG = "com.google.android.apps.bard"
        private const val GOOGLE_PKG = "com.google.android.googlequicksearchbox"
        private const val GEMINI_WEB = "https://gemini.google.com"
        private const val GOOGLE_WEB = "https://www.google.com"
        private const val CHANNEL_ID = "floatassist"
        private const val NOTIF_ID = 1
        private const val BUBBLE_DP = 52
        private const val MENU_DP = 180
    }

    private lateinit var wm: WindowManager
    private lateinit var container: LinearLayout
    private lateinit var bubble: TextView
    private lateinit var menu: LinearLayout
    private lateinit var params: WindowManager.LayoutParams

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var initialized = false
    private var attached = false
    private var expanded = false
    private var savedX = 0
    private var savedY = 0
    private var lastShot: Uri? = null

    private val showReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            showBubble()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (initialized) return
        initialized = true

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()

        val filter = IntentFilter(ACTION_SHOW)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(showReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(showReceiver, filter)
        }

        buildViews()
        showBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (!initialized) return
        initialized = false
        try { unregisterReceiver(showReceiver) } catch (e: Exception) {}
        if (attached) {
            try { wm.removeView(container) } catch (e: Exception) {}
            attached = false
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun screenSize(): Pair<Int, Int> {
        val b = wm.currentWindowMetrics.bounds
        return b.width() to b.height()
    }

    private fun buildViews() {
        bubble = TextView(this).apply {
            text = "✦"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E61A73E8"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(BUBBLE_DP), dp(BUBBLE_DP))
            elevation = dp(4).toFloat()
        }

        menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                dp(MENU_DP), LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bubble)
            addView(menu)
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = dp(200)
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        bubble.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            var moved = false

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX; downY = e.rawY
                        startX = params.x; startY = params.y
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (expanded) return true
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                        if (moved) {
                            val (sw, sh) = screenSize()
                            val s = dp(BUBBLE_DP)
                            params.x = (startX + dx).toInt().coerceIn(0, sw - s)
                            params.y = (startY + dy).toInt().coerceIn(0, sh - s)
                            wm.updateViewLayout(container, params)
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            main.post { if (expanded) collapse() else expand() }
                        } else if (!expanded) {
                            val (sw, _) = screenSize()
                            val s = dp(BUBBLE_DP)
                            params.x = if (params.x + s / 2 < sw / 2) 0 else sw - s
                            wm.updateViewLayout(container, params)
                        }
                    }
                }
                return true
            }
        })
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Color.WHITE)
        setPadding(dp(8), dp(6), dp(8), 0)
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }

    private fun item(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, dp(16), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(Color.parseColor("#F2202124"))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
        ).apply { topMargin = dp(6) }
        setOnClickListener { main.post { onClick() } }
    }

    private fun buildMenu() {
        menu.removeAllViews()
        val shot = lastShot
        if (shot != null) {
            menu.addView(label("Kirim screenshot ke:"))
            menu.addView(item("✨  Gemini") {
                lastShot = null; collapse(); openTarget(GEMINI_PKG, GEMINI_WEB, shot)
            })
            menu.addView(item("🔍  Google") {
                lastShot = null; collapse(); openTarget(GOOGLE_PKG, GOOGLE_WEB, shot)
            })
            menu.addView(item("✖  Lewati") { lastShot = null; collapse() })
        } else {
            menu.addView(item("📸  Screenshot") { takeShot() })
            menu.addView(item("✨  Gemini") { collapse(); openTarget(GEMINI_PKG, GEMINI_WEB, null) })
            menu.addView(item("🔍  Google") { collapse(); openTarget(GOOGLE_PKG, GOOGLE_WEB, null) })
            menu.addView(item("🙈  Sembunyikan") { hideAll() })
        }
    }

    private fun expand() {
        if (!attached || expanded) return
        buildMenu()
        savedX = params.x
        savedY = params.y
        menu.visibility = View.VISIBLE
        expanded = true

        container.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val w = container.measuredWidth
        val h = container.measuredHeight
        val (sw, sh) = screenSize()
        val bs = dp(BUBBLE_DP)

        val onRight = savedX + bs / 2 > sw / 2
        val menuAbove = savedY + h > sh

        container.removeAllViews()
        if (menuAbove) {
            container.addView(menu); container.addView(bubble)
        } else {
            container.addView(bubble); container.addView(menu)
        }
        (bubble.layoutParams as LinearLayout.LayoutParams).gravity =
            if (onRight) Gravity.END else Gravity.START

        params.x = if (onRight) max(0, savedX + bs - w) else min(savedX, max(0, sw - w))
        params.y = if (menuAbove) max(0, savedY - (h - bs)) else savedY
        wm.updateViewLayout(container, params)
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        menu.visibility = View.GONE
        container.removeAllViews()
        container.addView(bubble)
        container.addView(menu)
        (bubble.layoutParams as LinearLayout.LayoutParams).gravity = Gravity.START
        params.x = savedX
        params.y = savedY
        if (attached) wm.updateViewLayout(container, params)
    }

    private fun showBubble() {
        if (!initialized) return
        if (!attached) {
            wm.addView(container, params)
            attached = true
        }
        container.visibility = View.VISIBLE
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    private fun hideAll() {
        collapse()
        if (attached) {
            wm.removeView(container)
            attached = false
        }
        postHiddenNotification()
    }

    private fun createChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "FloatAssist", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun postHiddenNotification() {
        val pi = PendingIntent.getBroadcast(
            this, 0,
            Intent(ACTION_SHOW).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("FloatAssist disembunyikan")
            .setContentText("Ketuk untuk menampilkan tombol lagi")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    private fun takeShot() {
        collapse()
        container.visibility = View.INVISIBLE
        main.postDelayed({
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val hw = result.hardwareBuffer
                    val soft = Bitmap.wrapHardwareBuffer(hw, result.colorSpace)
                        ?.copy(Bitmap.Config.ARGB_8888, false)
                    hw.close()
                    container.visibility = View.VISIBLE
                    if (soft == null) {
                        toast("Gagal membaca screenshot")
                        return
                    }
                    io.execute {
                        val uri = saveToGallery(soft)
                        main.post {
                            if (uri == null) {
                                toast("Gagal menyimpan screenshot")
                            } else {
                                lastShot = uri
                                toast("Screenshot tersimpan di Pictures/FloatAssist")
                                expand()
                            }
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    container.visibility = View.VISIBLE
                    toast("Screenshot gagal (kode $errorCode). Aplikasi ini mungkin memblokir screenshot.")
                }
            })
        }, 250)
    }

    private fun saveToGallery(bmp: Bitmap): Uri? {
        val name = "FloatAssist_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FloatAssist")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        return try {
            contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            null
        }
    }

    private fun openTarget(pkg: String, webUrl: String, shot: Uri?) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)

        if (shot != null) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, shot)
                clipData = ClipData.newRawUri("screenshot", shot)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launch != null) {
                try {
                    startActivity(Intent(send).setPackage(pkg))
                    return
                } catch (e: Exception) { }
            }
            try {
                startActivity(
                    Intent.createChooser(send, "Kirim screenshot ke")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return
            } catch (e: Exception) { }
        }

        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Tidak bisa membuka aplikasinya")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
