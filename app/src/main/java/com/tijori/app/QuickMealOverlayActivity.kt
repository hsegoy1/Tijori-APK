@file:OptIn(ExperimentalMaterial3Api::class)

package com.tijori.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.tijori.app.data.*
import com.tijori.app.ui.TabularNumStyle
import com.tijori.app.ui.TijoriColors
import com.tijori.app.ui.TijoriTheme
import com.tijori.app.ui.rememberThumbnailBitmap
import kotlinx.coroutines.launch
import java.io.File

class QuickMealOverlayActivity : ComponentActivity() {
    private lateinit var repo: TijoriRepository
    private var pendingPhotoFile: File? = null
    private var capturedPhotoPath by mutableStateOf<String?>(null)

    private val requestCameraPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(this, "Camera permission denied", Toast.LENGTH_SHORT).show()
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingPhotoFile
        pendingPhotoFile = null
        if (success && file != null && file.exists() && file.length() > 0) {
            capturedPhotoPath = file.absolutePath
        } else {
            file?.delete()
        }
    }

    private val pickGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            copyUriToMeals(uri)?.let { path -> capturedPhotoPath = path }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        repo = TijoriRepository.get(this)

        setContent {
            TijoriTheme {
                FloatingMealSnapCard(
                    repo = repo,
                    photoPath = capturedPhotoPath,
                    onClearPhoto = { capturedPhotoPath = null },
                    onCameraClick = { startCamera() },
                    onGalleryClick = {
                        pickGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onSaved = { msg ->
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    private fun startCamera() {
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (ok) launchCamera() else requestCameraPerm.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        try {
            val dir = File(filesDir, "meals").apply { mkdirs() }
            val file = File(dir, "meal_${System.currentTimeMillis()}.jpg")
            pendingPhotoFile = file
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(this, "Camera error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyUriToMeals(uri: Uri): String? {
        return try {
            val dir = File(filesDir, "meals").apply { mkdirs() }
            val outFile = File(dir, "meal_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (outFile.exists() && outFile.length() > 0) outFile.absolutePath else null
        } catch (ignored: Exception) { null }
    }
}

@Composable
private fun FloatingMealSnapCard(
    repo: TijoriRepository,
    photoPath: String?,
    onClearPhoto: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onSaved: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var hintTxt by remember { mutableStateOf("") }
    var ateOutside by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var analysis by remember { mutableStateOf<MealPhotoAnalysis?>(null) }
    val deductions = remember { mutableStateListOf<PantryDeductionProposal>() }

    fun runAnalysis() {
        if (photoPath.isNullOrBlank() && hintTxt.isBlank()) return
        scope.launch {
            analyzing = true
            errorMsg = null
            val res = repo.analyzeMealPlateNow(photoPath, hintTxt.trim(), ateOutside)
            analyzing = false
            res.onSuccess { a ->
                analysis = a
                deductions.clear()
                deductions.addAll(a.deductions)
            }
            res.onFailure { e -> errorMsg = e.message ?: "Offline — AI needs internet" }
        }
    }

    LaunchedEffect(photoPath) {
        if (!photoPath.isNullOrBlank()) runAnalysis()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(horizontal = 14.dp, vertical = 18.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = TijoriColors.Surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, TijoriColors.KitchenBorder.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Snap Plate & Track", fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text("Calories · Protein · Auto-deduct pantry", fontSize = 11.5.sp, color = TijoriColors.KitchenAccent)
                    }
                    Surface(onClick = onDismiss, shape = RoundedCornerShape(999.dp), color = TijoriColors.SurfaceAlt) {
                        Box(modifier = Modifier.padding(8.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Photo capture buttons
                if (photoPath.isNullOrBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            onClick = onCameraClick,
                            shape = RoundedCornerShape(18.dp),
                            color = TijoriColors.KitchenSoft,
                            modifier = Modifier
                                .weight(1f)
                                .border(1.5.dp, TijoriColors.KitchenBorder, RoundedCornerShape(18.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(26.dp))
                                Text("Snap plate", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            }
                        }
                        Surface(
                            onClick = onGalleryClick,
                            shape = RoundedCornerShape(18.dp),
                            color = TijoriColors.SurfaceAlt,
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, TijoriColors.Hairline, RoundedCornerShape(18.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = TijoriColors.Text, modifier = Modifier.size(26.dp))
                                Text("From gallery", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            }
                        }
                    }
                } else {
                    val bmp = rememberThumbnailBitmap(photoPath)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "Meal photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(16.dp))
                            )
                        }
                        Surface(
                            onClick = { onClearPhoto(); analysis = null; deductions.clear() },
                            shape = RoundedCornerShape(999.dp),
                            color = TijoriColors.Bg.copy(alpha = 0.8f),
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextBright, modifier = Modifier.padding(6.dp).size(16.dp))
                        }
                    }
                }

                // Ate outside switch (keeps pantry untouched for office lunch / khaja)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(TijoriColors.Bg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ate outside (canteen / restaurant)", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                        Text("Tracks calories & protein without deducting home pantry", fontSize = 11.sp, color = TijoriColors.TextDim)
                    }
                    Switch(checked = ateOutside, onCheckedChange = { ateOutside = it })
                }

                // Text hint / manual describe
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hintTxt,
                        onValueChange = { hintTxt = it },
                        placeholder = { Text("Or type meal: 'chana aalu + 2 eggs'", color = TijoriColors.TextDim, fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { runAnalysis() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = TijoriColors.SurfaceAlt,
                            unfocusedContainerColor = TijoriColors.SurfaceAlt,
                            focusedBorderColor = TijoriColors.KitchenBorder,
                            unfocusedBorderColor = TijoriColors.Hairline,
                            focusedTextColor = TijoriColors.TextBright,
                            unfocusedTextColor = TijoriColors.Text
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { runAnalysis() },
                        enabled = !analyzing && (!photoPath.isNullOrBlank() || hintTxt.isNotBlank()),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                        modifier = Modifier.height(52.dp)
                    ) {
                        if (analyzing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = TijoriColors.Bg)
                        else Text("Scan", fontWeight = FontWeight.Bold)
                    }
                }

                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, fontSize = 12.sp, color = TijoriColors.Due)
                    if (!photoPath.isNullOrBlank()) {
                        Button(
                            onClick = {
                                repo.enqueueOfflineMealSnap(photoPath, hintTxt.trim(), ateOutside)
                                onSaved("Saved to offline queue — logs automatically when online")
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save for Later (Offline Queue)", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                    val usuals = remember { repo.kitchen.value.usualMeals.take(4) }
                    if (usuals.isNotEmpty()) {
                        Text("Or log a Usual now:", fontSize = 11.sp, color = TijoriColors.TextDim)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            usuals.take(2).forEach { u ->
                                OutlinedButton(
                                    onClick = {
                                        repo.quickLogUsualMeal(u)
                                        onSaved("Logged ${u.label} (${u.kcal} kcal)")
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(36.dp)
                                ) {
                                    Text(u.label, fontSize = 11.sp, color = TijoriColors.TextBright, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                analysis?.let { a ->
                    Surface(shape = RoundedCornerShape(18.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(a.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright, modifier = Modifier.weight(1f))
                                Text("${a.kcal} kcal", style = TabularNumStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = TijoriColors.KitchenAccent)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Protein ${a.proteinG}g", style = TabularNumStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = TijoriColors.Accent)
                                if (a.carbsG > 0) Text("Carbs ${a.carbsG}g", style = TabularNumStyle.copy(fontSize = 12.sp), color = TijoriColors.TextDim)
                                if (a.fatG > 0) Text("Fat ${a.fatG}g", style = TabularNumStyle.copy(fontSize = 12.sp), color = TijoriColors.TextDim)
                                if (a.fiberG > 0) Text("Fiber ${a.fiberG}g", style = TabularNumStyle.copy(fontSize = 12.sp), color = TijoriColors.TextDim)
                            }
                            if (a.feedback.isNotBlank()) {
                                Text(a.feedback, fontSize = 12.sp, color = TijoriColors.Text, lineHeight = 17.sp)
                            }

                            if (!ateOutside && deductions.isNotEmpty()) {
                                HorizontalDivider(color = TijoriColors.Hairline)
                                Text("Auto-deduct from Pantry:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                                deductions.forEachIndexed { idx, d ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { deductions[idx] = d.copy(selected = !d.selected) }
                                            .padding(vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(
                                                imageVector = if (d.selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                                contentDescription = null,
                                                tint = if (d.selected) TijoriColors.Accent else TijoriColors.TextDim,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(d.pantryItemName, fontSize = 12.5.sp, color = TijoriColors.TextBright)
                                        }
                                        Text(
                                            "${KitchenDefaults.fillLabel(d.currentFill)} → ${KitchenDefaults.fillLabel(d.nextFill)}",
                                            fontSize = 11.5.sp,
                                            color = if (d.nextFill == "EMPTY") TijoriColors.Due else TijoriColors.KitchenAccent
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    repo.logMealAndApplyDeductions(
                                        meal = MealLog(
                                            id = "meal_${System.currentTimeMillis()}",
                                            date = KitchenEngine.effectiveMealDateIso(),
                                            slot = a.slot,
                                            title = a.title,
                                            kcal = a.kcal,
                                            proteinG = a.proteinG,
                                            carbsG = a.carbsG,
                                            fatG = a.fatG,
                                            fiberG = a.fiberG,
                                            ateOutside = ateOutside,
                                            photoPath = photoPath.orEmpty(),
                                            feedback = a.feedback
                                        ),
                                        deductions = if (ateOutside) emptyList() else deductions.toList()
                                    )
                                    onSaved("Logged ${a.title} (${a.kcal} kcal · ${a.proteinG}g P)")
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text("Confirm & Update Pantry", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
