package it.edgelens.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import it.edgelens.app.ui.theme.Amber
import it.edgelens.app.ui.theme.Danger
import it.edgelens.app.ui.theme.Deep
import it.edgelens.app.ui.theme.EdgeLensTheme
import it.edgelens.app.ui.theme.Ink
import it.edgelens.app.ui.theme.Mist
import it.edgelens.app.ui.theme.Muted
import it.edgelens.app.ui.theme.Online
import it.edgelens.app.ui.theme.Paper
import android.annotation.SuppressLint
import android.location.Location
import android.util.Log
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

// ---------- Rete ----------
private val client = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()

data class EdgeResult(
    val requestId: String,
    val type: String,
    val confidence: Double,
    val title: String,
    val summary: String,
    val edgeMs: Long,
    val totalMs: Long,
    val uploadedKb: Int
)

class EdgeException(message: String) : Exception(message)

/** Dati che accompagnano la foto: da dove viene, quando e dove è stata scattata. */
data class PhotoMeta(
    val source: String,
    val capturedAt: String?,
    val lat: Double?,
    val lon: Double?,
    val accuracyM: Double?
) {
    fun toJson(): String = JSONObject().apply {
        put("mode", "auto")
        put("source", source)
        capturedAt?.let { put("captured_at", it) }
        if (lat != null && lon != null) {
            put("lat", lat)
            put("lon", lon)
            accuracyM?.let { put("accuracy_m", it) }
        }
    }.toString()
}

/** Posizione attuale. Restituisce null se manca il permesso o non arriva entro 4 secondi. */
@SuppressLint("MissingPermission")
suspend fun getLocation(context: Context): Location? {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
    if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
        return null
    }
    val fused = LocationServices.getFusedLocationProviderClient(context)
    val cts = CancellationTokenSource()
    return try {
        withTimeoutOrNull(4000.milliseconds) {
            suspendCancellableCoroutine<Location?> { cont ->
                cont.invokeOnCancellation { cts.cancel() }
                fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resume(null) }
            }
        }
    } catch (e: Exception) {
        Log.d("EdgeLens", "Posizione non disponibile: ${e.message}")
        null
    }
}

suspend fun analyzeImage(baseUrl: String, bytes: ByteArray, meta: PhotoMeta): EdgeResult =
    withContext(Dispatchers.IO) {
        try {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("image", "foto.jpg", bytes.toRequestBody("image/jpeg".toMediaType()))
                .addFormDataPart("meta", meta.toJson())
                .build()
            val request = Request.Builder()
                .url("${baseUrl.trim().trimEnd('/')}/v1/analyze")
                .header("X-Request-Id", UUID.randomUUID().toString().take(8))
                .post(body)
                .build()
            val start = System.nanoTime()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw EdgeException(
                        "L'edge ha risposto con errore ${response.code}. Controlla il terminale del server."
                    )
                }
                val totalMs = (System.nanoTime() - start) / 1_000_000
                val json = JSONObject(text)
                EdgeResult(
                    requestId = json.optString("request_id", "-"),
                    type = json.optString("type", "unknown"),
                    confidence = json.optDouble("type_confidence", 0.0),
                    title = json.optString("title", "Senza titolo"),
                    summary = json.optString("summary", ""),
                    edgeMs = json.optJSONObject("timing_ms")?.optLong("edge_total", 0L) ?: 0L,
                    totalMs = totalMs,
                    uploadedKb = (bytes.size / 1024).coerceAtLeast(1)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: EdgeException) {
            throw e
        } catch (e: UnknownHostException) {
            throw EdgeException("Indirizzo non trovato. Controlla l'indirizzo dell'edge e la connessione.")
        } catch (e: SocketTimeoutException) {
            throw EdgeException("L'edge non risponde. Controlla che server e tunnel siano accesi.")
        } catch (e: ConnectException) {
            throw EdgeException("Connessione rifiutata. Controlla che il server sia acceso e l'indirizzo giusto.")
        } catch (e: IllegalArgumentException) {
            throw EdgeException("Indirizzo non valido. Deve iniziare con https:// o http://")
        } catch (e: IOException) {
            if (e.message?.contains("Cleartext", ignoreCase = true) == true) {
                throw EdgeException("Android blocca http:// verso questo indirizzo. Usa un indirizzo https://")
            }
            throw EdgeException("Errore di rete: ${e.message}")
        } catch (e: Exception) {
            throw EdgeException("Risposta dell'edge non valida.")
        }
    }

