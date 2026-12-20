package com.nextupkaraoke.tv

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class SetupActivity : AppCompatActivity() {

    private lateinit var qrImage: ImageView
    private lateinit var pairingAddressText: TextView
    private lateinit var savedUrlText: TextView
    private lateinit var btnEnterManual: Button
    private lateinit var btnResumeTv: Button
    private lateinit var btnRefreshNetwork: Button

    private var pairingServer: TvPairingServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_setup)
        enableImmersiveFullscreen()

        qrImage = findViewById(R.id.qr_image)
        pairingAddressText = findViewById(R.id.pairing_address_text)
        savedUrlText = findViewById(R.id.saved_url_text)
        btnEnterManual = findViewById(R.id.btn_enter_manual)
        btnResumeTv = findViewById(R.id.btn_resume_tv)
        btnRefreshNetwork = findViewById(R.id.btn_refresh_network)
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

        btnEnterManual.setOnClickListener { showManualUrlDialog() }
        btnResumeTv.setOnClickListener { openMainTvScreen() }
        btnRefreshNetwork.setOnClickListener { restartPairingServer() }

        btnEnterManual.requestFocus()
        startPairingServer()
    }

    private fun startPairingServer() {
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
        pairingAddressText.text = pairingUrl.substringBefore("?")
    }

    private fun restartPairingServer() {
        pairingServer?.stop()
        pairingServer = null
        startPairingServer()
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
        pairingServer?.stop()
        pairingServer = null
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
        pairingServer?.stop()
        pairingServer = null
        super.onDestroy()
    }
}
