package com.example.mts.ui.scan

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mts.R
import com.example.mts.data.PantryBulk
import com.example.mts.data.PantryInput
import com.example.mts.data.ScannedIngredient
import com.example.mts.ui.common.BackBar
import com.example.mts.ui.common.BaseVm
import com.example.mts.ui.common.CollectMessages
import com.example.mts.ui.common.LoadingState
import com.example.mts.ui.common.MatchPill
import com.example.mts.ui.common.Pill
import com.example.mts.ui.common.SoftCard
import com.example.mts.ui.common.prepareImage
import com.example.mts.ui.theme.Honey
import com.example.mts.ui.theme.HoneySoft
import com.example.mts.ui.theme.Leaf
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

data class ReviewItem(
    val name: String,
    val confidence: Double?,
    val quantity: Double?,
    val unit: String?,
    /** Varieties it might be instead, offered as one-tap corrections (see the backend's VARIANT_GROUPS). */
    val alternatives: List<String> = emptyList(),
    /** The user has looked at it: typed a name or picked a variety. */
    val checked: Boolean = false,
) {
    /** The scan was unsure and the user has not looked yet. */
    val needsCheck: Boolean get() = !checked && confidence != null && confidence < UNSURE_BELOW
}

/** Below this confidence a scanned item is flagged for a second look. */
const val UNSURE_BELOW = 0.7

private fun ScannedIngredient.toReview() = ReviewItem(name_id ?: name, confidence, quantity, unit, alternatives)

sealed interface ScanStage {
    data object Capture : ScanStage
    data object Analyzing : ScanStage
    data class Review(val notice: String?) : ScanStage
    data object Saving : ScanStage
    data object Saved : ScanStage
}

class ScanVm(app: Application) : BaseVm(app) {
    val stage = MutableStateFlow<ScanStage>(ScanStage.Capture)
    val items = MutableStateFlow<List<ReviewItem>>(emptyList())

    fun analyze(uri: Uri, unreadable: String) = act {
        stage.value = ScanStage.Analyzing
        try {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { prepareImage(getApplication(), uri) }.getOrNull()
            }
            if (bytes == null) {
                messages.emit(unreadable)
                stage.value = ScanStage.Capture
                return@act
            }
            val part = MultipartBody.Part.createFormData(
                "image",
                "scan.jpg",
                bytes.toRequestBody("image/jpeg".toMediaType()),
            )
            val result = api.scan(part)
            items.value = result.ingredients.map { it.toReview() }
            stage.value = ScanStage.Review(result.message)
        } catch (e: Throwable) {
            // Recognition failed, so the review step doubles as manual entry.
            stage.value = ScanStage.Review(null)
            throw e
        }
    }

    fun manualEntry() {
        stage.value = ScanStage.Review(null)
    }

    fun rename(index: Int, name: String) {
        items.value = items.value.toMutableList().also { it[index] = it[index].copy(name = name, checked = true) }
    }

    fun remove(index: Int) {
        items.value = items.value.toMutableList().also { it.removeAt(index) }
    }

    fun add(name: String) {
        items.value = items.value + ReviewItem(name.trim(), null, null, null)
    }

    fun save() = act {
        val names = items.value.filter { it.name.isNotBlank() }
        stage.value = ScanStage.Saving
        try {
            api.addPantryItems(PantryBulk(names.map { PantryInput(name = it.name.trim(), quantity = it.quantity) }))
            stage.value = ScanStage.Saved
        } catch (e: Throwable) {
            stage.value = ScanStage.Review(null)
            throw e
        }
    }

    fun restart() {
        items.value = emptyList()
        stage.value = ScanStage.Capture
    }
}

@Composable
fun ScanScreen(onBack: () -> Unit, onDone: () -> Unit, onFindRecipes: (List<String>) -> Unit, vm: ScanVm = viewModel()) {
    CollectMessages(vm)
    val stage by vm.stage.collectAsState()
    val items by vm.items.collectAsState()
    val unreadable = stringResource(R.string.scan_unreadable)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { BackBar(stringResource(R.string.scan_ingredients), onBack) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            when (val current = stage) {
                ScanStage.Capture -> CaptureStep(
                    onImage = { vm.analyze(it, unreadable) },
                    onManual = vm::manualEntry,
                )
                ScanStage.Analyzing -> LoadingState(label = stringResource(R.string.scan_analyzing))
                ScanStage.Saving -> LoadingState(label = stringResource(R.string.saving))
                is ScanStage.Review -> ReviewStep(
                    notice = current.notice,
                    items = items,
                    onRename = vm::rename,
                    onRemove = vm::remove,
                    onAdd = vm::add,
                    onRestart = vm::restart,
                    onSave = vm::save,
                )
                ScanStage.Saved -> SavedStep(
                    onFindRecipes = { onFindRecipes(items.map { it.name }) },
                    onScanAgain = vm::restart,
                    onDone = onDone,
                )
            }
        }
    }
}