suspend fun checkHealth(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
    try {
        val request = Request.Builder().url("${baseUrl.trim().trimEnd('/')}/health").build()
        client.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
            .newCall(request).execute().use { it.isSuccessful }
    } catch (e: Exception) {
        false
    }
}

// ---------- Immagini ----------
/** Ruota, ridimensiona (lato lungo 640 px) e comprime in JPEG qualità 80. */
fun bitmapToJpeg(src: Bitmap, rotation: Int, maxSide: Int = 640, quality: Int = 80): ByteArray {
    val scale = maxSide.toFloat() / maxOf(src.width, src.height)
    val matrix = Matrix().apply {
        if (scale < 1f) postScale(scale, scale)
        postRotate(rotation.toFloat())
    }
    val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    val stream = ByteArrayOutputStream()
    out.compress(Bitmap.CompressFormat.JPEG, quality, stream)
    return stream.toByteArray()
}

fun loadGalleryJpeg(context: Context, uri: Uri): ByteArray? = try {
    if (Build.VERSION.SDK_INT >= 28) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(2)
        }
        bitmapToJpeg(bitmap, 0)
    } else {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }
} catch (e: Exception) {
    null
}

fun typeLabel(type: String) = when (type) {
    "monument" -> "Monumento"
    "statue" -> "Statua"
    "food" -> "Cibo"
    "furniture" -> "Arredo"
    "other" -> "Altro"
    else -> "Non ancora classificato"
}

// ---------- Stato della schermata ----------
sealed interface Phase {
    object Camera : Phase
    class Sending(val preview: Bitmap) : Phase
    class Done(val preview: Bitmap, val result: EdgeResult, val meta: PhotoMeta) : Phase
    class Failed(val preview: Bitmap?, val message: String) : Phase
}

// ---------- Componenti ----------
@Composable
fun CameraView(modifier: Modifier, onImageCaptureReady: (ImageCapture?) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = context as LifecycleOwner
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            cameraProvider?.unbindAll()
            onImageCaptureReady(null)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                val provider = providerFuture.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture
                )
                onImageCaptureReady(capture)
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        }
    )
}

@Composable
fun ViewfinderFrame(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val len = 36.dp.toPx()
        val inset = 22.dp.toPx()
        val sw = 4.dp.toPx()
        val r = size.width - inset
        val b = size.height - inset
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(Amber, Offset(x, y), Offset(x + dx * len, y), sw, StrokeCap.Round)
            drawLine(Amber, Offset(x, y), Offset(x, y + dy * len), sw, StrokeCap.Round)
        }
        corner(inset, inset, 1f, 1f)
        corner(r, inset, -1f, 1f)
        corner(inset, b, 1f, -1f)
        corner(r, b, -1f, -1f)
    }
}

@Composable
fun ShutterButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(84.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = 5.dp.toPx()
            drawCircle(
                color = if (enabled) Amber else Mist,
                radius = size.minDimension / 2 - ring / 2,
                style = Stroke(ring)
            )
            drawCircle(
                color = if (enabled) Deep else Muted,
                radius = size.minDimension / 2 - ring - 6.dp.toPx()
            )
        }
    }
}

@Composable
fun EdgeStatusPill(online: Boolean?, onClick: () -> Unit) {
    val dot = when (online) {
        true -> Online
        false -> Danger
        null -> Muted
    }
    val label = when (online) {
        true -> "Edge online"
        false -> "Edge offline"
        null -> "Controllo…"
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White)
            .border(1.dp, Mist, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dot)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(label, fontSize = 12.sp, color = Ink.copy(alpha = 0.6f))
    }
}

