package com.example.floatassist

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        textSize = 15f
        setPadding(0, dp(8), 0, dp(8))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "FloatAssist"
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
        })

        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(12), 0, dp(12))
        }
        root.addView(status)

        root.addView(body(
            "Cara pakai:\n" +
                "1. Tekan \"Aktifkan layanan\", pilih FloatAssist, lalu nyalakan.\n" +
                "2. Tombol ✦ melayang akan muncul. Geser untuk memindahkan.\n" +
                "3. Ketuk ✦ untuk membuka menu: Screenshot, Gemini, Google, Sembunyikan.\n" +
                "4. Setelah screenshot, pilih Gemini atau Google untuk mengirim gambarnya.\n" +
                "5. Setelah disembunyikan, ketuk notifikasi (atau tombol di bawah) untuk memunculkannya lagi."
        ))

        root.addView(button("Aktifkan layanan") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("Tampilkan tombol melayang") {
            sendBroadcast(Intent(FloatService.ACTION_SHOW).setPackage(packageName))
        })
        root.addView(button("Buka info aplikasi (izin terbatas)") {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$packageName")
                )
            )
        })

        root.addView(body(
            "Jika tombol layanan berwarna abu-abu (Android 13+): buka info aplikasi → " +
                "menu ⋮ di kanan atas → \"Izinkan setelan terbatas\", lalu ulangi langkah 1."
        ))

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (serviceEnabled()) {
            "✔ Layanan aktif"
        } else {
            "✖ Layanan belum aktif"
        }
    }

    private fun serviceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains("$packageName/")
    }
}
