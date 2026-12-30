package ui.library

import ui.theme.narrowWindow
import ui.theme.rememberInitialListFade

import ui.components.scrollEdgeFade
import ui.shell.LoadingBody
import ui.uiStr
import ui.theme.rowDp
import ui.theme.WinZSearchField
import ui.theme.PreferenceDivider
import ui.theme.preferenceEdge
import ui.theme.panelEdge
import androidx.compose.ui.platform.LocalDensity
import ui.theme.findActivity
import ui.theme.ThemeManager
import androidx.activity.compose.BackHandler
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resources.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import steam.SteamActivity
import steam.SteamSettings
import ui.KeepLandscapeChromeHidden
import ui.ShellChrome
import ui.shell.LandscapeStatusCluster
import ui.shell.MainActivity
import ui.theme.DialogSystemBarsPolicy
import ui.theme.FadeInOnShow
import ui.theme.SelectionTab
import ui.theme.SelectionTabs
import ui.theme.TabStyle
import ui.theme.drawSelectionMarker
import androidx.compose.runtime.saveable.rememberSaveable
import ui.theme.TablerIcons
import ui.theme.WinZMotion
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.theme.destructiveListColor
import ui.theme.dividerColor
import androidx.compose.ui.graphics.asImageBitmap as composeAsImageBitmap

internal fun Bitmap.asImageBitmap(): ImageBitmap = this.composeAsImageBitmap()

