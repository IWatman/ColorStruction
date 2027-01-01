package com.colorstruction.ui.scheme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.colorstruction.R
import com.colorstruction.color.BASE_SHADE
import com.colorstruction.color.Harmony
import com.colorstruction.color.Rgb
import com.colorstruction.color.SchemeDraft
import com.colorstruction.data.favoriteKey
import com.colorstruction.ui.favorites.SchemeFavoritesViewModel
import com.colorstruction.ui.picker.WheelGeometry
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchemeScreen(
    initial: SchemeDraft,
    favorites: SchemeFavoritesViewModel,
    onApply: (SchemeDraft) -> Unit,
    onBack: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val schemes by favorites.schemes.collectAsStateWithLifecycle()
    val savedKeys = remember(schemes) { schemes.mapTo(mutableSetOf()) { it.schemeKey } }
    val saved = draft.favoriteKey() in savedKeys
    val palette = remember(draft) { draft.palette() }
    val selected = palette[draft.row][draft.shade]
    val clipboard = LocalClipboardManager.current
    if (editing) {
        SchemeTuning(
            initial = draft,
            onCancel = { editing = false },
            onConfirm = {
                draft = it
                editing = false
            },
        )
    }

    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp >= 700 && configuration.screenHeightDp < 540
    val applyColor: @Composable () -> Unit = {
        Row(
            Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val copy = stringResource(R.string.scheme_copy)
            Row(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = copy) { clipboard.setText(AnnotatedString(selected.toHex())) }
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color(selected.toArgbInt())))
                Text(selected.toHex(), style = MaterialTheme.typography.titleMedium)
            }
            Button(
                onClick = { onApply(draft) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.scheme_mix), textAlign = TextAlign.Center)
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = {
                    if (landscape) applyColor()
                    else Text(stringResource(R.string.scheme_title), style = MaterialTheme.typography.titleMedium)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { draft = draft.copy(hue = (draft.hue + 180.0).mod(360.0)) }) {
                        Icon(Icons.Default.SwapHoriz, stringResource(R.string.scheme_invert))
                    }
                    IconButton(onClick = { favorites.save(draft) }, enabled = !saved) {
                        Icon(
                            if (saved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            stringResource(if (saved) R.string.saved_favorite else R.string.scheme_save),
                            tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.scheme_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scheme_copy_all)) },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                onClick = {
                                    menuOpen = false
                                    val codes = palette.joinToString("\n") { row -> row.joinToString(" ") { it.toHex() } }
                                    clipboard.setText(AnnotatedString(codes))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.scheme_reset)) },
                                leadingIcon = { Icon(Icons.Default.RestartAlt, null) },
                                onClick = {
                                    menuOpen = false
                                    draft = initial
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!landscape) {
                Surface(tonalElevation = 3.dp) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { applyColor() }
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val wide = landscape || maxWidth >= 630.dp
            // Reserve room for all four rows so changing modes doesn't move the wheel.
            val wheelSize = if (landscape) {
                (maxHeight - 48.dp).coerceIn(164.dp, 272.dp)
            } else if (wide) 272.dp else {
                val fixedHeight = 100.dp + 48.dp + 24.dp + 48.dp * 4 + 8.dp * 3
                (maxHeight - fixedHeight).coerceIn(184.dp, 288.dp)
            }
            val controls: @Composable () -> Unit = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HarmonyWheel(
                        draft, palette.first()[BASE_SHADE],
                        onChange = { draft = it },
                        onEdit = { editing = true },
                        modifier = Modifier.widthIn(max = wheelSize).fillMaxWidth(),
                    )
                    AngleControls(draft) { draft = it }
                }
            }
            val swatches: @Composable () -> Unit = {
                // Hue has no visible effect on a neutral color. Show its ramp just once.
                val neutral = draft.saturation == 0.0 || draft.brightness == 0.0
                SchemeSwatches(
                    palette = if (neutral) palette.take(1) else palette,
                    selectedRow = if (neutral) 0 else draft.row,
                    selectedShade = draft.shade,
                    neutral = neutral,
                ) { row, shade ->
                    draft = draft.copy(row = row, shade = shade)
                }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!landscape) HarmonySelector(draft.harmony) { draft = draft.withHarmony(it) }
                if (wide) {
                    Row(
                        Modifier.widthIn(max = 940.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (landscape) {
                            Box(Modifier.weight(0.9f)) {
                                HarmonySelector(draft.harmony, columns = 2) { draft = draft.withHarmony(it) }
                            }
                        }
                        Box(Modifier.weight(1.08f), contentAlignment = Alignment.Center) { controls() }
                        Box(Modifier.weight(1f)) { swatches() }
                    }
                } else {
                    controls()
                    swatches()
                }
            }
        }
    }
}