@Composable
private fun CaptureStep(onImage: (Uri) -> Unit, onManual: () -> Unit) {
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onImage(uri)
    }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }

    LaunchedEffect(Unit) { if (!hasCamera) requestCamera.launch(Manifest.permission.CAMERA) }

    Column(
        Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(MaterialTheme.shapes.large)
                .background(Color(0xFF1C1B18)),
            contentAlignment = Alignment.Center,
        ) {
            if (hasCamera) {
                CameraPreview(capture)
            } else {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.camera_permission),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { requestCamera.launch(Manifest.permission.CAMERA) }) {
                        Text(stringResource(R.string.allow_camera))
                    }
                }
            }
        }
        Text(
            stringResource(R.string.scan_tip),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            IconButton(onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Filled.PhotoLibrary, stringResource(R.string.from_gallery), tint = Leaf)
            }
            Box(
                Modifier
                    .size(72.dp)
                    .border(4.dp, Leaf, CircleShape)
                    .padding(7.dp)
                    .background(if (hasCamera) Leaf else MaterialTheme.colorScheme.outline, CircleShape)
                    .clickable(enabled = hasCamera) { takePhoto(context, capture, onImage) },
            )
            IconButton(onClick = onManual) {
                Icon(Icons.Filled.Edit, stringResource(R.string.manual), tint = Leaf)
            }
        }
    }
}

private fun takePhoto(context: Context, capture: ImageCapture, onImage: (Uri) -> Unit) {
    val file = File.createTempFile("scan", ".jpg", context.cacheDir)
    val options = ImageCapture.OutputFileOptions.Builder(file).build()
    capture.takePicture(
        options,
        ContextCompat.getMainExecutor(context),
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) = onImage(Uri.fromFile(file))
            override fun onError(exception: ImageCaptureException) {
                file.delete()
            }
        },
    )
}

@Composable
private fun CameraPreview(capture: ImageCapture) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }

    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                provider.unbindAll()
                runCatching {
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
        onDispose { runCatching { future.get().unbindAll() } }
    }
    AndroidView({ previewView }, Modifier.fillMaxSize())
}

@Composable
internal fun ReviewStep(
    notice: String?,
    items: List<ReviewItem>,
    onRename: (index: Int, name: String) -> Unit,
    onRemove: (index: Int) -> Unit,
    onAdd: (name: String) -> Unit,
    onRestart: () -> Unit,
    onSave: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(stringResource(R.string.review_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    notice ?: stringResource(R.string.review_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(items) { index, item ->
                SoftCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                item.name,
                                { onRename(index, it) },
                                Modifier.weight(1f).testTag("scan-name-$index"),
                                singleLine = true,
                            )
                            Spacer(Modifier.width(8.dp))
                            if (item.needsCheck) {
                                Pill(stringResource(R.string.scan_check_again), HoneySoft, Honey, icon = Icons.Filled.WarningAmber)
                            } else {
                                item.confidence?.let { MatchPill((it * 100).roundToInt()) }
                            }
                            IconButton(onClick = { onRemove(index) }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.remove))
                            }
                        }
                        // Look-alikes, e.g. a chicken egg might be a duck, salted or quail egg.
                        if (item.alternatives.size > 1) {
                            Text(
                                stringResource(R.string.scan_which_kind),
                                Modifier.padding(top = 8.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item.alternatives.forEach { kind ->
                                    FilterChip(
                                        selected = kind.equals(item.name.trim(), ignoreCase = true),
                                        onClick = { onRename(index, kind) },
                                        label = { Text(kind) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.add_missing_ingredient)) },
                    trailingIcon = {
                        IconButton(
                            enabled = newName.isNotBlank(),
                            onClick = {
                                onAdd(newName)
                                newName = ""
                            },
                        ) { Icon(Icons.Filled.Add, stringResource(R.string.add)) }
                    },
                )
            }
        }
        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onRestart, Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.scan_again)) }
            Button(
                onSave,
                Modifier.weight(1f).height(52.dp),
                enabled = items.any { it.name.isNotBlank() },
            ) { Text(stringResource(R.string.save_to_pantry)) }
        }
    }
}

@Composable
private fun SavedStep(onFindRecipes: () -> Unit, onScanAgain: () -> Unit, onDone: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.saved_title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.saved_body),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onFindRecipes, Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.find_recipes)) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onScanAgain, Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.scan_again)) }
        TextButton(onDone) { Text(stringResource(R.string.done)) }
    }
}
