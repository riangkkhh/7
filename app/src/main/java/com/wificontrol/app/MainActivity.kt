package com.wificontrol.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity() {

    private lateinit var wifi: WifiManager
    private lateinit var cm: ConnectivityManager
    private lateinit var adapter: NetworkAdapter

    private lateinit var powerButton: FrameLayout
    private lateinit var powerIcon: ImageView
    private lateinit var stateTitle: TextView
    private lateinit var stateSub: TextView
    private lateinit var cardConnected: View
    private lateinit var tvSsid: TextView
    private lateinit var tvSignal: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvBand: TextView
    private lateinit var tvIp: TextView
    private lateinit var hint: TextView
    private lateinit var btnRefresh: ImageButton

    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var hintAction: (() -> Unit)? = null
    private var askedPerms = false

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshAll(true)
        }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiManager.RSSI_CHANGED_ACTION -> refreshState()
                else -> {
                    refreshState()
                    updateList()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        powerButton = findViewById(R.id.powerButton)
        powerIcon = findViewById(R.id.powerIcon)
        stateTitle = findViewById(R.id.stateTitle)
        stateSub = findViewById(R.id.stateSub)
        cardConnected = findViewById(R.id.cardConnected)
        tvSsid = findViewById(R.id.tvSsid)
        tvSignal = findViewById(R.id.tvSignal)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvBand = findViewById(R.id.tvBand)
        tvIp = findViewById(R.id.tvIp)
        hint = findViewById(R.id.hint)
        btnRefresh = findViewById(R.id.btnRefresh)

        if (Build.VERSION.SDK_INT >= 29) {
            findViewById<View>(R.id.noteApi29).visibility = View.VISIBLE
        }

        adapter = NetworkAdapter { onNetworkClick(it) }
        findViewById<RecyclerView>(R.id.list).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            isNestedScrollingEnabled = false
        }

        powerButton.setOnClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            it.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).withEndAction {
                it.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }.start()
            toggleWifi()
        }
        findViewById<View>(R.id.btnPanel).setOnClickListener { openPanel() }
        btnRefresh.setOnClickListener {
            it.animate().rotationBy(360f).setDuration(500).start()
            refreshAll(true)
        }
        findViewById<View>(R.id.btnDisconnect).setOnClickListener { disconnect() }
        hint.setOnClickListener { hintAction?.invoke() }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            addAction(WifiManager.RSSI_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (!hasPerms() && !askedPerms) {
            askedPerms = true
            permLauncher.launch(neededPerms())
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAll(true)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) releaseConnection()
    }

    // ------------------------------------------------------------ הרשאות

    private fun neededPerms(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33)
            arrayOf(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                "android.permission.NEARBY_WIFI_DEVICES"
            )
        else arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)

    private fun hasPerms() = neededPerms().all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun locationOn(): Boolean {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return try {
            LocationManagerCompat.isLocationEnabled(lm)
        } catch (_: Exception) {
            true
        }
    }

    // ------------------------------------------------------------ מצב

    private fun refreshAll(scan: Boolean) {
        refreshState()
        updateList()
        if (scan && wifi.isWifiEnabled && hasPerms()) {
            try {
                @Suppress("DEPRECATION")
                wifi.startScan()
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun currentInfo(): WifiInfo? = try {
        wifi.connectionInfo
    } catch (_: Exception) {
        null
    }

    private fun cleanSsid(raw: String?): String? {
        if (raw == null) return null
        val s = raw.trim('"')
        return if (s.isEmpty() || s == "<unknown ssid>") null else s
    }

    private fun isConnected(info: WifiInfo?): Boolean =
        info != null && info.supplicantState == SupplicantState.COMPLETED

    private fun refreshState() {
        val enabled = wifi.isWifiEnabled
        val info = currentInfo()
        val connected = enabled && isConnected(info)
        val ssid = cleanSsid(info?.ssid)

        powerButton.setBackgroundResource(if (enabled) R.drawable.bg_power_on else R.drawable.bg_power_off)
        powerIcon.setColorFilter(if (enabled) Color.WHITE else Color.parseColor("#64748B"))
        stateTitle.text = if (enabled) "Wi‑Fi פועל" else "Wi‑Fi כבוי"
        stateSub.text = when {
            !enabled -> "לחץ על הכפתור להפעלה"
            connected -> "מחובר ל‑" + (ssid ?: "רשת אלחוטית")
            else -> "לא מחובר לרשת"
        }

        if (connected && info != null) {
            cardConnected.visibility = View.VISIBLE
            tvSsid.text = ssid ?: "רשת מחוברת"
            val pct = percentOf(info.rssi)
            tvSignal.text = "$pct%"
            tvSpeed.text = if (info.linkSpeed > 0) "${info.linkSpeed} Mbps" else "—"
            val band = bandOf(info.frequency)
            tvBand.text = if (band.isEmpty()) "—" else band
            tvIp.text = ipOf(info.ipAddress)
        } else {
            cardConnected.visibility = View.GONE
        }
    }

    // ------------------------------------------------------------ רשימת רשתות

    private fun percentOf(rssi: Int) = ((rssi.coerceIn(-100, -50) + 100) * 2).coerceIn(0, 100)

    private fun barsOf(pct: Int) = when {
        pct >= 75 -> 4
        pct >= 50 -> 3
        pct >= 25 -> 2
        else -> 1
    }

    private fun bandOf(freq: Int) = when {
        freq in 2400..2500 -> "2.4GHz"
        freq in 4900..5924 -> "5GHz"
        freq >= 5925 -> "6GHz"
        else -> ""
    }

    private fun ipOf(ip: Int): String =
        if (ip == 0) "—"
        else "${ip and 0xff}.${ip shr 8 and 0xff}.${ip shr 16 and 0xff}.${ip shr 24 and 0xff}"

    private fun securityOf(caps: String): String = when {
        caps.contains("SAE") -> if (caps.contains("PSK")) "WPA2/WPA3" else "WPA3"
        caps.contains("WPA2") || caps.contains("RSN") -> "WPA2"
        caps.contains("WPA") -> "WPA"
        caps.contains("WEP") -> "WEP"
        else -> "פתוחה"
    }

    @Suppress("DEPRECATION")
    private fun buildNetworks(): List<WifiNet> {
        val results: List<ScanResult> = try {
            wifi.scanResults ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
        val current = if (isConnected(currentInfo())) cleanSsid(currentInfo()?.ssid) else null
        return results
            .filter { !it.SSID.isNullOrEmpty() }
            .groupBy { it.SSID }
            .map { (name, list) ->
                val best = list.maxByOrNull { it.level }!!
                val caps = best.capabilities ?: ""
                val sec = securityOf(caps)
                val pct = percentOf(best.level)
                WifiNet(
                    ssid = name,
                    level = best.level,
                    percent = pct,
                    bars = barsOf(pct),
                    secure = sec != "פתוחה",
                    sae = caps.contains("SAE") && !caps.contains("PSK"),
                    wep = sec == "WEP",
                    security = sec,
                    band = bandOf(best.frequency),
                    connected = name == current
                )
            }
            .sortedWith(compareByDescending<WifiNet> { it.connected }.thenByDescending { it.level })
    }

    private fun showHint(text: String?, action: (() -> Unit)? = null) {
        if (text == null) {
            hint.visibility = View.GONE
            hintAction = null
        } else {
            hint.text = text
            hint.visibility = View.VISIBLE
            hintAction = action
        }
    }

    private fun updateList() {
        if (!wifi.isWifiEnabled) {
            adapter.submit(emptyList())
            showHint("ה‑Wi‑Fi כבוי.\nהפעל אותו כדי לראות רשתות זמינות.")
            return
        }
        if (!hasPerms()) {
            adapter.submit(emptyList())
            showHint("כדי לסרוק רשתות נדרשת הרשאה.\nלחץ כאן כדי לאשר.") {
                permLauncher.launch(neededPerms())
            }
            return
        }
        val nets = buildNetworks()
        adapter.submit(nets)
        when {
            nets.isNotEmpty() -> showHint(null)
            !locationOn() -> showHint("כדי להציג רשתות, אנדרואיד דורש שהמיקום יהיה דלוק.\nלחץ כאן לפתיחת ההגדרות.") {
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            else -> showHint("לא נמצאו רשתות.\nלחץ על כפתור הרענון כדי לסרוק שוב.")
        }
    }

    // ------------------------------------------------------------ הפעלה / כיבוי

    private fun toggleWifi() {
        if (Build.VERSION.SDK_INT >= 29) {
            // מאנדרואיד 10 אפליקציות לא יכולות להדליק/לכבות ישירות – פותחים חלון מערכת קצר
            openPanel()
            return
        }
        @Suppress("DEPRECATION")
        val ok = try {
            wifi.setWifiEnabled(!wifi.isWifiEnabled)
        } catch (_: Exception) {
            false
        }
        if (!ok) toast("לא הצלחתי לשנות את מצב ה‑Wi‑Fi")
        refreshState()
    }

    private fun openPanel() {
        val action = when {
            Build.VERSION.SDK_INT >= 30 -> Settings.Panel.ACTION_WIFI
            Build.VERSION.SDK_INT >= 29 -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            else -> Settings.ACTION_WIFI_SETTINGS
        }
        try {
            startActivity(Intent(action))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            } catch (_: Exception) {
                toast("לא ניתן לפתוח את הגדרות ה‑Wi‑Fi")
            }
        }
    }

    // ------------------------------------------------------------ חיבור / ניתוק

    private fun onNetworkClick(n: WifiNet) {
        if (!wifi.isWifiEnabled) {
            toast("הפעל קודם את ה‑Wi‑Fi")
            return
        }
        if (n.connected) {
            MaterialAlertDialogBuilder(this)
                .setTitle(n.ssid)
                .setMessage("אתה מחובר לרשת הזו. לנתק?")
                .setPositiveButton("התנתק") { _, _ -> disconnect() }
                .setNegativeButton("ביטול", null)
                .show()
            return
        }
        if (n.secure) askPassword(n) else connect(n, null)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun askPassword(n: WifiNet) {
        val input = EditText(this).apply {
            hint = "סיסמה"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val show = CheckBox(this).apply {
            text = "הצג סיסמה"
            setOnCheckedChangeListener { _, checked ->
                val sel = input.selectionEnd
                input.inputType = InputType.TYPE_CLASS_TEXT or
                    if (checked) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    else InputType.TYPE_TEXT_VARIATION_PASSWORD
                input.setSelection(sel.coerceAtLeast(0))
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(show)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(n.ssid)
            .setMessage("הכנס את סיסמת הרשת")
            .setView(box)
            .setPositiveButton("התחבר") { _, _ ->
                val pw = input.text.toString()
                if (!n.wep && pw.length < 8) toast("הסיסמה קצרה מדי (לפחות 8 תווים)")
                else connect(n, pw)
            }
            .setNegativeButton("ביטול", null)
            .show()
    }

    private fun connect(n: WifiNet, pass: String?) {
        if (Build.VERSION.SDK_INT >= 29) connectModern(n, pass) else connectLegacy(n, pass)
    }

    @RequiresApi(29)
    private fun connectModern(n: WifiNet, pass: String?) {
        if (n.wep) {
            toast("רשתות WEP לא נתמכות באנדרואיד 10 ומעלה")
            return
        }
        val builder = WifiNetworkSpecifier.Builder().setSsid(n.ssid)
        if (pass != null) {
            if (n.sae) builder.setWpa3Passphrase(pass) else builder.setWpa2Passphrase(pass)
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(builder.build())
            .build()

        releaseConnection()
        toast("מתחבר ל‑${n.ssid}…")
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
                runOnUiThread {
                    toast("מחובר ל‑${n.ssid}")
                    refreshAll(false)
                }
            }

            override fun onUnavailable() {
                runOnUiThread { toast("ההתחברות נכשלה או בוטלה") }
            }

            override fun onLost(network: Network) {
                cm.bindProcessToNetwork(null)
                runOnUiThread { refreshAll(false) }
            }
        }
        netCallback = cb
        try {
            cm.requestNetwork(request, cb, 30_000)
        } catch (e: Exception) {
            netCallback = null
            toast("שגיאה בהתחברות")
        }
    }

    @Suppress("DEPRECATION")
    private fun connectLegacy(n: WifiNet, pass: String?) {
        try {
            val quoted = "\"${n.ssid}\""
            var id = wifi.configuredNetworks?.firstOrNull { it.SSID == quoted }?.networkId ?: -1
            if (id == -1 || pass != null) {
                val conf = WifiConfiguration().apply {
                    SSID = quoted
                    if (!n.secure || pass == null) {
                        allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    } else if (n.wep) {
                        allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                        wepKeys[0] = "\"$pass\""
                        wepTxKeyIndex = 0
                    } else {
                        preSharedKey = "\"$pass\""
                    }
                }
                id = wifi.addNetwork(conf)
            }
            if (id == -1) {
                toast("לא ניתן להוסיף את הרשת")
                return
            }
            wifi.disconnect()
            wifi.enableNetwork(id, true)
            wifi.reconnect()
            toast("מתחבר ל‑${n.ssid}…")
        } catch (_: Exception) {
            toast("שגיאה בהתחברות")
        }
    }

    private fun releaseConnection(): Boolean {
        val cb = netCallback ?: return false
        try {
            cm.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
        netCallback = null
        if (Build.VERSION.SDK_INT >= 23) cm.bindProcessToNetwork(null)
        return true
    }

    private fun disconnect() {
        if (releaseConnection()) {
            toast("נותקת מהרשת")
            refreshAll(false)
            return
        }
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION")
            wifi.disconnect()
            toast("נותקת מהרשת")
            refreshAll(false)
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle("ניתוק מהרשת")
                .setMessage("אנדרואיד 10 ומעלה לא מאפשר לאפליקציה לנתק רשת שחוברה דרך המערכת.\nאפשר לנתק בקלות מחלון הרשתות של המערכת.")
                .setPositiveButton("פתח חלון רשתות") { _, _ -> openPanel() }
                .setNegativeButton("ביטול", null)
                .show()
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
