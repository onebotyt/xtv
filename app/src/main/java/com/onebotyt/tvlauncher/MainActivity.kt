package com.onebotyt.tvlauncher

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val io = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("bridge_prefs", MODE_PRIVATE) }

    private lateinit var editBridgeUrl: EditText
    private lateinit var txtStatusBadge: TextView
    private lateinit var txtSubtitle: TextView
    private lateinit var txtVersion: TextView
    private lateinit var txtLog: TextView
    private lateinit var scrollLog: ScrollView
    private lateinit var btnTogglePoll: Button

    private var autoPoll = true
    private var lastCommandId = ""

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (autoPoll) {
                pollServerCommand()
            }
            mainHandler.postDelayed(this, 3000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        editBridgeUrl = findViewById(R.id.editBridgeUrl)
        txtStatusBadge = findViewById(R.id.txtStatusBadge)
        txtSubtitle = findViewById(R.id.txtSubtitle)
        txtVersion = findViewById(R.id.txtVersion)
        txtLog = findViewById(R.id.txtLog)
        scrollLog = findViewById(R.id.scrollLog)
        btnTogglePoll = findViewById(R.id.btnTogglePoll)

        val savedUrl = prefs.getString("bridge_url", BuildConfig.DEFAULT_BRIDGE_URL)
            ?: BuildConfig.DEFAULT_BRIDGE_URL
        editBridgeUrl.setText(savedUrl)
        txtVersion.text = "v${BuildConfig.VERSION_NAME}"
        txtSubtitle.text = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

        val btnPing: Button = findViewById(R.id.btnPing)
        val btnReport: Button = findViewById(R.id.btnReport)
        val btnUpdate: Button = findViewById(R.id.btnUpdate)

        btnPing.setOnClickListener {
            saveBridgeUrl()
            sendPing()
        }
        btnReport.setOnClickListener {
            saveBridgeUrl()
            sendDeviceReport()
        }
        btnTogglePoll.setOnClickListener {
            autoPoll = !autoPoll
            btnTogglePoll.text = if (autoPoll) "3. Auto-Sync: ON" else "3. Auto-Sync: OFF"
            log("Auto-Sync set to ${if (autoPoll) "ON" else "OFF"}")
        }
        btnUpdate.setOnClickListener {
            checkGitHubUpdate()
        }

        btnReport.requestFocus()
        log("Base Bridge started. Target PC: $savedUrl")
        log("GitHub OTA repo: ${BuildConfig.GITHUB_REPO}")

        mainHandler.postDelayed(pollRunnable, 1500L)
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(pollRunnable)
        io.shutdownNow()
    }

    private fun baseUrl(): String {
        return editBridgeUrl.text.toString().trim().trimEnd('/')
    }

    private fun saveBridgeUrl() {
        prefs.edit().putString("bridge_url", baseUrl()).apply()
    }

    private fun setBadge(label: String, ok: Boolean?) {
        mainHandler.post {
            txtStatusBadge.text = label
            val colorRes = when (ok) {
                true -> R.color.status_ok
                false -> R.color.status_err
                null -> R.color.text_secondary
            }
            txtStatusBadge.setTextColor(getColor(colorRes))
        }
    }

    private fun log(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        mainHandler.post {
            val prev = txtLog.text.toString()
            val lines = if (prev.isEmpty()) mutableListOf() else prev.split("\n").toMutableList()
            lines.add("[$ts] $message")
            while (lines.size > 100) lines.removeAt(0)
            txtLog.text = lines.joinToString("\n")
            scrollLog.post { scrollLog.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    private fun sendPing() {
        val url = "${baseUrl()}/ping"
        log("Pinging $url ...")
        io.execute {
            try {
                val res = httpGet(url, 4000)
                setBadge("CONNECTED", true)
                log("PC reply: $res")
            } catch (e: Exception) {
                setBadge("OFFLINE", false)
                log("Ping failed: ${e.message}")
            }
        }
    }

    private fun sendDeviceReport() {
        val url = "${baseUrl()}/report"
        log("Collecting device info & installed apps...")
        io.execute {
            try {
                val payload = buildDeviceReportJson()
                val res = httpPostJson(url, payload.toString(), 8000)
                setBadge("SYNCED", true)
                log("Report sent (${payload.getInt("app_count")} apps). PC: $res")
            } catch (e: Exception) {
                setBadge("ERROR", false)
                log("Report failed: ${e.message}")
            }
        }
    }

    private fun pollServerCommand() {
        val url = "${baseUrl()}/command?last_id=$lastCommandId"
        io.execute {
            try {
                val body = httpGet(url, 3000)
                setBadge("CONNECTED", true)
                val obj = JSONObject(body)
                val cmdId = obj.optString("id", "")
                val type = obj.optString("type", "")
                if (cmdId.isNotEmpty() && cmdId != lastCommandId && type.isNotEmpty()) {
                    lastCommandId = cmdId
                    handleRemoteCommand(type, obj.optString("value", ""))
                }
            } catch (_: Exception) {
                setBadge("OFFLINE", false)
            }
        }
    }

    private fun handleRemoteCommand(type: String, value: String) {
        log("CMD [$type]: $value")
        when (type) {
            "echo" -> {
                mainHandler.post { txtSubtitle.text = "PC: $value" }
            }
            "report" -> sendDeviceReport()
            "open_settings" -> mainHandler.post {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
            "open_app" -> mainHandler.post {
                val launch = packageManager.getLaunchIntentForPackage(value)
                    ?: packageManager.getLeanbackLaunchIntentForPackage(value)
                if (launch != null) {
                    startActivity(launch)
                } else {
                    log("App not launchable: $value")
                }
            }
            "check_update" -> checkGitHubUpdate()
            else -> log("Unknown command type: $type")
        }
    }

    private fun buildDeviceReportJson(): JSONObject {
        val dm = resources.displayMetrics
        val pm = packageManager
        val leanbackSet = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            0
        ).map { it.activityInfo.packageName }.toSet()

        val apps = JSONArray()
        val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        for (app in installed.sortedBy { pm.getApplicationLabel(it).toString().lowercase(Locale.US) }) {
            val pkg = app.packageName
            val launchable = pm.getLaunchIntentForPackage(pkg) != null ||
                pm.getLeanbackLaunchIntentForPackage(pkg) != null
            if (!launchable) continue
            apps.put(
                JSONObject()
                    .put("label", pm.getApplicationLabel(app).toString())
                    .put("package", pkg)
                    .put("tv_app", leanbackSet.contains(pkg))
            )
        }

        val adbEnabled = try {
            Settings.Global.getInt(contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        } catch (_: Exception) {
            false
        }

        return JSONObject()
            .put("version_name", BuildConfig.VERSION_NAME)
            .put("version_code", BuildConfig.VERSION_CODE)
            .put("manufacturer", Build.MANUFACTURER)
            .put("brand", Build.BRAND)
            .put("model", Build.MODEL)
            .put("device", Build.DEVICE)
            .put("hardware", Build.HARDWARE)
            .put("android_release", Build.VERSION.RELEASE)
            .put("sdk_int", Build.VERSION.SDK_INT)
            .put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("screen", "${dm.widthPixels}x${dm.heightPixels} @${dm.densityDpi}dpi")
            .put("adb_enabled", adbEnabled)
            .put("app_count", apps.length())
            .put("apps", apps)
    }

    private fun checkGitHubUpdate() {
        val repo = BuildConfig.GITHUB_REPO
        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        log("Checking GitHub release: $repo ...")
        io.execute {
            try {
                val res = httpGet(apiUrl, 8000)
                val obj = JSONObject(res)
                val tag = obj.optString("tag_name", "")
                val cleanTag = tag.removePrefix("v")
                val assets = obj.optJSONArray("assets") ?: JSONArray()
                var apkUrl = ""
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }
                if (cleanTag.isEmpty() || cleanTag == BuildConfig.VERSION_NAME) {
                    log("Up to date (current: ${BuildConfig.VERSION_NAME}, latest: $tag)")
                    return@execute
                }
                if (apkUrl.isEmpty()) {
                    log("New release $tag found, but no .apk asset attached.")
                    return@execute
                }
                log("Downloading update $tag ...")
                val apkFile = downloadApk(apkUrl, "update-$cleanTag.apk")
                log("Downloaded ${apkFile.length() / 1024} KB. Launching installer...")
                mainHandler.post { installApk(apkFile) }
            } catch (e: Exception) {
                log("Update check failed: ${e.message}")
            }
        }
    }

    private fun downloadApk(urlStr: String, fileName: String): File {
        val dir = File(cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, fileName)
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        conn.inputStream.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        }
        return outFile
    }

    private fun installApk(apkFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun httpGet(urlStr: String, timeoutMs: Int): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("Accept", "application/json")
        return readResponse(conn)
    }

    private fun httpPostJson(urlStr: String, jsonBody: String, timeoutMs: Int): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
        return readResponse(conn)
    }

    private fun readResponse(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException("HTTP $code: $text")
        }
        return text
    }
}
