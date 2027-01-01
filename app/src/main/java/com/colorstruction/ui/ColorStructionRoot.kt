package com.colorstruction.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavType
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.colorstruction.ColorStructionApp
import com.colorstruction.R
import com.colorstruction.color.Rgb
import com.colorstruction.color.SchemeDraft
import com.colorstruction.ui.eyedropper.EyedropperScreen
import com.colorstruction.ui.favorites.FavoritesScreen
import com.colorstruction.ui.favorites.SchemeFavoritesViewModel
import com.colorstruction.ui.mix.CORRECTION_COLOR_KEY
import com.colorstruction.ui.mix.MixScreen
import com.colorstruction.ui.mix.PICKED_COLOR_KEY
import com.colorstruction.ui.paints.CALIBRATION_COLOR_KEY
import com.colorstruction.ui.paints.PaintEditorScreen
import com.colorstruction.ui.paints.PaintsScreen
import com.colorstruction.ui.picker.ColorPickerScreen
import com.colorstruction.ui.scheme.SchemeScreen
import com.colorstruction.ui.settings.SettingsScreen
import com.colorstruction.update.UpdateState

private enum class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    Mix("mix", R.string.nav_mix, Icons.Filled.Science),
    Paints("paints", R.string.nav_paints, Icons.Filled.Palette),
    Favorites("favorites", R.string.nav_favorites, Icons.Filled.Star),
    Settings("settings", R.string.nav_settings, Icons.Filled.Settings),
}

private const val PICKER_ROUTE = "picker"
private const val PICKER_COLOR_ARG = "color"
private const val RESULT_KEY_ARG = "resultKey"
private const val PICKER_PATTERN =
    "$PICKER_ROUTE?$PICKER_COLOR_ARG={$PICKER_COLOR_ARG}&$RESULT_KEY_ARG={$RESULT_KEY_ARG}"
private const val DEFAULT_TARGET_ARGB: Int = 0xFF3D933E.toInt()
private const val SCHEME_PATTERN = "scheme/{$PICKER_COLOR_ARG}"
private const val SAVED_SCHEME_KEY = "saved_scheme"

private const val PAINT_EDITOR_ROUTE = "paintEditor"
private const val PALETTE_ID_ARG = "paletteId"
private const val PAINT_ID_ARG = "paintId"
private const val PAINT_EDITOR_PATTERN =
    "$PAINT_EDITOR_ROUTE?$PALETTE_ID_ARG={$PALETTE_ID_ARG}&$PAINT_ID_ARG={$PAINT_ID_ARG}"
private const val NEW_PAINT_ID = -1L

private const val EYEDROPPER_ROUTE = "eyedropper"
private const val EYEDROPPER_URI_ARG = "uri"
private const val EYEDROPPER_PATTERN =
    "$EYEDROPPER_ROUTE?$EYEDROPPER_URI_ARG={$EYEDROPPER_URI_ARG}&$RESULT_KEY_ARG={$RESULT_KEY_ARG}"

/** Builds a picker route that writes the confirmed color under [resultKey]. */
private fun pickerRoute(argb: Int, resultKey: String = PICKED_COLOR_KEY): String =
    "$PICKER_ROUTE?$PICKER_COLOR_ARG=$argb&$RESULT_KEY_ARG=$resultKey"

/** Builds an eyedropper route that writes the confirmed color under [resultKey]. */
private fun eyedropperRoute(uri: Uri, resultKey: String = PICKED_COLOR_KEY): String =
    "$EYEDROPPER_ROUTE?$EYEDROPPER_URI_ARG=${Uri.encode(uri.toString())}" +
        "&$RESULT_KEY_ARG=$resultKey"

