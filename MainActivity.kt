package com.example.luxmeter

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.pow

private val Bg = Color(0xFF10141B)
private val Panel = Color(0xFF1C2531)
private val Mint = Color(0xFF55D6A5)
private val Muted = Color(0xFF9AA8B8)

private data class Measurement(val lux: Int, val timestamp: Long)

class MainActivity : ComponentActivity() {
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LuxMeterScreen() }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    private fun loadHistory(): List<Measurement> {
        val raw = getSharedPreferences("lux_meter", Context.MODE_PRIVATE).getString("history", "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                Measurement(item.getInt("lux"), item.getLong("timestamp"))
            }.sortedByDescending { it.timestamp }
        } catch (_: Exception) { emptyList() }
    }

    private fun saveMeasurement(lux: Int): List<Measurement> {
        val current = loadHistory().toMutableList()
        val now = System.currentTimeMillis()
        current.add(0, Measurement(lux, now))
        val limited = current.take(500)
        val array = JSONArray()
        limited.forEach { item ->
            array.put(JSONObject().put("lux", item.lux).put("timestamp", item.timestamp))
        }
        getSharedPreferences("lux_meter", Context.MODE_PRIVATE).edit().putString("history", array.toString()).apply()
        return limited
    }

    private fun clearHistory() {
        getSharedPreferences("lux_meter", Context.MODE_PRIVATE).edit().remove("history").apply()
    }

    @Composable
    private fun LuxMeterScreen() {
        var hasPermission by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        }
        var brightness by remember { mutableFloatStateOf(0f) }
        var calibration by remember { mutableFloatStateOf(1f) }
        var cameraError by remember { mutableStateOf<String?>(null) }
        var selectedTab by remember { mutableIntStateOf(0) }
        var history by remember { mutableStateOf(loadHistory()) }
        var showWelcome by remember {
            mutableStateOf(!getSharedPreferences("lux_meter", Context.MODE_PRIVATE).getBoolean("welcome_seen_v12", false))
        }
        val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
        val estimatedLux = calibration * 1000f * (brightness / 255f).coerceIn(0f, 1f).pow(2.2f)

        val latestLux by rememberUpdatedState(estimatedLux)
        val latestBrightness by rememberUpdatedState(brightness)
        // Сохраняем показание раз в 10 секунд, пока экран измерителя открыт.
        LaunchedEffect(hasPermission, selectedTab) {
            while (hasPermission && selectedTab == 0) {
                delay(10_000)
                if (latestBrightness > 0f) history = saveMeasurement(latestLux.toInt())
            }
        }

        MaterialTheme(colorScheme = darkColorScheme(primary = Mint, background = Bg, surface = Panel)) {
            Surface(Modifier.fillMaxSize(), color = Bg) {
                Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Text("LUX METER", fontSize = 25.sp, color = Color.White, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("Измеритель освещённости", color = Muted, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(18.dp))
                    TabRow(selectedTabIndex = selectedTab, containerColor = Panel, contentColor = Mint) {
                        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Измеритель") })
                        Tab(selected = selectedTab == 1, onClick = { selectedTab = 1; history = loadHistory() }, text = { Text("История (${history.size})") })
                        Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Справка") })
                    }
                    Spacer(Modifier.height(16.dp))

                    if (selectedTab == 0) {
                        if (hasPermission) {
                            CameraPreview(onBrightness = { brightness = it }, onError = { cameraError = it })
                        } else {
                            Button(onClick = { permissionRequest.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Разрешить доступ к камере")
                            }
                        }
                        cameraError?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
                        Spacer(Modifier.height(18.dp))
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Текущая освещённость", color = Muted)
                                Spacer(Modifier.height(6.dp))
                                Text("${estimatedLux.toInt()}", color = Mint, fontSize = 58.sp)
                                Text("ЛЮКС (лк)", color = Color.White, fontSize = 15.sp)
                                Spacer(Modifier.height(10.dp))
                                Text(when {
                                    estimatedLux < 50 -> "Низкая освещённость"
                                    estimatedLux < 300 -> "Средняя освещённость"
                                    estimatedLux < 700 -> "Хорошая освещённость"
                                    else -> "Высокая освещённость"
                                }, color = Mint)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Яркость кадра", color = Color.White)
                            Text("${brightness.toInt()} / 255", color = Muted)
                        }
                        LinearProgressIndicator(progress = { (brightness / 255f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp), color = Mint, trackColor = Panel)
                        Spacer(Modifier.height(18.dp))
                        Text("Калибровка", color = Color.White)
                        Text("Коэффициент: ${"%.2f".format(Locale.US, calibration)}", color = Muted)
                        Slider(value = calibration, onValueChange = { calibration = it }, valueRange = 0.1f..10f)
                        Spacer(Modifier.weight(1f))
                        Text("Автосохранение каждые 10 секунд", color = Muted, fontSize = 11.sp)
                        Text("Оценка по изображению камеры; не является точным люксметром", color = Muted, fontSize = 10.sp)
                    } else if (selectedTab == 1) {
                        HistoryScreen(history = history, onClear = {
                            clearHistory()
                            history = emptyList()
                        })
                    } else {
                        HelpScreen()
                    }
                }
            }

        if (showWelcome) {
            AlertDialog(
                onDismissRequest = {
                    showWelcome = false
                    getSharedPreferences("lux_meter", Context.MODE_PRIVATE).edit().putBoolean("welcome_seen_v12", true).apply()
                },
                title = { Text("Добро пожаловать в Lux Meter") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Приложение оценивает освещённость по изображению с основной камеры телефона.")
                        Text("Значение в люксах ориентировочное: камера автоматически меняет экспозицию и обрабатывает изображение.")
                        Text("Коэффициент калибровки корректирует результат: 1,00 — без поправки; больше 1 — увеличить показания; меньше 1 — уменьшить.")
                        Text("Подробные пояснения доступны во вкладке «Справка».", color = Muted)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showWelcome = false
                        getSharedPreferences("lux_meter", Context.MODE_PRIVATE).edit().putBoolean("welcome_seen_v12", true).apply()
                    }) { Text("Понятно") }
                },
                containerColor = Panel,
                titleContentColor = Color.White,
                textContentColor = Color.White
            )
        }
        }
    }

    @Composable
    private fun HelpScreen() {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item {
                HelpCard("Что делает приложение", "Lux Meter анализирует яркость изображения с основной задней камеры и рассчитывает приблизительную освещённость в люксах (лк). Наведите камеру на освещаемую поверхность и дождитесь стабилизации показаний.")
            }
            item {
                HelpCard("Что такое люкс", "Люкс (лк) — единица освещённости. Она показывает, сколько светового потока приходится на единицу площади. Чем больше люкс, тем ярче освещена поверхность.")
            }
            item {
                HelpCard("Коэффициент калибровки", "Коэффициент — это поправочный множитель для расчётного значения. 1,00 оставляет результат без изменений. Например, 2,00 примерно удваивает показание, а 0,50 уменьшает его вдвое. Увеличивайте коэффициент, если приложение показывает меньше эталонного люксметра; уменьшайте, если показывает больше.")
            }
            item {
                HelpCard("Как настроить коэффициент", "1. Измерьте освещённость в тех же условиях эталонным люксметром.\n2. Посмотрите значение Lux Meter.\n3. Разделите значение эталонного прибора на значение приложения.\n4. Установите полученный коэффициент ползунком.\n\nПример: эталонный прибор показывает 400 лк, приложение — 200 лк. Коэффициент: 400 ÷ 200 = 2,00.")
            }
            item {
                HelpCard("История измерений", "Во вкладке «История» хранятся автоматические записи с датой и временем. Пока экран измерителя открыт, приложение сохраняет показание примерно каждые 10 секунд. Можно просматривать график и очищать список.")
            }
            item {
                HelpCard("Важно знать", "Камера смартфона не является профессиональным люксметром. На результат влияют модель телефона, автоэкспозиция, выдержка, ISO, баланс белого, угол камеры и защитное стекло. Значения ориентировочные и не подходят для поверки или ответственных измерений. Для более точной оценки нужна калибровка по отдельному люксметру.")
            }
        }
    }

    @Composable
    private fun HelpCard(title: String, body: String) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = Mint, fontSize = 16.sp)
                Text(body, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
    }

    @Composable
    private fun HistoryScreen(history: List<Measurement>, onClear: () -> Unit) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("История измерений", color = Color.White, fontSize = 18.sp)
                    Text("Записей: ${history.size}", color = Muted, fontSize = 12.sp)
                }
                TextButton(onClick = onClear, enabled = history.isNotEmpty()) { Text("Очистить", color = Color(0xFFFF8A80)) }
            }
            if (history.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Пока нет измерений. Открой вкладку «Измеритель» —\nзаписи будут сохраняться автоматически.", color = Muted, fontSize = 14.sp)
                }
            } else {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("График освещённости", color = Color.White)
                        Spacer(Modifier.height(12.dp))
                        LuxChart(history.take(30).reversed())
                        Text("Последние ${minOf(history.size, 30)} измерений", color = Muted, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                    items(history, key = { it.timestamp }) { item ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("${item.lux} лк", color = Mint, fontSize = 20.sp)
                                    Text(SimpleDateFormat("dd.MM.yyyy · HH:mm:ss", Locale.getDefault()).format(Date(item.timestamp)), color = Muted, fontSize = 12.sp)
                                }
                                Text("●", color = Mint)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LuxChart(points: List<Measurement>) {
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            if (points.size < 2) return@Canvas
            val maxLux = max(1, points.maxOf { it.lux }).toFloat()
            val path = Path()
            points.forEachIndexed { index, point ->
                val x = size.width * index / (points.size - 1).toFloat()
                val y = size.height - (point.lux / maxLux) * (size.height - 8f) - 4f
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = Mint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
        }
    }

    @Composable
    private fun CameraPreview(onBrightness: (Float) -> Unit, onError: (String) -> Unit) {
        val lifecycleOwner = LocalLifecycleOwner.current
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(190.dp),
            factory = { context ->
                val view = PreviewView(context)
                val providerFuture = ProcessCameraProvider.getInstance(context)
                providerFuture.addListener({
                    try {
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        analysis.setAnalyzer(cameraExecutor) { image ->
                            try {
                                val buffer = image.planes[0].buffer
                                var sum = 0L
                                var count = 0
                                while (buffer.hasRemaining()) { sum += (buffer.get().toInt() and 0xFF); count++ }
                                val average = if (count > 0) sum.toFloat() / count else 0f
                                ContextCompat.getMainExecutor(context).execute { onBrightness(average) }
                            } finally { image.close() }
                        }
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    } catch (e: Exception) {
                        ContextCompat.getMainExecutor(context).execute { onError("Не удалось запустить камеру: ${e.localizedMessage}") }
                    }
                }, ContextCompat.getMainExecutor(context))
                view
            }
        )
    }
}