@Composable
internal fun LibraryRoot(controller: LibraryComposeController, cb: LibraryCallbacks, active: Boolean) {
    val items = controller.items.value
    val grid = controller.grid.value
    val query = controller.query.value
    val selectedShortcutPath = controller.selectedShortcutPath
    var searching by LocalLibrarySearchActive.current
    fun closeSearch() {
        searching = false
        cb.onSearchQueryChanged("")
    }
    BackHandler(enabled = active && searching) { closeSearch() }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.All) }
    val visible = remember(items, query, filter) { visibleShortcuts(items, query, filter) }
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = LocalContext.current.findActivity() as? MainActivity
    val selection = visible.firstOrNull { it.shortcutPath == selectedShortcutPath.value } ?: visible.firstOrNull()
    val bottomPadding = if (landscape) 14.dp else ShellChrome.PortraitNavClearance

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 14.dp)) {
        if (landscape) {
            LibraryLandscapeHeader(activity, grid, query, cb)
        } else {
            LibraryPortraitHeader(activity, grid, query, cb)
        }
        SelectionTabs(
            tabs = listOf(
                SelectionTab(LibraryFilter.All, stringResource(R.string.ui_filter_all)),
                SelectionTab(LibraryFilter.Favorites, stringResource(R.string.ui_filter_favorites)),
                SelectionTab(LibraryFilter.Recent, stringResource(R.string.ui_filter_recent))
            ),
            selected = filter,
            style = TabStyle.SpacedUnderline,
            expandTabs = false,
            labelStyle = MaterialTheme.typography.titleSmall.copy(fontSize = if (narrowWindow()) 14.sp else 16.sp),
            modifier = Modifier.padding(bottom = rowDp(8, 2))
        ) { next ->
            if (next != filter) {
                filter = next
                listState.requestScrollToItem(0)
                gridState.requestScrollToItem(0)
            }
        }
        if (!controller.loaded.value) {
            LoadingBody()
            return@Column
        }
        val animateReveal = remember { !controller.revealedOnce }
        LaunchedEffect(Unit) { controller.revealedOnce = true }
        FadeInOnShow(enabled = animateReveal) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.ui_my_games),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    LibraryCount(stringResource(
                        if (visible.size == 1) R.string.ui_one_game else R.string.ui_games_count, visible.size
                    ))
                }
                // Lazy layouts cannot animate an insertion when the list did not exist yet.
                val singlePreview = grid && !landscape && visible.size == 1
                val firstGame = rememberInitialListFade(visible.isNotEmpty())
                val firstGrid = rememberInitialListFade(!singlePreview && visible.isNotEmpty())
                if (visible.isEmpty()) {
                    if (query.isNotBlank() || items.isNotEmpty()) {
                        FadeInOnShow {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(if (query.isNotBlank()) R.string.ui_no_games_match_search
                                        else R.string.ui_no_games_in_section),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(stringResource(R.string.ui_no_games_yet), style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(R.string.ui_add_first_game), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(18.dp))
                                Surface(
                                    onClick = cb::onAddGames,
                                    modifier = Modifier.offset(y = (-6).dp),
                                    shape = CircleShape,
                                    color = controlAccentColor(),
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ) {
                                    Row(
                                        Modifier.heightIn(min = 48.dp).padding(horizontal = 22.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(TablerIcons.Plus, null, Modifier.size(21.dp))
                                        Text(stringResource(R.string.ui_add_games), style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    var previousLandscape by remember { mutableStateOf(landscape) }
                    val rotationAlpha = remember { Animatable(1f) }
                    LaunchedEffect(landscape) {
                        if (landscape != previousLandscape && !ThemeManager.reducedMotion) {
                            previousLandscape = landscape
                            rotationAlpha.snapTo(.8f)
                            rotationAlpha.animateTo(1f, tween(180))
                        }
                    }
                    val gamesModifier = Modifier.weight(1f).then(firstGame).graphicsLayer { alpha = rotationAlpha.value }
                    val reduceMotion = ThemeManager.reducedMotion
                    if (grid && selection != null) {
                        if (!singlePreview) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(if (narrowWindow()) 132.dp else 172.dp),
                                state = gridState,
                                modifier = gamesModifier.then(firstGrid).scrollEdgeFade(gridState),
                                contentPadding = PaddingValues(bottom = bottomPadding),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(visible, key = { it.id }) { item ->
                                    GridArtworkCard(item, cb, if (reduceMotion) Modifier else Modifier.animateItem())
                                }
                            }
                        } else {
                            val previewScroll = rememberScrollState()
                            Column(gamesModifier.scrollEdgeFade(previewScroll).verticalScroll(previewScroll).padding(bottom = bottomPadding)) {
                                LibraryPreviewCard(selection, cb, bannerHeight = 155.dp)
                            }
                        }
                    } else {
                        val split = landscape && configuration.screenWidthDp / configuration.fontScale.coerceAtLeast(1f) >= 600f
                        val selectionPosition = if (split && selection != null) {
                            val selectedIndex = remember(visible, selection.id) {
                                visible.indexOfFirst { it.id == selection.id }
                            }
                            key(query) {
                                animateFloatAsState(
                                    targetValue = selectedIndex.toFloat(),
                                    animationSpec = WinZMotion.selection(),
                                    label = "librarySelectionPosition"
                                )
                            }
                        } else null
                        Row(gamesModifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.weight(if (split) .38f else 1f).scrollEdgeFade(listState),
                                contentPadding = PaddingValues(bottom = bottomPadding),
                                verticalArrangement = Arrangement.spacedBy(LibraryRowSpacing)
                            ) {
                                itemsIndexed(visible, key = { _, item -> item.id }) { index, item ->
                                    CompactArtworkCard(
                                        item = item,
                                        cb = cb,
                                        modifier = if (reduceMotion) Modifier else Modifier.animateItem(),
                                        showPlay = !split,
                                        selected = split && item.id == selection?.id,
                                        index = index,
                                        hasNextRow = index < visible.lastIndex,
                                        selectionPosition = selectionPosition,
                                        onClick = {
                                            if (split) cb.onPreviewSelected(item.shortcutPath)
                                            else cb.onOpen(item.shortcutPath)
                                        }
                                    )
                                }
                            }
                            if (split && selection != null) {
                                BoxWithConstraints(Modifier.weight(.62f).padding(bottom = bottomPadding)) {
                                    // A wide tablet can show a 16:9 banner. Leave room beneath it for
                                    // the game title, runtime and both actions on shorter displays.
                                    val bannerWidth = (maxWidth - 16.dp).coerceAtLeast(0.dp)
                                    val bannerHeight = minOf(bannerWidth * (9f / 16f), (maxHeight - 136.dp).coerceAtLeast(72.dp))
                                    AnimatedContent(
                                        targetState = selection,
                                        contentKey = { it.id },
                                        transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(90)) },
                                        label = "libraryPreview"
                                    ) { item ->
                                        val previewScroll = rememberScrollState()
                                        Column(Modifier.scrollEdgeFade(previewScroll).verticalScroll(previewScroll)) {
                                            LibraryPreviewCard(
                                                item, cb, bannerHeight,
                                                offlineIconSize = (bannerHeight * 0.36f).coerceIn(40.dp, 144.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val LibraryHeaderActionWidth = 54.dp
private const val LIBRARY_HEADER_FADE_IN_MS = 170
private const val LIBRARY_HEADER_FADE_OUT_MS = 90

@Composable
private fun LibraryLandscapeHeader(activity: MainActivity?, grid: Boolean, query: String, cb: LibraryCallbacks) {
    KeepLandscapeChromeHidden(activity)
    val compact = ShellChrome.isCompactLandscape()
    BoxWithConstraints(Modifier.fillMaxWidth().height(ShellChrome.LandscapeHeaderHeight)) {
        val showStatus = maxWidth + 28.dp >= 600.dp
        val centerReserve = ShellChrome.LandscapeChromeGap +
            if (showStatus) ShellChrome.landscapeStatusWidth(compact) / 2 else 0.dp
        val actionsWidth = maxOf(0.dp, maxWidth / 2 - centerReserve)
        if (showStatus) LandscapeStatusCluster(Modifier.align(Alignment.Center))
        LibraryHeaderActions(
            activity, grid, query, cb,
            modifier = Modifier.align(Alignment.CenterEnd).width(actionsWidth).height(ShellChrome.LandscapeHeaderHeight),
            actionSize = minOf(LibraryHeaderActionWidth, actionsWidth / 5)
        )
    }
}

@Composable
private fun LibraryPortraitHeader(activity: MainActivity?, grid: Boolean, query: String, cb: LibraryCallbacks) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(ShellChrome.PortraitHeaderHeight)) {
        val actionsWidth = (maxWidth - 98.dp).coerceAtLeast(0.dp)
        LibraryHeaderActions(
            activity, grid, query, cb,
            modifier = Modifier.fillMaxSize(),
            actionSize = minOf(LibraryHeaderActionWidth, actionsWidth / 5),
            showTitle = true
        )
    }
}

@Composable
private fun LibraryHeaderActions(
    activity: MainActivity?,
    grid: Boolean,
    query: String,
    cb: LibraryCallbacks,
    modifier: Modifier,
    actionSize: Dp,
    showTitle: Boolean = false
) {
    var searchActive by LocalLibrarySearchActive.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val transition = updateTransition(searchActive, label = "libraryHeader")
    transition.AnimatedContent(
        modifier = modifier,
        contentAlignment = Alignment.CenterEnd,
        transitionSpec = {
            fadeIn(tween(LIBRARY_HEADER_FADE_IN_MS)) togetherWith fadeOut(tween(LIBRARY_HEADER_FADE_OUT_MS))
        }
    ) { searching ->
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searching) {
                LibraryTopIcon(TablerIcons.ArrowLeft, stringResource(R.string.ui_close_search), actionSize) {
                    searchActive = false
                    keyboard?.hide()
                    focusManager.clearFocus()
                    cb.onSearchQueryChanged("")
                }
                LibrarySearchField(
                    query,
                    cb::onSearchQueryChanged,
                    active = searchActive,
                    focusOnOpen = searchActive && transition.currentState && !transition.isRunning,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            } else {
                if (showTitle) {
                    Text(
                        stringResource(R.string.ui_library),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LibraryTopIcon(TablerIcons.Search, stringResource(R.string.ui_search), actionSize) { searchActive = true }
                LibraryTopIcon(
                    if (grid) TablerIcons.LayoutList else TablerIcons.LayoutGrid,
                    stringResource(if (grid) R.string.ui_list_view else R.string.ui_grid_view),
                    actionSize
                ) { cb.onGridViewChanged(!grid) }
                LibrarySteamButton(actionSize)
                LibraryTopIcon(TablerIcons.Plus, stringResource(R.string.ui_add_games), actionSize, cb::onAddGames)
                LibraryOrientationMenu(activity, actionSize)
            }
        }
    }
}

// Opens the Steam store/manager (SteamActivity); hidden while Steam is switched off in Steam settings.
@Composable
private fun LibrarySteamButton(actionSize: Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!SteamSettings.enabled(context)) return
    LibraryTopIcon(TablerIcons.BrandSteam, uiStr(R.string.ui_steam), actionSize) {
        context.startActivity(android.content.Intent(context, SteamActivity::class.java))
    }
}

@Composable
private fun LibraryOrientationMenu(activity: MainActivity?, actionSize: Dp) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        LibraryTopIcon(TablerIcons.DotsVertical, stringResource(R.string.ui_more_options), actionSize) { expanded = true }
        LibraryOrientationDropdown(activity, expanded) { expanded = false }
    }
}

@Composable
private fun LibraryOrientationDropdown(activity: MainActivity?, expanded: Boolean, onDismiss: () -> Unit) {
    var orientationRevision by remember { mutableStateOf(0) }
    val orientationState = remember(activity, orientationRevision) {
        Triple(
            activity?.isOrientationLocked ?: false,
            activity?.isVerticalModeEnabled ?: false,
            activity?.isHorizontalModeEnabled ?: false
        )
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = WinZShapes.Medium,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        OrientationToggleMenuItem(stringResource(R.string.ui_lock_orientation), orientationState.first) {
            activity?.toggleOrientationLock()
            orientationRevision++
        }
        OrientationToggleMenuItem(stringResource(R.string.ui_vertical_mode), orientationState.second) {
            activity?.toggleVerticalMode()
            orientationRevision++
        }
        OrientationToggleMenuItem(stringResource(R.string.ui_horizontal_mode), orientationState.third) {
            activity?.toggleHorizontalMode()
            orientationRevision++
        }
    }
}

@Composable
private fun OrientationToggleMenuItem(label: String, checked: Boolean, onClick: () -> Unit) {
    val accent = controlAccentColor()
    DropdownMenuItem(
        text = {
            Text(
                label,
                color = if (checked) accent else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        trailingIcon = { if (checked) Icon(TablerIcons.Check, null, tint = accent) },
        onClick = onClick
    )
}

@Composable
// description: read by TalkBack (these buttons have no visible label).
private fun LibraryTopIcon(icon: ImageVector, description: String, size: Dp, click: () -> Unit) {
    Box(
        Modifier.size(width = size, height = 48.dp)
            .padding(horizontal = if (size >= LibraryHeaderActionWidth) 3.dp else 0.dp)
            .clip(WinZShapes.Medium)
            .clickable(onClick = click),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(23.dp))
    }
}

// Keep the trailing edge fixed. A crossfade would first measure both labels, then shrink.
@Composable
internal fun LibraryCount(label: String) {
    Text(label, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

internal val LibraryAvatarSize @Composable get() = rowDp(68, 56)
internal val LibraryRowHeight @Composable get() = rowDp(92, 76)
internal val LibraryRowSpacing @Composable get() = rowDp(6, 3)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactArtworkCard(
    item: LibraryItem,
    cb: LibraryCallbacks,
    modifier: Modifier,
    showPlay: Boolean,
    selected: Boolean,
    index: Int,
    hasNextRow: Boolean,
    selectionPosition: State<Float>?,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val outline = colors.onSurface.copy(alpha = .055f)
    val selectionDecoration = if (selectionPosition != null) {
        Modifier.libraryRowSelection(
            index, hasNextRow, selectionPosition, colors.surface, colors.surfaceVariant,
            outline, controlAccentColor(), LibraryRowSpacing
        )
    } else Modifier
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(selectionDecoration)
            .clip(WinZShapes.Medium)
            .semantics { this.selected = selected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = { cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_SETTINGS) }
            ),
        shape = WinZShapes.Medium,
        color = if (selectionPosition == null) colors.surface else Color.Transparent,
        contentColor = colors.onSurface,
        border = if (selectionPosition == null) preferenceEdge() else null
    ) {
        Row(
            Modifier.fillMaxWidth().height(LibraryRowHeight)
                .padding(start = if (showPlay) 14.dp else 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryAvatar(
                item, cb,
                Modifier.size(LibraryAvatarSize).clip(WinZShapes.Small)
            )
            Spacer(Modifier.width(13.dp))
            LibraryGameLabels(item, Modifier.weight(1f), listRow = true)
            if (showPlay) LibraryPlayButton(item, cb)
            LibraryMenuButton(item, cb)
        }
    }
}

// Each row draws its slice of the moving highlight behind its content, including the gap below it.
private fun Modifier.libraryRowSelection(
    index: Int,
    hasNextRow: Boolean,
    position: State<Float>,
    cardFill: Color,
    selectedFill: Color,
    outline: Color,
    markerColor: Color,
    spacing: Dp
): Modifier = drawBehind {
    val radius = WinZShapes.Medium.topStart.toPx(size, this)
    val stroke = .5.dp.toPx().coerceAtLeast(1f)
    val inset = Offset(stroke / 2f, stroke / 2f)
    val borderSize = Size(size.width - stroke, size.height - stroke)
    val borderRadius = CornerRadius((radius - stroke / 2f).coerceAtLeast(0f))
    drawRoundRect(cardFill, cornerRadius = CornerRadius(radius))
    drawRoundRect(outline, inset, borderSize, borderRadius, style = Stroke(stroke))

    val rowSpacing = spacing.roundToPx()
    val sliceBottom = size.height + if (hasNextRow) rowSpacing else 0
    val top = (position.value - index) * (size.height + rowSpacing)
    if (top > -size.height && top < sliceBottom) {
        clipRect(bottom = sliceBottom) {
            val offset = Offset(0f, top)
            drawRoundRect(selectedFill, offset, size, CornerRadius(radius))
            drawSelectionMarker(offset, size, markerColor)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridArtworkCard(item: LibraryItem, cb: LibraryCallbacks, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(WinZShapes.Large)
            .combinedClickable(
                onClick = { cb.onOpen(item.shortcutPath) },
                onLongClick = { cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_SETTINGS) }
            ),
        shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        border = preferenceEdge()
    ) {
        Column(Modifier.padding(5.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(WinZShapes.Medium)) {
                LibraryAvatar(item, cb, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.TopEnd)) { LibraryMenuButton(item, cb, onArtwork = true) }
            }
            Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 5.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                LibraryGameLabels(item, Modifier.weight(1f))
                LibraryPlayButton(item, cb)
            }
        }
    }
}

@Composable
private fun LibraryPreviewCard(
    item: LibraryItem,
    cb: LibraryCallbacks,
    bannerHeight: Dp,
    offlineIconSize: Dp = 34.dp
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = panelEdge()
    ) {
        Column(Modifier.padding(8.dp)) {
            LibraryBanner(
                item, cb,
                Modifier.fillMaxWidth().height(bannerHeight).clip(WinZShapes.Medium),
                offlineIconSize
            )
            Layout(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                content = {
                    LibraryGameLabels(item, Modifier, large = true)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LibraryPlayButton(item, cb, showLabel = true)
                        Surface(
                            onClick = { cb.onOpen(item.shortcutPath) },
                            shape = WinZShapes.Small,
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = preferenceEdge()
                        ) {
                            Box(
                                Modifier.heightIn(min = LibraryPreviewActionHeight).padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                LibraryActionLabel(stringResource(R.string.ui_view_details))
                            }
                        }
                    }
                }
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val actions = measurables[1].measure(childConstraints)
                val labelWidth = width - actions.width - 12.dp.roundToPx()
                val inline = labelWidth >= 144.dp.roundToPx()
                val labels = measurables[0].measure(
                    childConstraints.copy(maxWidth = if (inline) labelWidth else width)
                )
                val rowGap = 8.dp.roundToPx()
                val height = constraints.constrainHeight(
                    if (inline) maxOf(labels.height, actions.height) else labels.height + rowGap + actions.height
                )
                layout(width, height) {
                    if (inline) {
                        labels.placeRelative(0, (height - labels.height) / 2)
                        actions.placeRelative(width - actions.width, (height - actions.height) / 2)
                    } else {
                        labels.placeRelative(0, 0)
                        actions.placeRelative(0, labels.height + rowGap)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryGameLabels(
    item: LibraryItem,
    modifier: Modifier,
    large: Boolean = false,
    listRow: Boolean = false
) {
    val typography = MaterialTheme.typography
    val titleStyle = when {
        large -> typography.titleLarge
        listRow -> typography.titleSmall.copy(fontSize = 16.sp)
        else -> typography.titleSmall
    }
    val subtitleStyle = if (listRow) typography.bodySmall.copy(fontSize = 13.sp) else typography.bodySmall
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.favorite) {
                Icon(TablerIcons.StarFilled, stringResource(R.string.ui_favorite),
                    modifier = Modifier.size(16.dp), tint = controlAccentColor())
                Spacer(Modifier.width(5.dp))
            }
            Text(item.name, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (large) Spacer(Modifier.height(4.dp))
        Text(
            item.containerName,
            style = subtitleStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LibraryAvatar(item: LibraryItem, cb: LibraryCallbacks, modifier: Modifier) {
    RequestArtwork(item, cb)
    LibraryArtwork(item.coverPath ?: item.bannerPath ?: item.iconPath, item.fallbackIcon, modifier)
}

@Composable
private fun LibraryBanner(item: LibraryItem, cb: LibraryCallbacks, modifier: Modifier, offlineIconSize: Dp) {
    RequestArtwork(item, cb)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (item.bannerPath != null || item.coverPath != null) {
            ArtBackdrop(item.bannerPath, item.coverPath, item.coverIsUser, Modifier.fillMaxSize(), animated = true)
        } else if (item.generatedCoverPath != null) {
            ArtBackdrop(null, item.generatedCoverPath, false, Modifier.fillMaxSize(), animated = true)
            LibraryArtwork(
                item.iconPath,
                item.fallbackIcon,
                Modifier.align(Alignment.Center).size(offlineIconSize).clip(WinZShapes.Small)
            )
        } else {
            IconTile(item.iconPath, item.fallbackIcon, Modifier.fillMaxSize(), iconSize = offlineIconSize)
        }
    }
}

@Composable
private fun RequestArtwork(item: LibraryItem, cb: LibraryCallbacks) {
    LaunchedEffect(item.id, item.coverPath, item.bannerPath) {
        if (item.coverPath == null) cb.onArtworkNeeded(item.shortcutPath, "cover")
        if (item.bannerPath == null) cb.onArtworkNeeded(item.shortcutPath, "banner")
    }
}

@Composable
private fun LibraryArtwork(path: String?, fallback: Bitmap?, modifier: Modifier) {
    // Start from the cached decode when there is one (see LibraryImageCache), so a tile that
    // comes back into view doesn't flash the fallback icon first.
    val key = remember(path) { LibraryImageCache.keyFor(path) }
    val bitmap by produceState(LibraryImageCache.peek(key) ?: fallback, key) {
        value = withContext(Dispatchers.IO) { LibraryImageCache.load(path) } ?: fallback
    }
    if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}

private val LibraryPreviewActionHeight = 42.dp

@Composable
private fun LibraryActionLabel(text: String, fontWeight: FontWeight? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun LibraryPlayButton(item: LibraryItem, cb: LibraryCallbacks, showLabel: Boolean = false) {
    val label = stringResource(R.string.ui_play)
    Surface(
        onClick = { cb.onRun(item.shortcutPath) },
        shape = WinZShapes.Small,
        color = controlAccentColor(),
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Row(
            modifier = if (showLabel) {
                Modifier.heightIn(min = LibraryPreviewActionHeight).padding(horizontal = 14.dp)
            } else {
                Modifier.size(38.dp)
            },
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(TablerIcons.PlayerPlayAccent, if (showLabel) null else label, modifier = Modifier.size(22.dp))
            if (showLabel) LibraryActionLabel(label, FontWeight.Bold)
        }
    }
}

@Composable
private fun LibraryMenuButton(item: LibraryItem, cb: LibraryCallbacks, onArtwork: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
        Box(
            Modifier.size(29.dp).clip(WinZShapes.Small)
                .background(if (onArtwork) Color.Black.copy(alpha = .55f) else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                TablerIcons.DotsVertical, stringResource(R.string.ui_more_options),
                tint = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
        }
    }
    if (open) LibraryItemMenu(item, cb) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryActionSheet(
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        dragHandle = {
            Surface(
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp).size(width = 36.dp, height = 4.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .42f)
            ) {}
        }
    ) {
        DialogSystemBarsPolicy()
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = if (landscape) 920.dp else 760.dp)
                // Scrolls if the actions don't fit a short landscape screen.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (landscape) 22.dp else 16.dp)
                .padding(bottom = if (landscape) 10.dp else 24.dp)
                .align(Alignment.CenterHorizontally),
            content = content
        )
    }
}

@Composable
internal fun LibraryItemMenu(item: LibraryItem, cb: LibraryCallbacks, close: () -> Unit) {
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    LibraryActionSheet(close) {
        Text(
            item.name,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        androidx.compose.material3.HorizontalDivider(
            thickness = .5.dp, color = dividerColor()
        )
        val favoriteLabel = if (item.favorite) stringResource(R.string.ui_unfavorite) else stringResource(R.string.ui_favorite)
        val actions = listOf(
            Triple(TablerIcons.Settings, stringResource(R.string.ui_configure), LibraryComposeHost.ACTION_SETTINGS),
            Triple(if (item.favorite) TablerIcons.StarFilled else TablerIcons.Star, favoriteLabel, LibraryComposeHost.ACTION_FAVORITE),
            Triple(TablerIcons.Photo, stringResource(R.string.ui_artwork), LibraryComposeHost.ACTION_ICON),
            Triple(TablerIcons.Home, stringResource(R.string.ui_home_screen), LibraryComposeHost.ACTION_HOME),
            Triple(TablerIcons.Copy, stringResource(R.string.ui_clone), LibraryComposeHost.ACTION_CLONE),
            Triple(TablerIcons.Upload, stringResource(R.string.ui_export), LibraryComposeHost.ACTION_EXPORT),
            Triple(TablerIcons.Trash, stringResource(R.string.ui_remove_from_library), LibraryComposeHost.ACTION_REMOVE)
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (landscape && maxWidth.value / LocalDensity.current.fontScale >= 540f) 3 else 1
            Column {
                actions.chunked(columns).forEachIndexed { index, group ->
                    if (index > 0 && columns == 1) PreferenceDivider(withIcon = false)
                    Row(Modifier.fillMaxWidth().padding(top = if (columns == 1) 0.dp else 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { (icon, label, action) ->
                            LibraryActionTile(icon, label, Modifier.weight(1f),
                                destructive = action == LibraryComposeHost.ACTION_REMOVE,
                                horizontal = columns > 1, flat = columns == 1,
                                maxLines = if (columns == 1) Int.MAX_VALUE else 2) {
                                close()
                                cb.onAction(item.shortcutPath, action)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryActionTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    destructive: Boolean = false,
    horizontal: Boolean = false,
    primary: Boolean = false,
    maxLines: Int = 2,
    flat: Boolean = false,
    click: () -> Unit
) {
    val tint = when {
        primary -> MaterialTheme.colorScheme.onPrimary
        destructive -> destructiveListColor()
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = click,
        modifier = modifier,
        shape = WinZShapes.Medium,
        color = when {
            flat -> Color.Transparent
            primary -> controlAccentColor()
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .42f)
        },
        border = if (primary || flat) null else preferenceEdge()
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(
                horizontal = if (horizontal) 13.dp else 12.dp,
                vertical = if (horizontal) 9.dp else 10.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (primary) Arrangement.Center else Arrangement.Start
        ) {
            Icon(icon, null, modifier = Modifier.size(if (horizontal) 21.dp else 23.dp),
                tint = if (destructive || primary) tint else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(9.dp))
            Text(
                label,
                style = if (horizontal) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                color = tint,
                fontWeight = if (primary) FontWeight.SemiBold else null,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// Compact search field shared by both Library headers: 44dp tall so it fits the header band
// (a Material OutlinedTextField is at least 56dp).
@Composable
private fun LibrarySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    active: Boolean,
    focusOnOpen: Boolean,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focusOnOpen) {
        if (focusOnOpen) {
            // Let the header finish its cross-fade before the keyboard can resize the viewport.
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    WinZSearchField(query, onQueryChange, stringResource(R.string.ui_search_games),
        modifier.focusRequester(focusRequester), active)
}