internal val Harmony.title: Int
    get() = when (this) {
        Harmony.MONO -> R.string.scheme_mono
        Harmony.COMPLEMENT -> R.string.scheme_complement
        Harmony.TRIAD -> R.string.scheme_triad
        Harmony.TETRAD -> R.string.scheme_tetrad
        Harmony.ANALOGOUS -> R.string.scheme_analogous
        Harmony.ACCENTED -> R.string.scheme_accented
    }

@Composable
private fun HarmonySelector(current: Harmony, columns: Int = 3, onSelect: (Harmony) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = 600.dp).fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (modes in Harmony.entries.chunked(columns)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (mode in modes) {
                    val selected = current == mode
                    val ink = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
                    Row(
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) colors.primaryContainer else colors.surfaceContainer)
                            .selectable(selected, role = Role.RadioButton, onClick = { onSelect(mode) })
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Canvas(Modifier.size(20.dp)) {
                            val geometry = WheelGeometry(size.minDimension)
                            drawCircle(ink.copy(alpha = 0.38f), geometry.ringRadius, style = Stroke(1.5.dp.toPx()))
                            for (degrees in mode.offsets(45)) {
                                val marker = geometry.hueMarker(degrees.toFloat())
                                drawCircle(ink, 2.4.dp.toPx(), Offset(marker.x, marker.y))
                            }
                        }
                        Text(stringResource(mode.title), color = ink, style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun AngleControls(draft: SchemeDraft, onChange: (SchemeDraft) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hue = draft.hue.roundToInt().mod(360)
        DegreeStepper(stringResource(R.string.scheme_hue), hue, true, true) {
            onChange(draft.copy(hue = (hue + it).mod(360).toDouble()))
        }
        val maxAngle = draft.harmony.maxAngle
        if (maxAngle > 0) {
            DegreeStepper(stringResource(R.string.scheme_angle), draft.angle, draft.angle > 5, draft.angle < maxAngle) {
                onChange(draft.copy(angle = draft.angle + it))
            }
        }
    }
}

@Composable
private fun RowScope.DegreeStepper(
    label: String,
    value: Int,
    canDecrease: Boolean,
    canIncrease: Boolean,
    adjust: (Int) -> Unit,
) {
    Row(
        Modifier.weight(1f).widthIn(max = 220.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { adjust(-1) }, enabled = canDecrease, modifier = Modifier.width(40.dp)) {
            Icon(Icons.Default.Remove, stringResource(R.string.scheme_decrease, label))
        }
        Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("$value°", style = MaterialTheme.typography.titleMedium)
        }
        IconButton(onClick = { adjust(1) }, enabled = canIncrease, modifier = Modifier.width(40.dp)) {
            Icon(Icons.Default.Add, stringResource(R.string.scheme_increase, label))
        }
    }
}

@Composable
private fun SchemeSwatches(
    palette: List<List<Rgb>>,
    selectedRow: Int,
    selectedShade: Int,
    neutral: Boolean,
    onSelect: (Int, Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.scheme_select), style = MaterialTheme.typography.titleSmall)
        if (neutral) Text(stringResource(R.string.scheme_neutral), style = MaterialTheme.typography.bodySmall)
        Column(Modifier.clip(RoundedCornerShape(16.dp)).selectableGroup()) {
            palette.forEachIndexed { index, colors ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).height(IntrinsicSize.Min)) {
                    colors.forEachIndexed { shade, rgb ->
                        val color = Color(rgb.toArgbInt())
                        val hex = rgb.toHex()
                        val selected = index == selectedRow && shade == selectedShade
                        val main = shade == BASE_SHADE
                        Box(
                            modifier = Modifier.weight(if (main) 2f else 1f).fillMaxHeight()
                                .background(color)
                                .selectable(selected, role = Role.RadioButton, onClick = { onSelect(index, shade) })
                                .semantics { if (!main) contentDescription = hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (main) Text(hex, color = color.ink(), style = MaterialTheme.typography.labelLarge)
                            if (selected) {
                                Box(Modifier.matchParentSize().padding(3.dp)
                                    .border(2.dp, color.ink(), RoundedCornerShape(10.dp)))
                                if (!main) Icon(Icons.Default.Check, null, tint = color.ink())
                            }
                        }
                    }
                }
            }
        }
    }
}
