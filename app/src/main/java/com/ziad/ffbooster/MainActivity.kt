package com.ziad.ffbooster

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var backend: GoBackend
    private var isConnected = false

    private lateinit var statusText: TextView
    private lateinit var pingText: TextView
    private lateinit var toggleBtn: Button
    private lateinit var configInput: EditText

    private val prefs by lazy { getSharedPreferences("ff_booster_prefs", MODE_PRIVATE) }

    private val tunnel = object : Tunnel {
        override fun getName(): String = "FreeFireBoost"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                isConnected = (newState == Tunnel.State.UP)
                if (isConnected) {
                    statusText.text = "الحالة: متصل ✅ (فري فاير معزولة عبر النفق)"
                    statusText.setTextColor(Color.parseColor("#4CAF50"))
                    toggleBtn.text = "إيقاف التسريع"
                    toggleBtn.setBackgroundColor(Color.parseColor("#C62828"))
                } else {
                    statusText.text = "الحالة: غير متصل ⭕"
                    statusText.setTextColor(Color.parseColor("#FFB300"))
                    toggleBtn.text = "تشغيل تسريع فري فاير 🚀"
                    toggleBtn.setBackgroundColor(Color.parseColor("#2E7D32"))
                }
            }
        }
    }

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                connectTunnel()
            } else {
                Toast.makeText(this, "يجب السماح بصلاحية VPN لتمرير اللعبة", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = GoBackend(applicationContext)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 130, 48, 60)
        }

        val title = TextView(this).apply {
            text = "🔥 FF Ping Booster"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            text = "الحالة: غير متصل ⭕"
            textSize = 16f
            setTextColor(Color.parseColor("#FFB300"))
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 12)
        }

        pingText = TextView(this).apply {
            text = "البنق نحو السيرفر: -- ms"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 6, 0, 32)
        }

        toggleBtn = Button(this).apply {
            text = "تشغيل تسريع فري فاير 🚀"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setPadding(24, 32, 24, 32)
            setOnClickListener {
                if (isConnected) disconnectTunnel() else startFlow()
            }
        }

        val pingBtn = Button(this).apply {
            text = "فحص بنق السيرفر 📡"
            textSize = 15f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#37474F"))
            setPadding(24, 24, 24, 24)
            setOnClickListener { checkServerPing() }
        }

        val cfgLabel = TextView(this).apply {
            text = "⚙️ الصق هنا إعدادات السيرفر (ملف WireGuard .conf):"
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(0, 36, 0, 12)
        }

        configInput = EditText(this).apply {
            hint = "[Interface]\nPrivateKey = ...\nAddress = ...\n\n[Peer]\nPublicKey = ...\nEndpoint = ..."
            setHintTextColor(Color.parseColor("#616161"))
            setTextColor(Color.parseColor("#E0E0E0"))
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            minLines = 8
            gravity = Gravity.TOP or Gravity.START
            setPadding(24, 24, 24, 24)
            setText(prefs.getString("wg_config", ""))
        }

        val btnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 24) }

        val inputParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        root.addView(title)
        root.addView(statusText)
        root.addView(pingText)
        root.addView(toggleBtn, btnParams)
        root.addView(pingBtn, btnParams)
        root.addView(cfgLabel, inputParams)
        root.addView(configInput, inputParams)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun startFlow() {
        val raw = configInput.text.toString().trim()
        if (!raw.contains("[Interface]") || !raw.contains("[Peer]")) {
            Toast.makeText(this, "الصق إعدادات السيرفر (.conf) أولاً!", Toast.LENGTH_LONG).show()
            return
        }
        prefs.edit().putString("wg_config", raw).apply()

        val intent = VpnService.prepare(this)
        if (intent != null) {
            vpnPermissionLauncher.launch(intent)
        } else {
            connectTunnel()
        }
    }

    private fun getInstalledFreeFirePackages(): List<String> {
        val targets = listOf("com.dts.freefireth", "com.dts.freefiremax")
        return targets.filter { pkg ->
            try {
                packageManager.getPackageInfo(pkg, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    private fun prepareFreeFireConfig(rawConfig: String, ffPackages: List<String>): String {
        val lines = rawConfig.lines().toMutableList()
        val hasMtu = lines.any { it.trim().startsWith("MTU", ignoreCase = true) }
        val filtered = lines.filterNot {
            val t = it.trim()
            t.startsWith("IncludedApplications", ignoreCase = true) ||
                t.startsWith("ExcludedApplications", ignoreCase = true)
        }.toMutableList()

        val idx = filtered.indexOfFirst { it.trim().equals("[Interface]", ignoreCase = true) }
        if (idx != -1) {
            filtered.add(idx + 1, "IncludedApplications = ${ffPackages.joinToString(", ")}")
            if (!hasMtu) {
                filtered.add(idx + 2, "MTU = 1384")
            }
        }
        return filtered.joinToString("\n")
    }

    private fun connectTunnel() {
        val detected = getInstalledFreeFirePackages()
        val attempts = if (detected.isNotEmpty()) {
            listOf(detected)
        } else {
            listOf(
                listOf("com.dts.freefireth", "com.dts.freefiremax"),
                listOf("com.dts.freefireth"),
                listOf("com.dts.freefiremax")
            )
        }

        val raw = configInput.text.toString().trim()
        thread {
            var lastError: Exception? = null
            for (pkgs in attempts) {
                try {
                    val finalConfig = prepareFreeFireConfig(raw, pkgs)
                    val cfg = Config.parse(finalConfig.byteInputStream())
                    backend.setState(tunnel, Tunnel.State.UP, cfg)
                    return@thread
                } catch (e: Exception) {
                    lastError = e
                }
            }
            runOnUiThread {
                Toast.makeText(this, "خطأ في الاتصال: ${lastError?.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun disconnectTunnel() {
        thread {
            try {
                backend.setState(tunnel, Tunnel.State.DOWN, null)
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "تعذر الإيقاف: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun extractEndpointHost(rawConfig: String): String? {
        val epLine = rawConfig.lines().firstOrNull {
            it.trim().startsWith("Endpoint", ignoreCase = true)
        } ?: return null
        val value = epLine.substringAfter("=").trim()
        return if (value.startsWith("[")) {
            value.substringAfter("[").substringBefore("]")
        } else {
            value.substringBeforeLast(":")
        }
    }

    private fun checkServerPing() {
        val host = extractEndpointHost(configInput.text.toString())
        if (host.isNullOrBlank()) {
            Toast.makeText(this, "الصق ملف السيرفر (Endpoint) أولاً", Toast.LENGTH_SHORT).show()
            return
        }
        pingText.text = "جاري فحص البنق نحو $host ..."
        thread {
            try {
                val process = ProcessBuilder("ping", "-c", "3", "-W", "2", host).start()
                val output = process.inputStream.bufferedReader().readText()
                val rttLine = output.lines().lastOrNull { it.contains("avg") || it.contains("rtt") }
                val summary = if (rttLine != null && rttLine.contains("=")) {
                    val avg = rttLine.substringAfter("=").trim().split("/").getOrNull(1)
                    if (avg != null) "متوسط البنق نحو السيرفر: $avg ms" else output.lines().takeLast(3).joinToString(" ")
                } else {
                    "لم يصل رد Ping (بعض السيرفرات تمنع ICMP لكن النفق يعمل)"
                }
                runOnUiThread { pingText.text = summary }
            } catch (e: Exception) {
                runOnUiThread { pingText.text = "تعذر قياس البنق: ${e.message}" }
            }
        }
    }
}
