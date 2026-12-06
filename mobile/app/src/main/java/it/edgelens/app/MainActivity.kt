package it.edgelens.app

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import it.edgelens.app.ui.theme.EdgeLensTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

private val client = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()

suspend fun sendPhoto(context: Context, baseUrl: String, uri: Uri): String =
    withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext "Impossibile leggere la foto"
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("image", "foto.jpg", bytes.toRequestBody(mime.toMediaType()))
            .addFormDataPart("meta", """{"mode":"auto"}""")
            .build()
        val request = Request.Builder()
            .url("${baseUrl.trim().trimEnd('/')}/v1/analyze")
            .header("X-Request-Id", UUID.randomUUID().toString().take(8))
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            "HTTP ${response.code}\n" + (response.body?.string() ?: "risposta vuota")
        }
    }

@Composable
fun TestScreen() {
    var result by remember { mutableStateOf("Scegli una foto") }
    var baseUrl by remember { mutableStateOf("http://192.168.1.59:8000") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        permissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) {
            result = "Nessuna foto scelta"
        } else {
            scope.launch {
                result = "Invio in corso..."
                result = try {
                    sendPhoto(context, baseUrl, uri)
                } catch (e: Exception) {
                    "Errore: ${e.message}"
                }
            }
        }
    }

    Column(Modifier.padding(16.dp)) {
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Indirizzo edge") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }) { Text("Scegli foto e invia") }
        Spacer(Modifier.height(12.dp))
        Text(result)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            EdgeLensTheme {
                TestScreen()
            }
        }
    }
}