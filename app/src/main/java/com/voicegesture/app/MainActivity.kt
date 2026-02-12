package com.voicegesture.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial

class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_RECORD_AUDIO = 1
    }

    private lateinit var tvServiceStatus: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvRecognizedText: TextView
    private lateinit var tvExecutedCommand: TextView
    private lateinit var btnToggle: Button
    private lateinit var btnAccessibilitySettings: Button
    private lateinit var switchFloatingButton: SwitchMaterial

    private var isActive = false

    /** 音声認識結果の受信 */
    private val voiceResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val text = intent?.getStringExtra("text") ?: ""
            val commandDisplay = intent?.getStringExtra("commandDisplay") ?: ""
            tvRecognizedText.text = text
            tvExecutedCommand.text = commandDisplay
        }
    }

    /** 音声認識状態の受信 */
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val listening = intent?.getBooleanExtra("listening", false) ?: false
            tvStatus.text = if (listening) getString(R.string.status_listening) else getString(R.string.status_idle)
        }
    }

    /** フローティングボタンからのトグル通知 */
    private val listeningToggledReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val listening = intent?.getBooleanExtra("listening", false) ?: false
            isActive = listening
            updateUIForListeningState(listening)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvServiceStatus = findViewById(R.id.tvServiceStatus)
        tvStatus = findViewById(R.id.tvStatus)
        tvRecognizedText = findViewById(R.id.tvRecognizedText)
        tvExecutedCommand = findViewById(R.id.tvExecutedCommand)
        btnToggle = findViewById(R.id.btnToggle)
        btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings)
        switchFloatingButton = findViewById(R.id.switchFloatingButton)

        btnToggle.setOnClickListener { toggleListening() }
        btnAccessibilitySettings.setOnClickListener { openAccessibilitySettings() }
        switchFloatingButton.setOnCheckedChangeListener { _, isChecked ->
            toggleFloatingButton(isChecked)
        }
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updateFloatingButtonSwitch()
        registerReceivers()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(voiceResultReceiver)
        unregisterReceiver(statusReceiver)
        unregisterReceiver(listeningToggledReceiver)
    }

    private fun registerReceivers() {
        val voiceFilter = IntentFilter("com.voicegesture.app.VOICE_RESULT")
        val statusFilter = IntentFilter("com.voicegesture.app.STATUS_CHANGED")
        val toggledFilter = IntentFilter("com.voicegesture.app.LISTENING_TOGGLED")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(voiceResultReceiver, voiceFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(statusReceiver, statusFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(listeningToggledReceiver, toggledFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(voiceResultReceiver, voiceFilter)
            registerReceiver(statusReceiver, statusFilter)
            registerReceiver(listeningToggledReceiver, toggledFilter)
        }
    }

    private fun toggleListening() {
        if (!isAccessibilityServiceEnabled()) {
            Toast.makeText(this, "先にユーザー補助サービスを有効にしてください", Toast.LENGTH_SHORT).show()
            return
        }

        if (!isActive) {
            // マイク権限チェック
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO)
                return
            }
            startListening()
        } else {
            stopListening()
        }
    }

    private fun startListening() {
        GestureService.instance?.startListening()
        isActive = true
        updateUIForListeningState(true)
    }

    private fun stopListening() {
        GestureService.instance?.stopListening()
        isActive = false
        updateUIForListeningState(false)
    }

    private fun updateUIForListeningState(listening: Boolean) {
        btnToggle.text = getString(if (listening) R.string.btn_stop else R.string.btn_start)
        tvStatus.text = getString(if (listening) R.string.status_listening else R.string.status_idle)
        tvStatus.setTextColor(ContextCompat.getColor(this,
            if (listening) R.color.status_active else R.color.status_inactive))
        if (!listening) {
            tvRecognizedText.text = ""
            tvExecutedCommand.text = ""
        }
    }

    private fun toggleFloatingButton(show: Boolean) {
        if (!isAccessibilityServiceEnabled()) {
            Toast.makeText(this, "先にユーザー補助サービスを有効にしてください", Toast.LENGTH_SHORT).show()
            switchFloatingButton.isChecked = false
            return
        }
        if (show) {
            GestureService.instance?.showFloatingButton()
        } else {
            GestureService.instance?.hideFloatingButton()
        }
    }

    private fun updateFloatingButtonSwitch() {
        switchFloatingButton.isChecked = GestureService.instance?.isFloatingButtonShowing == true
    }

    private fun updateServiceStatus() {
        val enabled = isAccessibilityServiceEnabled()
        tvServiceStatus.text = if (enabled) "ユーザー補助サービス: 有効" else getString(R.string.status_service_disabled)
        tvServiceStatus.setTextColor(ContextCompat.getColor(this,
            if (enabled) R.color.status_active else R.color.status_inactive))
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val serviceName = "$packageName/${GestureService::class.java.canonicalName}"
        val enabledServices = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return enabledServices.contains(serviceName)
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_RECORD_AUDIO && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            Toast.makeText(this, "マイク権限が必要です", Toast.LENGTH_SHORT).show()
        }
    }
}
