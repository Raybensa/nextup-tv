package com.nextupkaraoke.tv

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.Executors

class SetupActivity : AppCompatActivity() {

    private lateinit var pairingCodeText: TextView
    private lateinit var pairingStatusText: TextView
    private lateinit var qrPanel: LinearLayout
    private lateinit var qrImage: ImageView
    private lateinit var pairingAddressText: TextView
    private lateinit var savedUrlText: TextView
    private lateinit var btnNewCode: Button
    private lateinit var btnToggleQr: Button
    private lateinit var btnEnterManual: Button
    private lateinit var btnResumeTv: Button

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val pollIntervalMs = 2_500L

    private var pairingServer: TvPairingServer? = null
    private var activeCode: TvCloudPairing.PairingCode? = null
    private var isDestroyedFlag = false
    private var isQrVisible = false

    private val pollRunnable: Runnable = object : Runnable {
        override fun run() {
            val codeObj = activeCode ?: return
            if (isDestroyedFlag || isFinishing) return

            ioExecutor.execute {
                val result = TvCloudPairing.pollCode(codeObj.code, codeObj.pollSecret)
                mainHandler.post {
                    if (isDestroyedFlag || isFinishing || activeCode?.code != codeObj.code) return@post
                    when (result) {
                        is TvCloudPairing.PollResult.Ready -> {
                            TvPrefs.saveTvUrl(this@SetupActivity, result.url)
                            Toast.makeText(this@SetupActivity, R.string.url_saved_toast, Toast.LENGTH_SHORT).show()
                            openMainTvScreen()
                        }
                        TvCloudPairing.PollResult.Expired -> {
                            requestNewCloudCode()
                        }
                        TvCloudPairing.PollResult.Pending -> {
                            mainHandler.postDelayed(this@SetupActivity.pollRunnable, pollIntervalMs)
                        }
                        TvCloudPairing.PollResult.Error -> {
                            pairingStatusText.text = getString(R.string.cloud_code_retrying)
                            mainHandler.postDelayed(this@SetupActivity.pollRunnable, pollIntervalMs * 2)
                        }
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_setup)
        enableImmersiveFullscreen()

        pairingCodeText = findViewById(R.id.pairing_code_text)
        pairingStatusText = findViewById(R.id.pairing_status_text)
        qrPanel = findViewById(R.id.qr_panel)
        qrImage = findViewById(R.id.qr_image)
        pairingAddressText = findViewById(R.id.pairing_address_text)
        savedUrlText = findViewById(R.id.saved_url_text)
        btnNewCode = findViewById(R.id.btn_new_code)
        btnToggleQr = findViewById(R.id.btn_toggle_qr)
        btnEnterManual = findViewById(R.id.btn_enter_manual)
        btnResumeTv = findViewById(R.id.btn_resume_tv)
        findViewById<TextView>(R.id.setup_version_text).text = TvPrefs.getAppVersionLabel(this)

        val savedUrl = TvPrefs.getTvUrl(this)
        if (savedUrl != null) {
            savedUrlText.text = getString(R.string.current_url_format, savedUrl)
            savedUrlText.visibility = View.VISIBLE
            btnResumeTv.visibility = View.VISIBLE
        } else {
            savedUrlText.visibility = View.GONE
            btnResumeTv.visibility = View.GONE
        }

        btnNewCode.setOnClickListener { requestNewCloudCode() }
        btnToggleQr.setOnClickListener { toggleLocalQrFallback() }
        btnEnterManual.setOnClickListener { showManualUrlDialog() }
        btnResumeTv.setOnClickListener { openMainTvScreen() }

        btnNewCode.requestFocus()
        requestNewCloudCode()
    }

    private fun requestNewCloudCode() {
        mainHandler.removeCallbacks(pollRunnable)
        activeCode = null
        pairingCodeText.text = "···  ···"
        pairingStatusText.text = getString(R.string.cloud_code_loading)

        ioExecutor.execute {
            val fresh = TvCloudPairing.requestCode()
            mainHandler.post {
                if (isDestroyedFlag || isFinishing) return@post
                if (fresh == null) {
                    pairingCodeText.text = "— — —"
                    pairingStatusText.text = getString(R.string.cloud_code_offline)
                    return@post
                }
                activeCode = fresh
                pairingCodeText.text = TvCloudPairing.formatCode(fresh.code)
                pairingStatusText.text = getString(R.string.cloud_code_waiting)
                mainHandler.postDelayed(pollRunnable, pollIntervalMs)
            }
        }
    }

    private fun toggleLocalQrFallback() {
        isQrVisible = !isQrVisible
        if (isQrVisible) {
            qrPanel.visibility = View.VISIBLE
            btnToggleQr.text = getString(R.string.btn_hide_qr)
            startPairingServer()
        } else {
            qrPanel.visibility = View.GONE
            btnToggleQr.text = getString(R.string.btn_use_qr)
            stopPairingServer()
        }
    }

    private fun startPairingServer() {
        if (pairingServer != null) return
        val server = TvPairingServer(
            currentSavedUrl = { TvPrefs.getTvUrl(this) },
            onUrlSubmitted = { validUrl ->
                runOnUiThread {
                    TvPrefs.saveTvUrl(this, validUrl)
                    Toast.makeText(this, R.string.url_saved_toast, Toast.LENGTH_SHORT).show()
                    openMainTvScreen()
                }
            }
        )
        pairingServer = server

        val pairingUrl = server.start()
        if (pairingUrl == null) {
            qrImage.setImageDrawable(null)
            pairingAddressText.text = getString(R.string.no_wifi_message)
            return
        }

        val bitmap = QrGenerator.createBitmap(pairingUrl, sizePx = 560)
        if (bitmap != null) {
            qrImage.setImageBitmap(bitmap)
        }
        // Show the full short URL including ?t=<token> so PC browsers can open it directly too
        pairingAddressText.text = pairingUrl
    }

    private fun stopPairingServer() {
        pairingServer?.stop()
        pairingServer = null
    }

    private fun showManualUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://nextupkaraoke.com/queue?host=...&venue=...&mode=tv"
            setText(TvPrefs.getTvUrl(this@SetupActivity).orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(false)
            maxLines = 4
            setPadding(40, 32, 40, 32)
        }

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.manual_dialog_title)
            .setMessage(R.string.manual_dialog_message)
            .setView(input)
            .setPositiveButton(R.string.save_and_open) { _, _ ->
                val normalized = TvPrefs.normalizeAndValidateUrl(input.text.toString())
                if (normalized == null) {
                    Toast.makeText(this, R.string.invalid_url_toast, Toast.LENGTH_LONG).show()
                } else {
                    TvPrefs.saveTvUrl(this, normalized)
                    openMainTvScreen()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openMainTvScreen() {
        mainHandler.removeCallbacks(pollRunnable)
        stopPairingServer()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onDestroy() {
        isDestroyedFlag = true
        mainHandler.removeCallbacksAndMessages(null)
        stopPairingServer()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