@Composable
fun ResultPane(preview: Bitmap, r: EdgeResult, meta: PhotoMeta, modifier: Modifier, onNew: () -> Unit) {
    Column(modifier) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Image(
                bitmap = preview.asImageBitmap(),
                contentDescription = "Foto analizzata",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Spacer(Modifier.height(20.dp))
            Text(typeLabel(r.type), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Deep)
            Text(
                r.title,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                lineHeight = 34.sp
            )
            if (r.summary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(r.summary, fontSize = 16.sp, lineHeight = 24.sp, color = Ink.copy(alpha = 0.8f))
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Confidenza", fontSize = 14.sp)
                Text(
                    "${(r.confidence * 100).toInt()}%",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(Mist)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(r.confidence.toFloat().coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(Amber)
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White)
                    .padding(vertical = 16.dp)
            ) {
                Stat("${r.edgeMs} ms", "Edge", Modifier.weight(1f))
                Stat("${r.totalMs} ms", "Totale", Modifier.weight(1f))
                Stat("${r.uploadedKb} KB", "Inviati", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            val positionText = if (meta.lat != null && meta.lon != null) {
                val coords = String.format(Locale.US, "%.5f, %.5f", meta.lat, meta.lon)
                val precision = meta.accuracyM?.let { " (precisione ${it.toInt()} m)" } ?: ""
                "Posizione: $coords$precision"
            } else if (meta.source == "gallery") {
                "Posizione non inviata: la foto viene dalla galleria."
            } else {
                "Posizione non disponibile. Controlla permesso e GPS."
            }
            Text(positionText, fontSize = 14.sp, color = Ink.copy(alpha = 0.8f))
            Spacer(Modifier.height(8.dp))
            Text("Richiesta ${r.requestId}", fontSize = 12.sp, color = Ink.copy(alpha = 0.6f))
        }
        Button(
            onClick = onNew,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp)
        ) { Text("Nuova foto") }
    }
}

@Composable
fun ErrorPane(
    preview: Bitmap?,
    message: String,
    modifier: Modifier,
    onNew: () -> Unit,
    onNetwork: () -> Unit
) {
    Column(modifier) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = "Foto non inviata",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(24.dp))
                )
                Spacer(Modifier.height(20.dp))
            }
            Text(
                "Invio non riuscito",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                color = Danger
            )
            Spacer(Modifier.height(8.dp))
            Text(message, fontSize = 16.sp, lineHeight = 24.sp)
        }
        Button(
            onClick = onNew,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
        ) { Text("Nuova foto") }
        OutlinedButton(
            onClick = onNetwork,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        ) { Text("Cambia indirizzo dell'edge") }
    }
}

