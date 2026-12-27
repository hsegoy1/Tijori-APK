@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tijori.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tijori.app.data.*

@Composable
fun KitchenMappingScreen(
    vm: TijoriViewModel,
    onSnapZonePhoto: (zoneId: String) -> Unit,
    onSnapPantryCamera: (zoneId: String) -> Unit,
    onPickPantryGallery: (zoneId: String) -> Unit
) {
    val kitchen by vm.kitchen.collectAsState()
    val isScanningPantry by vm.isScanningPantry.collectAsState()
    var step by remember { mutableStateOf(0) } // 0 = Profile & Gear, 1 = Storage Zones, 2 = Items & Empty Dabbas

    // Step 1 editable state
    var heightTxt by remember(kitchen.profile.heightCm) { mutableStateOf(kitchen.profile.heightCm.toString()) }
    var weightTxt by remember(kitchen.profile.weightKg) { mutableStateOf(kitchen.profile.weightKg.toString()) }
    var kcalTxt by remember(kitchen.profile.dailyKcalTarget) { mutableStateOf(kitchen.profile.dailyKcalTarget.toString()) }
    var protTxt by remember(kitchen.profile.dailyProteinTarget) { mutableStateOf(kitchen.profile.dailyProteinTarget.toString()) }
    var customGearTxt by remember { mutableStateOf("") }

    // Step 2 add zone state
    var newZoneName by remember { mutableStateOf("") }
    var newZoneKind by remember { mutableStateOf("DRY") }

    // Step 3 selected zone + quick empty dabba dialog
    var activeZoneId by remember(kitchen.zones) { mutableStateOf(kitchen.zones.firstOrNull()?.id ?: "z_fridge") }
    var showEmptyDabbaSheet by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TijoriColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TijoriDimens.ScreenPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header with Tactile Space Toggle + Shield Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kitchen", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.TextBright)
                        Text(".", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TijoriColors.KitchenAccent)
                    }
                    Text("Phase 1 · Spatial Mapping", fontSize = 11.5.sp, color = TijoriColors.KitchenAccent)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TijoriSpaceHeaderActions(vm = vm, isKitchen = true)
            }
        }

        // Stepper pill bar (1. Gear & Body | 2. Zones | 3. Items & Dabbas)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(999.dp))
                .background(TijoriColors.Surface)
                .padding(3.dp)
        ) {
            listOf("1. Body & Gear", "2. Zones", "3. Items & Dabbas").forEachIndexed { idx, lbl ->
                val active = step == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (active) TijoriColors.KitchenSoft else TijoriColors.Surface)
                        .then(if (active) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier)
                        .clickable { step = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = lbl,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) TijoriColors.TextBright else TijoriColors.TextDim
                    )
                }
            }
        }

        when (step) {
            // ── STEP 1: BODY PROFILE, DIET & COOKING GEAR ──
            0 -> {
                Surface(
                    onClick = { vm.openKitchenImportExportSheet("") },
                    shape = RoundedCornerShape(TijoriDimens.CardRadius),
                    color = TijoriColors.KitchenSoft,
                    modifier = Modifier.fillMaxWidth().border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(TijoriDimens.CardRadius))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(22.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Import JSON", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                            Text("Load zones, pantry, empty dabbas & vada in one tap", fontSize = 12.sp, color = TijoriColors.TextDim)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TijoriColors.KitchenAccent)
                    }
                }

                Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Your Solo Kitchen Profile", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text(
                            "Pre-set for 170 cm · 75 kg solo routine (115g protein/day, Rs. 9,000/mo food budget; strictly no buff or pork; mutton weekend/rare only).",
                            fontSize = 12.sp,
                            color = TijoriColors.TextDim,
                            lineHeight = 17.sp
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = heightTxt,
                                onValueChange = { heightTxt = it.filter { c -> c.isDigit() } },
                                label = { Text("Height (cm)", fontSize = 11.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = weightTxt,
                                onValueChange = { weightTxt = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Weight (kg)", fontSize = 11.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = kcalTxt,
                                onValueChange = { kcalTxt = it.filter { c -> c.isDigit() } },
                                label = { Text("Daily kcal", fontSize = 11.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = protTxt,
                                onValueChange = { protTxt = it.filter { c -> c.isDigit() } },
                                label = { Text("Protein (g)", fontSize = 11.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Surface(shape = RoundedCornerShape(14.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Allowed: ${kitchen.profile.allowedProteins.joinToString(", ")}", fontSize = 11.5.sp, color = TijoriColors.Accent)
                                Text("Strictly avoided: ${kitchen.profile.avoidedFoods.joinToString(", ")}", fontSize = 11.5.sp, color = TijoriColors.Due)
                            }
                        }

                        Button(
                            onClick = {
                                vm.updateKitchenProfile(
                                    heightCm = heightTxt.toIntOrNull() ?: 170,
                                    weightKg = weightTxt.toDoubleOrNull() ?: 75.0,
                                    kcalTarget = kcalTxt.toIntOrNull() ?: 1800,
                                    proteinTarget = protTxt.toIntOrNull() ?: 115
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.SurfaceAlt, contentColor = TijoriColors.TextBright),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text("Save targets", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Kitchen Utensils & Appliances Mapper
                Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Your Cooking Gear", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text("Recipes will rotate across these so you don't get stuck with repetitive 1-pot dishes.", fontSize = 12.sp, color = TijoriColors.TextDim)

                        val allGear = remember(kitchen.profile.equipment) {
                            (KitchenDefaults.GEAR_CATALOG + kitchen.profile.equipment).distinct()
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            allGear.forEach { gear ->
                                val selected = gear in kitchen.profile.equipment
                                Surface(
                                    onClick = { vm.toggleKitchenGear(gear) },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (selected) TijoriColors.KitchenSoft else TijoriColors.SurfaceAlt,
                                    modifier = if (selected) Modifier.border(1.5.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
                                ) {
                                    Text(
                                        text = if (selected) "✓ $gear" else gear,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) TijoriColors.TextBright else TijoriColors.TextDim,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = customGearTxt,
                                onValueChange = { customGearTxt = it },
                                placeholder = { Text("Add custom utensil (e.g. Tawa)", color = TijoriColors.TextDim, fontSize = 12.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (customGearTxt.isNotBlank()) {
                                        vm.addCustomKitchenGear(customGearTxt.trim())
                                        customGearTxt = ""
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                            ) {
                                Text("Add", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        vm.updateKitchenProfile(
                            heightCm = heightTxt.toIntOrNull() ?: 170,
                            weightKg = weightTxt.toDoubleOrNull() ?: 75.0,
                            kcalTarget = kcalTxt.toIntOrNull() ?: 1800,
                            proteinTarget = protTxt.toIntOrNull() ?: 115
                        )
                        step = 1
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Next: Map Storage Zones →", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            // ── STEP 2: MAP STORAGE ZONES (+ OPTIONAL WIDE PHOTO OF EACH PLACE) ──
            1 -> {
                Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Where Do You Keep Your Items?", fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text("Keep the zones you actually use and snap an optional reference photo of each shelf/fridge.", fontSize = 12.sp, color = TijoriColors.TextDim)

                        kitchen.zones.forEach { zone ->
                            val itemCnt = kitchen.items.count { it.zoneId == zone.id && it.fillLevel != "EMPTY" }
                            val emptyCnt = kitchen.emptyDabbas.count { it.zoneId == zone.id }
                            Surface(shape = RoundedCornerShape(16.dp), color = TijoriColors.Bg, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(zone.name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                                            Text("$itemCnt items · $emptyCnt empty dabbas", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Surface(
                                                onClick = { onSnapZonePhoto(zone.id) },
                                                shape = RoundedCornerShape(999.dp),
                                                color = TijoriColors.KitchenSoft
                                            ) {
                                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = TijoriColors.KitchenAccent, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(if (zone.photoPath.isBlank()) "Photo" else "Retake", fontSize = 11.5.sp, color = TijoriColors.TextBright)
                                                }
                                            }
                                            if (kitchen.zones.size > 1) {
                                                IconButton(onClick = { vm.deleteKitchenZone(zone.id) }, modifier = Modifier.size(30.dp)) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete zone", tint = TijoriColors.TextDim, modifier = Modifier.size(17.dp))
                                                }
                                            }
                                        }
                                    }
                                    if (zone.photoPath.isNotBlank()) {
                                        val bmp = rememberThumbnailBitmap(zone.photoPath)
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = zone.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(12.dp))
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = TijoriColors.Hairline)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            KitchenDefaults.ZONE_KINDS.forEach { k ->
                                val sel = newZoneKind == k
                                Surface(
                                    onClick = { newZoneKind = k },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (sel) (if (k == "FREEZER") TijoriColors.FreezerSoft else TijoriColors.KitchenSoft) else TijoriColors.Bg,
                                    modifier = if (sel) Modifier.border(
                                        1.dp,
                                        if (k == "FREEZER") TijoriColors.Freezer else TijoriColors.KitchenBorder,
                                        RoundedCornerShape(999.dp)
                                    ) else Modifier
                                ) {
                                    Text(
                                        k,
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newZoneName,
                                onValueChange = { newZoneName = it },
                                placeholder = { Text("Add zone (e.g. Freezer, Balcony)", color = TijoriColors.TextDim, fontSize = 12.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (newZoneName.isNotBlank()) {
                                        vm.addKitchenZone(newZoneName.trim(), newZoneKind)
                                        newZoneName = ""
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg)
                            ) {
                                Text("Add", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Button(
                    onClick = { step = 2 },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Next: Map Items & Empty Dabbas →", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            // ── STEP 3: MAP ITEMS BY PHOTO (SINGLE OR BATCH) & EMPTY DABBAS ──
            else -> {
                // Zone selector pills
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    kitchen.zones.forEach { z ->
                        val sel = activeZoneId == z.id
                        val count = kitchen.items.count { it.zoneId == z.id && it.fillLevel != "EMPTY" }
                        Surface(
                            onClick = { activeZoneId = z.id },
                            shape = RoundedCornerShape(999.dp),
                            color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Surface,
                            modifier = if (sel) Modifier.border(1.5.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier
                        ) {
                            Text(
                                text = "${z.name} ($count)",
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                val currentZone = kitchen.zones.find { it.id == activeZoneId } ?: kitchen.zones.first()

                Surface(shape = RoundedCornerShape(22.dp), color = TijoriColors.Surface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Map ${currentZone.name}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextBright)
                        Text(
                            "Snap 1 dabba OR line up 4–6 dabbas in one photo — AI guesses each item's name, fill level & solo portions automatically.",
                            fontSize = 12.sp,
                            color = TijoriColors.TextDim,
                            lineHeight = 17.sp
                        )

                        if (isScanningPantry) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TijoriColors.KitchenAccent)
                                Text("Scanning items & portions with AI…", fontSize = 13.sp, color = TijoriColors.KitchenAccent)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { onSnapPantryCamera(currentZone.id) },
                                enabled = !isScanningPantry,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                                modifier = Modifier.weight(1.1f).height(46.dp)
                            ) {
                                Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Snap Item(s)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = { onPickPantryGallery(currentZone.id) },
                                enabled = !isScanningPantry,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(0.9f).height(46.dp)
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = TijoriColors.Text, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Gallery", color = TijoriColors.Text, fontSize = 13.sp)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { vm.openManualPantryItemSheet(currentZone.id) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text("+ Add Manually", fontSize = 12.sp, color = TijoriColors.Text)
                            }
                            OutlinedButton(
                                onClick = { showEmptyDabbaSheet = true },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text("+ Empty Dabba", fontSize = 12.sp, color = TijoriColors.KitchenAccent)
                            }
                        }

                        // Items already mapped in this zone
                        val zoneItems = kitchen.items.filter { it.zoneId == currentZone.id && it.fillLevel != "EMPTY" }
                        val zoneEmpty = kitchen.emptyDabbas.filter { it.zoneId == currentZone.id }

                        if (zoneItems.isNotEmpty()) {
                            HorizontalDivider(color = TijoriColors.Hairline)
                            Text("Mapped in ${currentZone.name} (${zoneItems.size})", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.TextDim)
                            zoneItems.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(TijoriColors.Bg)
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.name, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = TijoriColors.TextBright)
                                        Text("${KitchenDefaults.fillLabel(item.fillLevel)} · ~${item.estimatedPortions} ${item.portionUnit} · ${item.category}", fontSize = 11.5.sp, color = TijoriColors.TextDim)
                                    }
                                    IconButton(onClick = { vm.deletePantryItem(item.id) }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TijoriColors.TextDim, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        if (zoneEmpty.isNotEmpty()) {
                            Text("Empty Dabbas in ${currentZone.name} (${zoneEmpty.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TijoriColors.KitchenAccent)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                zoneEmpty.forEach { d ->
                                    Surface(shape = RoundedCornerShape(TijoriDimens.FullPill), color = TijoriColors.Bg) {
                                        Row(
                                            modifier = Modifier
                                                .clickable { vm.deleteEmptyDabba(d.id) }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text("${d.size} dabba${if (d.label.isNotBlank()) " (${d.label})" else ""}", fontSize = 12.sp, color = TijoriColors.Text)
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Remove empty dabba",
                                                tint = TijoriColors.TextDim,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Total Progress + Complete Mapping Transform CTA
                val totalMapped = kitchen.items.count { it.fillLevel != "EMPTY" }
                val totalEmpty = kitchen.emptyDabbas.size
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = TijoriColors.KitchenSoft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, TijoriColors.KitchenBorder, RoundedCornerShape(22.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Mapped so far: $totalMapped items · $totalEmpty empty dabbas · ${kitchen.zones.size} zones",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TijoriColors.TextBright
                        )
                        Text(
                            "Ready to transform into your live Kitchen Chef, Calorie Tracker & Smart Shop? You can always add more items later in Pantry.",
                            fontSize = 12.sp,
                            color = TijoriColors.TextDim
                        )
                        Button(
                            onClick = { vm.completeKitchenMappingAndLaunch() },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TijoriColors.KitchenSolid, contentColor = TijoriColors.Bg),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Complete Mapping & Launch Kitchen", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (showEmptyDabbaSheet) {
        var dabbaSize by remember { mutableStateOf("Medium") }
        var dabbaLbl by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEmptyDabbaSheet = false },
            containerColor = TijoriColors.Surface,
            title = { Text("Register Empty Dabba", color = TijoriColors.TextBright, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Small", "Medium", "Large").forEach { sz ->
                            val sel = dabbaSize == sz
                            Surface(
                                onClick = { dabbaSize = sz },
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) TijoriColors.KitchenSoft else TijoriColors.Bg,
                                modifier = Modifier
                                    .weight(1f)
                                    .then(if (sel) Modifier.border(1.dp, TijoriColors.KitchenBorder, RoundedCornerShape(999.dp)) else Modifier)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(sz, fontSize = 12.5.sp, color = if (sel) TijoriColors.TextBright else TijoriColors.TextDim)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = dabbaLbl,
                        onValueChange = { dabbaLbl = it },
                        placeholder = { Text("Optional note (e.g. Steel jar, Blue lid)", color = TijoriColors.TextDim, fontSize = 12.5.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.addEmptyDabba(activeZoneId, dabbaSize, dabbaLbl.trim())
                    showEmptyDabbaSheet = false
                }) {
                    Text("Save", color = TijoriColors.KitchenAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyDabbaSheet = false }) {
                    Text("Cancel", color = TijoriColors.TextDim)
                }
            }
        )
    }
}

@Composable
fun TijoriSpaceHeaderActions(
    vm: TijoriViewModel,
    isKitchen: Boolean
) {
    TactileSpaceToggle(
        isKitchen = isKitchen,
        onToggle = { vm.toggleSpace() }
    )
    IconButton(onClick = { vm.openSettings() }, modifier = Modifier.size(36.dp)) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = "Lock & AI Settings",
            tint = TijoriColors.TextDim,
            modifier = Modifier.size(19.dp)
        )
    }
}
