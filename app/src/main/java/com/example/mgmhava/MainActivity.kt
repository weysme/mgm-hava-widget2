package com.example.mgmhava

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var txtTitle: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        requestNotificationPermission()
        MgmScheduler.triggerImmediateUpdate(this)

        txtTitle = findViewById(R.id.txt_title)
        swipeRefresh = findViewById(R.id.swipe_refresh)
        webView = findViewById(R.id.web_view)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) { swipeRefresh.isRefreshing = false }
        }
        swipeRefresh.setOnRefreshListener { webView.reload() }

        findViewById<Button>(R.id.btn_gps).setOnClickListener { detectLocationByGps() }
        findViewById<Button>(R.id.btn_cities).setOnClickListener { showLocationsDialog() }
        findViewById<Button>(R.id.btn_settings).setOnClickListener { showSettingsDialog() }

        loadLocationPage(MgmStorage.getCurrentLocation(this))

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (webView.canGoBack()) webView.goBack() else finish() }
        })
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
        }
    }

    private fun loadLocationPage(loc: LocationEntry) {
        txtTitle.text = "MGM • ${loc.displayName()} (${MgmStorage.getRefreshMinutes(this)}dk)"
        val url = if (loc.ilce.isNotBlank() && !loc.ilce.equals("Merkez", true)) {
            "https://www.mgm.gov.tr/tahmin/il-ve-ilceler.aspx?il=${Uri.encode(loc.il)}&ilce=${Uri.encode(loc.ilce)}"
        } else "https://www.mgm.gov.tr/tahmin/il-ve-ilceler.aspx?il=${Uri.encode(loc.il)}"
        webView.loadUrl(url)
    }

    @Suppress("DEPRECATION")
    private fun detectLocationByGps() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 103)
            Toast.makeText(this, "Konum izni verdikten sonra tekrar 📍 butonuna dokunun.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Konum alınıyor...", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                if (loc != null) {
                    val addrs = Geocoder(this, Locale("tr", "TR")).getFromLocation(loc.latitude, loc.longitude, 1)
                    if (!addrs.isNullOrEmpty()) {
                        val il = (addrs[0].adminArea ?: "").replace(" Province", "").trim()
                        val ilce = (addrs[0].subAdminArea ?: addrs[0].locality ?: "Merkez").trim()
                        if (il.isNotEmpty()) {
                            runOnUiThread {
                                MgmStorage.addLocation(this, il, ilce)
                                val cur = MgmStorage.getCurrentLocation(this)
                                loadLocationPage(cur); MgmScheduler.triggerImmediateUpdate(this)
                                Toast.makeText(this, "Konum: ${cur.displayName()}", Toast.LENGTH_SHORT).show()
                            }
                            return@thread
                        }
                    }
                }
                runOnUiThread { Toast.makeText(this, "Konum alınamadı, GPS açık olduğundan emin olun.", Toast.LENGTH_SHORT).show() }
            } catch (_: Exception) {
                runOnUiThread { Toast.makeText(this, "Konum servisi yanıt vermedi.", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun showLocationsDialog() {
        val locs = MgmStorage.getLocations(this)
        val curIdx = MgmStorage.getCityIndex(this)
        val display = locs.mapIndexed { i, l -> if (i == curIdx) "✓ ${l.displayName()}" else l.displayName() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kayıtlı İl / İlçeler (${locs.size})")
            .setItems(display) { _, which ->
                MgmStorage.setCityIndex(this, which)
                val sel = MgmStorage.getCurrentLocation(this)
                loadLocationPage(sel); MgmScheduler.triggerImmediateUpdate(this)
            }
            .setPositiveButton("İl / İlçe Ekle") { _, _ -> showAddProvinceDialog() }
            .setNeutralButton("Sil") { _, _ ->
                if (locs.size <= 1) Toast.makeText(this, "En az 1 konum kalmalıdır.", Toast.LENGTH_SHORT).show()
                else AlertDialog.Builder(this).setTitle("Silinecek Konum").setItems(locs.map { it.displayName() }.toTypedArray()) { _, w ->
                    MgmStorage.removeLocationAt(this, w); loadLocationPage(MgmStorage.getCurrentLocation(this)); MgmScheduler.triggerImmediateUpdate(this)
                }.setNegativeButton("İptal", null).show()
            }
            .setNegativeButton("Kapat", null).show()
    }

    private fun showAddProvinceDialog() {
        val edt = EditText(this).apply { hint = "İl adı (Örn: Afyonkarahisar, Ankara)"; setPadding(48, 32, 48, 32) }
        AlertDialog.Builder(this).setTitle("İl Seç & İlçeleri Getir").setView(edt)
            .setPositiveButton("İlçeleri Listele") { _, _ ->
                val il = edt.text.toString().trim()
                if (il.isNotEmpty()) fetchDistrictsAndPick(il)
            }
            .setNeutralButton("Merkez Ekle") { _, _ ->
                val il = edt.text.toString().trim()
                if (il.isNotEmpty()) { MgmStorage.addLocation(this, il, "Merkez"); loadLocationPage(MgmStorage.getCurrentLocation(this)); MgmScheduler.triggerImmediateUpdate(this) }
            }
            .setNegativeButton("İptal", null).show()
    }

    private fun fetchDistrictsAndPick(il: String) {
        Toast.makeText(this, "$il ilçeleri alınıyor...", Toast.LENGTH_SHORT).show()
        thread {
            val districts = mutableListOf<String>()
            try {
                val conn = (URL("https://servis.mgm.gov.tr/web/merkezler/ilceler?il=${Uri.encode(il)}").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000
                    setRequestProperty("Origin", "https://www.mgm.gov.tr"); setRequestProperty("Referer", "https://www.mgm.gov.tr/"); setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                for (i in 0 until arr.length()) { val d = arr.getJSONObject(i).optString("ilce", "").trim(); if (d.isNotEmpty()) districts.add(d) }
            } catch (_: Exception) {}
            runOnUiThread {
                if (districts.isEmpty()) {
                    MgmStorage.addLocation(this, il, "Merkez"); loadLocationPage(MgmStorage.getCurrentLocation(this)); MgmScheduler.triggerImmediateUpdate(this)
                } else {
                    AlertDialog.Builder(this).setTitle("$il İlçeleri").setItems(districts.toTypedArray()) { _, w ->
                        MgmStorage.addLocation(this, il, districts[w]); loadLocationPage(MgmStorage.getCurrentLocation(this)); MgmScheduler.triggerImmediateUpdate(this)
                    }.setNegativeButton("İptal", null).show()
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val opacityLabels = arrayOf("%100 (Tam Opak)", "%75 (Yarı Şeffaf)", "%40 (Cam Efekti)", "%0 (Tam Şeffaf)")
        val opacityValues = intArrayOf(100, 75, 40, 0)
        val refreshLabels = arrayOf("5 dakika", "15 dakika", "30 dakika", "1 saat")
        val refreshValues = intArrayOf(5, 15, 30, 60)
        val fontLabels = arrayOf("Çok Küçük (%76)", "Küçük (%88)", "Normal (%100)", "Büyük (%112)", "Çok Büyük (%124)")
        val iconLabels = arrayOf("Küçük", "Normal", "Büyük")

        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 12) }
        val spinnerOp = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, opacityLabels)
            setSelection(opacityValues.indexOf(MgmStorage.getOpacityPercent(this@MainActivity)).coerceAtLeast(0))
        }
        val spinnerRef = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, refreshLabels)
            setSelection(refreshValues.indexOf(MgmStorage.getRefreshMinutes(this@MainActivity)).coerceAtLeast(0))
        }
        val spinnerFont = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, fontLabels)
            setSelection(MgmStorage.getFontScaleMode(this@MainActivity))
        }
        val spinnerIcon = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, iconLabels)
            setSelection(MgmStorage.getIconScaleMode(this@MainActivity))
        }
        val chkDynamic = CheckBox(this).apply { text = "Dinamik Hava & Gece/Gündüz Arka Planı"; isChecked = MgmStorage.isDynamicBgEnabled(this@MainActivity) }
        val chkStatus = CheckBox(this).apply { text = "Durum Çubuğunda Sabit Derece + Özet"; isChecked = MgmStorage.isStatusBarTempEnabled(this@MainActivity) }
        val chkWarn = CheckBox(this).apply { text = "MGM Sarı/Turuncu/Kırmızı Uyarı Bildirimi"; isChecked = MgmStorage.isWarnNotifEnabled(this@MainActivity) }
        val chkAlarm = CheckBox(this).apply { text = "Özel Hava Alarmı (0° altı / Yağış-Kar)"; isChecked = MgmStorage.isCustomAlarmEnabled(this@MainActivity) }
        val chkMorning = CheckBox(this).apply { text = "Sabah 07:30 Kıyafet & Günlük Özet"; isChecked = MgmStorage.isMorningSummaryEnabled(this@MainActivity) }

        layout.addView(TextView(this).apply { text = "Widget Arka Plan Opaklığı:" }); layout.addView(spinnerOp)
        layout.addView(TextView(this).apply { text = "Otomatik Yenileme Aralığı:"; setPadding(0, 12, 0, 0) }); layout.addView(spinnerRef)
        layout.addView(TextView(this).apply { text = "Widget Yazı Boyutu:"; setPadding(0, 12, 0, 0) }); layout.addView(spinnerFont)
        layout.addView(TextView(this).apply { text = "Widget İkon Boyutu:"; setPadding(0, 12, 0, 0) }); layout.addView(spinnerIcon)
        layout.addView(chkDynamic); layout.addView(chkStatus); layout.addView(chkWarn); layout.addView(chkAlarm); layout.addView(chkMorning)

        AlertDialog.Builder(this).setTitle("MGM Hava v1.9 Ayarları").setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Kaydet") { _, _ ->
                MgmStorage.setOpacityPercent(this, opacityValues[spinnerOp.selectedItemPosition])
                MgmStorage.setRefreshMinutes(this, refreshValues[spinnerRef.selectedItemPosition])
                MgmStorage.setFontScaleMode(this, spinnerFont.selectedItemPosition)
                MgmStorage.setIconScaleMode(this, spinnerIcon.selectedItemPosition)
                MgmStorage.setDynamicBgEnabled(this, chkDynamic.isChecked)
                MgmStorage.setStatusBarTempEnabled(this, chkStatus.isChecked)
                MgmStorage.setWarnNotifEnabled(this, chkWarn.isChecked)
                MgmStorage.setCustomAlarmEnabled(this, chkAlarm.isChecked)
                MgmStorage.setMorningSummaryEnabled(this, chkMorning.isChecked)
                loadLocationPage(MgmStorage.getCurrentLocation(this)); MgmScheduler.triggerImmediateUpdate(this)
                Toast.makeText(this, "Ayarlar kaydedildi, 11 widget güncelleniyor...", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("İptal", null).show()
    }
}