/** Bottom tabs with full-screen editors that return a result to the previous destination. */
@Composable
fun ColorStructionRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val appContext = LocalContext.current.applicationContext as ColorStructionApp
    val configuration = LocalConfiguration.current
    val compactLabels = configuration.screenWidthDp / configuration.fontScale < 360f
    val updateState by appContext.container.updateManager.state.collectAsStateWithLifecycle()
    var lastScheme by rememberSaveable { mutableStateOf<SchemeDraft?>(null) }
    val schemeFavorites: SchemeFavoritesViewModel = viewModel(factory = SchemeFavoritesViewModel.Factory)
    LaunchedEffect(schemeFavorites) {
        schemeFavorites.messages.collect { Toast.makeText(appContext, it, Toast.LENGTH_SHORT).show() }
    }
    val showBottomBar = currentDestination?.route != PICKER_PATTERN &&
        currentDestination?.route != SCHEME_PATTERN &&
        currentDestination?.route != PAINT_EDITOR_PATTERN &&
        currentDestination?.route != EYEDROPPER_PATTERN

    // Both the picker and the eyedropper return their color through the previous entry.
    val openEyedropper: (Uri) -> Unit = { uri ->
        navController.navigate(eyedropperRoute(uri))
    }
    val openSwatchEyedropper: (Uri) -> Unit = { uri ->
        navController.navigate(eyedropperRoute(uri, CALIBRATION_COLOR_KEY))
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        val selected = currentDestination
                            ?.hierarchy
                            ?.any { it.route == destination.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (destination == TopLevelDestination.Settings) {
                                    BadgedBox(
                                        badge = {
                                            if (updateState is UpdateState.Available) Badge()
                                        },
                                    ) {
                                        Icon(
                                            imageVector = destination.icon,
                                            contentDescription = null,
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = null,
                                    )
                                }
                            },
                            label = {
                                val label = when {
                                    compactLabels && destination == TopLevelDestination.Mix -> R.string.nav_mix_short
                                    compactLabels && destination == TopLevelDestination.Paints -> R.string.nav_paints_short
                                    else -> destination.labelRes
                                }
                                Text(
                                    text = stringResource(label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    letterSpacing = 0.sp,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.Mix.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopLevelDestination.Mix.route) { entry ->
                MixScreen(
                    onOpenScheme = { rgb ->
                        navController.navigate("scheme/${rgb.toArgbInt()}") { launchSingleTop = true }
                    },
                    onPickColor = { rgb ->
                        navController.navigate("$PICKER_ROUTE?$PICKER_COLOR_ARG=${rgb.toArgbInt()}")
                    },
                    onPickFromImage = openEyedropper,
                    onPickCorrectionColor = { rgb ->
                        navController.navigate(pickerRoute(rgb.toArgbInt(), CORRECTION_COLOR_KEY))
                    },
                    onPickCorrectionFromImage = { uri ->
                        navController.navigate(eyedropperRoute(uri, CORRECTION_COLOR_KEY))
                    },
                    savedStateHandle = entry.savedStateHandle,
                )
            }
            composable(
                route = SCHEME_PATTERN,
                arguments = listOf(navArgument(PICKER_COLOR_ARG) { type = NavType.IntType }),
            ) { entry ->
                val initial = remember(entry) {
                    val target = requireNotNull(entry.arguments).getInt(PICKER_COLOR_ARG)
                    // Reopen the same palette to mix its other shades until the target changes.
                    entry.savedStateHandle.get<SchemeDraft>(SAVED_SCHEME_KEY)
                        ?: lastScheme?.takeIf { it.selectedColor().toArgbInt() == target }
                        ?: SchemeDraft.from(Rgb.fromArgbInt(target))
                }
                SchemeScreen(
                    initial = initial,
                    favorites = schemeFavorites,
                    onApply = { scheme ->
                        if (navController.currentBackStackEntry == entry) {
                            lastScheme = scheme
                            // The editor can also be opened from Favorites.
                            navController.getBackStackEntry(TopLevelDestination.Mix.route)
                                .savedStateHandle[PICKED_COLOR_KEY] = scheme.selectedColor().toArgbInt()
                            navController.popBackStack(TopLevelDestination.Mix.route, inclusive = false)
                        }
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(TopLevelDestination.Paints.route) {
                PaintsScreen(
                    onAddPaint = { paletteId ->
                        navController.navigate(
                            "$PAINT_EDITOR_ROUTE?$PALETTE_ID_ARG=$paletteId" +
                                "&$PAINT_ID_ARG=$NEW_PAINT_ID",
                        )
                    },
                    onEditPaint = { paletteId, paintId ->
                        navController.navigate(
                            "$PAINT_EDITOR_ROUTE?$PALETTE_ID_ARG=$paletteId" +
                                "&$PAINT_ID_ARG=$paintId",
                        )
                    },
                )
            }
            composable(TopLevelDestination.Favorites.route) {
                FavoritesScreen(
                    schemeFavorites = schemeFavorites,
                    onOpenScheme = { scheme ->
                        navController.navigate("scheme/${scheme.selectedColor().toArgbInt()}") {
                            launchSingleTop = true
                        }
                        navController.currentBackStackEntry?.savedStateHandle?.set(SAVED_SCHEME_KEY, scheme)
                    },
                    onOpen = { argb ->
                        navController.getBackStackEntry(TopLevelDestination.Mix.route)
                            .savedStateHandle[PICKED_COLOR_KEY] = argb
                        navController.navigate(TopLevelDestination.Mix.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable(TopLevelDestination.Settings.route) { SettingsScreen() }
            composable(
                route = PAINT_EDITOR_PATTERN,
                arguments = listOf(
                    navArgument(PALETTE_ID_ARG) {
                        type = NavType.LongType
                        defaultValue = NEW_PAINT_ID
                    },
                    navArgument(PAINT_ID_ARG) {
                        type = NavType.LongType
                        defaultValue = NEW_PAINT_ID
                    },
                ),
            ) { entry ->
                val savedStateHandle = entry.savedStateHandle
                val pickedFlow = remember(entry) {
                    savedStateHandle.getStateFlow<Int?>(PICKED_COLOR_KEY, null)
                }
                val swatchFlow = remember(entry) {
                    savedStateHandle.getStateFlow<Int?>(CALIBRATION_COLOR_KEY, null)
                }
                PaintEditorScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                    onPickColor = { rgb ->
                        navController.navigate(pickerRoute(rgb.toArgbInt()))
                    },
                    onPickFromImage = openEyedropper,
                    pickedColor = pickedFlow,
                    onClearPickedColor = { savedStateHandle[PICKED_COLOR_KEY] = null },
                    calibrationColor = swatchFlow,
                    onClearCalibrationColor = { savedStateHandle[CALIBRATION_COLOR_KEY] = null },
                    onPickSwatchColor = { rgb ->
                        navController.navigate(
                            pickerRoute(rgb.toArgbInt(), CALIBRATION_COLOR_KEY),
                        )
                    },
                    onPickSwatchFromImage = openSwatchEyedropper,
                )
            }
            composable(
                route = EYEDROPPER_PATTERN,
                arguments = listOf(
                    navArgument(EYEDROPPER_URI_ARG) {
                        type = NavType.StringType
                        nullable = true
                    },
                    navArgument(RESULT_KEY_ARG) {
                        type = NavType.StringType
                        defaultValue = PICKED_COLOR_KEY
                    },
                ),
            ) { entry ->
                val imageUri = entry.arguments
                    ?.getString(EYEDROPPER_URI_ARG)
                    ?.let(Uri::parse)
                val resultKey = entry.arguments?.getString(RESULT_KEY_ARG) ?: PICKED_COLOR_KEY
                if (imageUri == null) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    EyedropperScreen(
                        imageUri = imageUri,
                        onConfirm = { rgb ->
                            navController.previousBackStackEntry
                                ?.savedStateHandle
                                ?.set(resultKey, rgb.toArgbInt())
                            navController.popBackStack()
                        },
                        onCancel = { navController.popBackStack() },
                    )
                }
            }
            composable(
                route = PICKER_PATTERN,
                arguments = listOf(
                    navArgument(PICKER_COLOR_ARG) {
                        type = NavType.IntType
                        defaultValue = DEFAULT_TARGET_ARGB
                    },
                    navArgument(RESULT_KEY_ARG) {
                        type = NavType.StringType
                        defaultValue = PICKED_COLOR_KEY
                    },
                ),
            ) { entry ->
                val initialArgb = entry.arguments?.getInt(PICKER_COLOR_ARG) ?: DEFAULT_TARGET_ARGB
                val resultKey = entry.arguments?.getString(RESULT_KEY_ARG) ?: PICKED_COLOR_KEY
                ColorPickerScreen(
                    initialColor = Rgb.fromArgbInt(initialArgb),
                    onConfirm = { rgb ->
                        navController.previousBackStackEntry
                            ?.savedStateHandle
                            ?.set(resultKey, rgb.toArgbInt())
                        navController.popBackStack()
                    },
                    onCancel = { navController.popBackStack() },
                )
            }
        }
    }
}
