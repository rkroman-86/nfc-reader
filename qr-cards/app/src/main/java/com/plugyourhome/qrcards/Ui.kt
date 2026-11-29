package com.plugyourhome.qrcards

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File
import kotlin.math.roundToInt

private val Blue = Color(0xFF3B82F6)
private val Dark = Color(0xFF0F1720)

@Composable
fun QrCardsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Blue,
            background = Dark,
            surface = Dark,
            surfaceVariant = Color(0xFF1B2733),
            onSurface = Color(0xFFE6EDF3),
            onSurfaceVariant = Color(0xFF9FB0BF),
        ),
        content = content,
    )
}

@Composable
fun MainScreen(vm: CardsViewModel) {
    val cards = vm.cards
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Dark,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                containerColor = Blue,
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Carte") },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (cards.isEmpty()) {
                EmptyState()
            } else {
                val pager = rememberPagerState(pageCount = { cards.size })
                LaunchedEffect(pager.currentPage, cards.size) {
                    cards.getOrNull(pager.currentPage)?.let { vm.setActive(it.url) }
                }
                Column(Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.weight(1f),
                        pageSpacing = 12.dp,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    ) { page ->
                        val card = cards[page]
                        CardFace(
                            card = card,
                            loading = vm.loading.contains(card.id),
                            onRefresh = { vm.refresh(card.id) },
                            onDelete = { vm.delete(card.id) },
                            onRename = { vm.setLabel(card.id, it) },
                            onPickImage = { uri -> vm.setUserImage(card.id, uri) },
                            onSaveLayout = { x, y, s -> vm.setQrLayout(card.id, x, y, s) },
                        )
                    }
                    PagerDots(count = cards.size, current = pager.currentPage)
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 14.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Nfc, null, tint = Blue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Le client scanne le QR ou approche son téléphone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (vm.lastEmitText.value.isNotBlank()) {
                        Text(
                            vm.lastEmitText.value,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    if (showAdd) AddDialog(
        onDismiss = { showAdd = false },
        onConfirm = { url, label -> vm.addCard(url, label); showAdd = false },
    )
}

@Composable
private fun CardFace(
    card: LinkCard,
    loading: Boolean,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    onPickImage: (Uri) -> Unit,
    onSaveLayout: (Float, Float, Float) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val qr = remember(card.url) { qrImageBitmap(card.url) }

    // live QR layout (synced from the stored card)
    var qx by remember(card.id) { mutableStateOf(card.qrX) }
    var qy by remember(card.id) { mutableStateOf(card.qrY) }
    var qscale by remember(card.id) { mutableStateOf(card.qrScale) }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? -> if (uri != null) onPickImage(uri) }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxSize(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            val qrSizeDp = maxWidth * qscale
            val qrSizePx = with(density) { qrSizeDp.toPx() }

            // Background: preview / user image, or gradient fallback
            if (card.imagePath != null && File(card.imagePath).exists()) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(File(card.imagePath)).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(listOf(Color(0xFF1E3A8A), Color(0xFF0F1720)))
                    )
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color(0x77000000), 0.4f to Color(0x11000000), 1f to Color(0xCC000000)
                    )
                )
            )

            // Title
            Text(
                card.title.ifBlank { "Carte" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = 20.dp, start = 56.dp, end = 56.dp),
            )

            // Overflow menu
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, "Menu", tint = Color.White)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Partager / exporter l'image") },
                        leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = {
                            menu = false
                            runCatching { CardExporter.share(ctx, card) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Choisir une image…") },
                        leadingIcon = { Icon(Icons.Default.Image, null) },
                        onClick = {
                            menu = false
                            pickImage.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Ajuster le QR") },
                        leadingIcon = { Icon(Icons.Default.Tune, null) },
                        onClick = { menu = false; editing = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Rafraîchir l'image") },
                        leadingIcon = { Icon(Icons.Default.Refresh, null) },
                        onClick = { menu = false; onRefresh() },
                    )
                    DropdownMenuItem(text = { Text("Renommer") }, onClick = { menu = false; rename = true })
                    DropdownMenuItem(text = { Text("Supprimer") }, onClick = { menu = false; onDelete() })
                }
            }

            // QR — absolutely positioned, draggable while editing
            val offX = (qx * wPx - qrSizePx / 2f).roundToInt()
            val offY = (qy * hPx - qrSizePx / 2f).roundToInt()
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .offset { IntOffset(offX, offY) }
                    .then(
                        if (editing) Modifier.pointerInput(card.id) {
                            detectDragGestures(
                                onDragEnd = { onSaveLayout(qx, qy, qscale) }
                            ) { change, drag ->
                                change.consume()
                                qx = (qx + drag.x / wPx).coerceIn(0f, 1f)
                                qy = (qy + drag.y / hPx).coerceIn(0f, 1f)
                            }
                        } else Modifier
                    ),
            ) {
                Box(Modifier.padding(12.dp)) {
                    Image(bitmap = qr, contentDescription = "QR", modifier = Modifier.size(qrSizeDp - 24.dp))
                }
            }

            // Bottom: URL, or the edit toolbar
            if (editing) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Color(0xDD0F1720)).padding(16.dp),
                ) {
                    Text("Glisse le QR pour le placer", color = Color.White,
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Taille", color = Color.White, style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = qscale,
                            onValueChange = { qscale = it },
                            onValueChangeFinished = { onSaveLayout(qx, qy, qscale) },
                            valueRange = 0.25f..0.8f,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                        Button(onClick = { onSaveLayout(qx, qy, qscale); editing = false }) {
                            Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp)); Text("Terminé")
                        }
                    }
                }
            } else {
                SelectionContainer(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp)
                ) {
                    Text(
                        card.url,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (loading) {
                Box(
                    Modifier.fillMaxSize().background(Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(color = Color.White) }
            }
        }
    }

    if (rename) {
        var text by remember { mutableStateOf(card.title) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("Renommer la carte") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Nom") }) },
            confirmButton = { TextButton(onClick = { onRename(text); rename = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun PagerDots(count: Int, current: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
        repeat(count) { i ->
            Box(
                Modifier.padding(horizontal = 4.dp).size(if (i == current) 9.dp else 7.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (i == current) Blue else Color(0xFF3A4654))
            )
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.Nfc, null, tint = Blue, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("Aucune carte", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Ajoute un lien avec le bouton « Carte ». L'appli récupère l'image d'aperçu, "
                + "génère le QR et partage par NFC.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var url by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouvelle carte") },
        text = {
            Column {
                OutlinedTextField(
                    url, { url = it },
                    label = { Text("Lien (URL)") },
                    placeholder = { Text("https://…") },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    label, { label = it },
                    label = { Text("Nom (optionnel)") },
                    supportingText = { Text("Laisse vide pour utiliser le titre du site") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(url, label) }, enabled = url.isNotBlank()) { Text("Ajouter") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
