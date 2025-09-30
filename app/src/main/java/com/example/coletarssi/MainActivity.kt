package com.example.coletarssi

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var wifiManager: WifiManager
    private lateinit var listView: ListView
    private lateinit var toggleScanButton: Button
    private lateinit var adapter: ArrayAdapter<String>
    private val scanResultsList = mutableListOf<String>()

    private lateinit var positionEditText: EditText
    private lateinit var filePathTextView: TextView
    private val csvFileName = "wifi_rssi_data.csv"
    private lateinit var csvFile: File

    // Handler para controle do scan automático
    private val scanHandler = Handler(Looper.getMainLooper())
    private var isScanning = false
    private val scanIntervalMillis = 30000L // Intervalo seguro de 30 segundos

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val fineLocationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
            if (fineLocationGranted) {
                Toast.makeText(this, "Permissão concedida. Você já pode iniciar a coleta.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Permissão de localização é necessária para escanear redes Wi-Fi.", Toast.LENGTH_LONG).show()
            }
        }

    private val wifiScanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val success = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
            if (success) {
                scanSuccess()
            } else {
                scanFailure()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        toggleScanButton = findViewById(R.id.scanButton) // O ID no XML continua o mesmo
        listView = findViewById(R.id.wifiListView)
        positionEditText = findViewById(R.id.positionEditText)
        filePathTextView = findViewById(R.id.filePathTextView)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, scanResultsList)
        listView.adapter = adapter

        wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

        setupCsvFile()

        val intentFilter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        registerReceiver(wifiScanReceiver, intentFilter)

        toggleScanButton.setOnClickListener {
            if (isScanning) {
                stopAutoScan()
            } else {
                checkPermissionsAndStartAutoScan()
            }
        }

        // Solicita permissões logo no início
        checkPermissionsAtStartup()
    }

    private fun checkPermissionsAtStartup() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ))
        }
    }


    private fun setupCsvFile() {
        val csvDir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        if (csvDir != null) {
            if (!csvDir.exists()) {
                csvDir.mkdirs()
            }
            csvFile = File(csvDir, csvFileName)
            filePathTextView.text = "Dados serão salvos em: ${csvFile.absolutePath}"
            if (!csvFile.exists()) {
                try {
                    FileWriter(csvFile, true).use { writer ->
                        writer.append("\"Position\",\"Timestamp\",\"SSID\",\"BSSID\",\"RSSI (dBm)\"\n")
                        writer.flush()
                    }
                } catch (e: IOException) {
                    e.printStackTrace()
                    Toast.makeText(this, "Erro ao criar o cabeçalho do arquivo CSV.", Toast.LENGTH_LONG).show()
                }
            }
        } else {
            filePathTextView.text = "Não foi possível acessar o diretório de armazenamento."
            Toast.makeText(this, "Erro ao acessar o armazenamento externo.", Toast.LENGTH_LONG).show()
        }
    }

    private fun checkPermissionsAndStartAutoScan() {
        val position = positionEditText.text.toString().trim()
        if (position.isEmpty()) {
            Toast.makeText(this, "Por favor, insira a posição antes de iniciar a coleta.", Toast.LENGTH_LONG).show()
            return
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Permissão de localização não concedida.", Toast.LENGTH_LONG).show()
            // Tenta solicitar novamente
            checkPermissionsAtStartup()
        } else {
            startAutoScan()
        }
    }

    private val autoScanRunnable = object : Runnable {
        override fun run() {
            if (!wifiManager.startScan()) {
                scanFailure()
            }
            // Agenda o próximo scan
            scanHandler.postDelayed(this, scanIntervalMillis)
        }
    }

    private fun startAutoScan() {
        isScanning = true
        toggleScanButton.text = "Parar Coleta"
        positionEditText.isEnabled = false // Trava o campo de posição durante a coleta
        Toast.makeText(this, "Iniciando coleta automática...", Toast.LENGTH_SHORT).show()

        // Inicia o scan imediatamente e depois repete no intervalo definido
        scanHandler.post(autoScanRunnable)
    }

    private fun stopAutoScan() {
        isScanning = false
        scanHandler.removeCallbacks(autoScanRunnable)
        toggleScanButton.text = "Iniciar Coleta"
        positionEditText.isEnabled = true
        Toast.makeText(this, "Coleta automática parada.", Toast.LENGTH_SHORT).show()
    }

    private fun scanSuccess() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Permissão de localização perdida. Não foi possível obter resultados.", Toast.LENGTH_LONG).show()
            stopAutoScan() // Para a coleta se a permissão for perdida
            return
        }
        val results: List<ScanResult> = wifiManager.scanResults
        scanResultsList.clear()

        if (results.isEmpty()) {
            Toast.makeText(this, "Nenhuma rede encontrada nesta varredura.", Toast.LENGTH_SHORT).show()
        } else {
            val formattedResults = results.map { "SSID: ${it.SSID}\nBSSID: ${it.BSSID}\nRSSI: ${it.level} dBm" }
            scanResultsList.addAll(formattedResults)
            Toast.makeText(this, "${results.size} redes encontradas. Salvando dados...", Toast.LENGTH_SHORT).show()

            val position = positionEditText.text.toString().trim()
            saveDataToCsv(position, results)
        }
        adapter.notifyDataSetChanged()
    }

    private fun saveDataToCsv(position: String, results: List<ScanResult>) {
        try {
            FileWriter(csvFile, true).use { writer ->
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                for (result in results) {
                    val ssid = "\"${result.SSID.replace("\"", "\"\"")}\""
                    val bssid = result.BSSID
                    val rssi = result.level
                    writer.append("\"$position\",\"$timestamp\",$ssid,\"$bssid\",\"$rssi\"\n")
                }
                writer.flush()
            }
            // Feedback mais discreto para não poluir a tela durante a coleta automática
            // Toast.makeText(this, "Dados salvos em ${csvFile.name}", Toast.LENGTH_SHORT).show()

        } catch (e: IOException) {
            e.printStackTrace()
            Toast.makeText(this, "Erro ao salvar o arquivo CSV: ${e.message}", Toast.LENGTH_LONG).show()
            filePathTextView.text = "Erro ao salvar: ${e.message}"
            stopAutoScan() // Para a coleta se houver um erro de escrita
        }
    }

    private fun scanFailure() {
        Toast.makeText(this, "Falha ao escanear Wi-Fi. O sistema pode estar limitando os scans. Próxima tentativa em 30s.", Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(wifiScanReceiver)
        // Garante que o handler pare de executar se a activity for destruída
        if (isScanning) {
            stopAutoScan()
        }
    }
}