// ---------- Schermata principale ----------
@Composable
fun EdgeLensApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("edgelens", Context.MODE_PRIVATE) }

    var baseUrl by remember { mutableStateOf(prefs.getString("edge_url", "https://") ?: "https://") }
    var draft by remember { mutableStateOf("") }
    var showNetwork by remember { mutableStateOf(false) }
    var edgeOnline by remember { mutableStateOf<Boolean?>(null) }
    var phase by remember { mutableStateOf<Phase>(Phase.Camera) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    // Permessi
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCamera = granted }
    val localNetworkPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (!hasCamera) cameraPermission.launch(Manifest.permission.CAMERA)
        localNetworkPermission.launch("android.permission.ACCESS_LOCAL_NETWORK")
    }
    val startupPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
    }

    // Stato dell'edge
    LaunchedEffect(baseUrl, phase is Phase.Camera) {
        edgeOnline = null
        edgeOnline = checkHealth(baseUrl)
    }

    LaunchedEffect(Unit) {
        startupPermissions.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                "android.permission.ACCESS_LOCAL_NETWORK"
            )
        )
    }

    fun submit(bytes: ByteArray, source: String, capturedAt: String?, location: Deferred<Location?>?) {
        val preview = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        phase = Phase.Sending(preview)
        scope.launch {
            val loc = location?.await()
            val meta = PhotoMeta(
                source = source,
                capturedAt = capturedAt,
                lat = loc?.latitude,
                lon = loc?.longitude,
                accuracyM = loc?.accuracy?.toDouble()
            )
            phase = try {
                Phase.Done(preview, analyzeImage(baseUrl, bytes, meta), meta)
            } catch (e: EdgeException) {
                Phase.Failed(preview, e.message ?: "Errore sconosciuto.")
            }
        }
    }

    fun takePhoto() {
        val capture = imageCapture ?: return
        // Ora e posizione vengono rilevate nell'istante dello scatto
        val capturedAt = Instant.now().toString()
        val location = scope.async { getLocation(context) }
        capture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val rotation = image.imageInfo.rotationDegrees
                    val bitmap = image.toBitmap()
                    image.close()
                    scope.launch {
                        val bytes = withContext(Dispatchers.Default) { bitmapToJpeg(bitmap, rotation) }
                        submit(bytes, "camera", capturedAt, location)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    location.cancel()
                    phase = Phase.Failed(null, "Scatto non riuscito: ${exception.message}")
                }
            }
        )
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) { loadGalleryJpeg(context, uri) }
                if (bytes == null) {
                    phase = Phase.Failed(null, "Impossibile leggere la foto scelta. Prova con un'altra.")
                } else {
                    submit(bytes, "gallery", null, null)
                }
            }
        }
    }

    fun openNetwork() {
        draft = baseUrl
        showNetwork = true
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "EdgeLens",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp
            )
            EdgeStatusPill(edgeOnline) { openNetwork() }
        }

        when (val p = phase) {
            is Phase.Camera -> {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(Ink)
                ) {
                    if (hasCamera) {
                        CameraView(Modifier.fillMaxSize()) { imageCapture = it }
                        ViewfinderFrame(Modifier.fillMaxSize())
                    } else {
                        Column(
                            Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Per scattare serve il permesso della fotocamera.",
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { cameraPermission.launch(Manifest.permission.CAMERA) }) {
                                Text("Consenti fotocamera")
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(Modifier.width(104.dp)) {
                        OutlinedButton(onClick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }) { Text("Galleria") }
                    }
                    ShutterButton(enabled = hasCamera && imageCapture != null) { takePhoto() }
                    Spacer(Modifier.width(104.dp))
                }
            }

            is Phase.Sending -> {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = 20.dp)
                        .clip(RoundedCornerShape(28.dp))
                ) {
                    Image(
                        bitmap = p.preview.asImageBitmap(),
                        contentDescription = "Foto in analisi",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Ink.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Amber)
                            Spacer(Modifier.height(16.dp))
                            Text("Analisi in corso", color = Color.White, fontSize = 18.sp)
                        }
                    }
                }
            }

            is Phase.Done -> ResultPane(
                preview = p.preview,
                r = p.result,
                meta = p.meta,
                modifier = Modifier.weight(1f)
            ) { phase = Phase.Camera }

            is Phase.Failed -> ErrorPane(
                preview = p.preview,
                message = p.message,
                modifier = Modifier.weight(1f),
                onNew = { phase = Phase.Camera },
                onNetwork = { openNetwork() }
            )
        }
    }

    if (showNetwork) {
        AlertDialog(
            onDismissRequest = { showNetwork = false },
            title = { Text("Indirizzo dell'edge", fontFamily = FontFamily.Serif) },
            text = {
                Column {
                    Text(
                        "Incolla l'indirizzo del tunnel (https://…) oppure l'IP del PC, " +
                                "ad esempio http://192.168.1.59:8000",
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    baseUrl = draft.trim()
                    prefs.edit().putString("edge_url", baseUrl).apply()
                    showNetwork = false
                }) { Text("Salva") }
            },
            dismissButton = {
                TextButton(onClick = { showNetwork = false }) { Text("Annulla") }
            }
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            EdgeLensTheme {
                Surface(Modifier.fillMaxSize(), color = Paper, contentColor = Ink) {
                    EdgeLensApp()
                }
            }
        }
    }
}