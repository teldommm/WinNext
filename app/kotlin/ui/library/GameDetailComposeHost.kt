package ui.library

import ui.theme.rowDp
import ui.theme.preferenceEdge
import ui.theme.PreferenceDivider
import ui.theme.PreferenceGroup
import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.resources.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.KeepLandscapeChromeHidden
import ui.shell.MainActivity
import ui.theme.OnArtwork
import ui.theme.TablerIcons
import ui.theme.ThemeManager
import ui.theme.ThemeType
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.theme.destructiveListColor
import ui.theme.tabularNumbers

interface GameDetailCallbacks {
    fun onBack()
    fun onPlay()
    fun onConfigure()
    fun onArguments()
    fun onSaves()
    fun onFavorite(favorite: Boolean): Boolean
    // Both removals ask for confirmation themselves (ThemedAlertHost, like every other dialog).
    fun onRemove()
    // Home-screen icon: pin it (the launcher asks), or switch the pinned one off.
    fun onPinHome()
    fun onUnpinHome()
}

// The game detail screen. Opened by MainShell as a detail entry through GameDetailRoute
// (GameDetailRoute.kt); onBack pops it.
@Composable
internal fun GameDetailScreen(
    title: String,
    subtitle: String,
    bannerPath: String?,
    coverPath: String?,
    coverIsUser: Boolean,
    showOfflineIcon: Boolean,
    offlineIcon: Bitmap?,
    fallback: Bitmap?,
    initialFavorite: Boolean,
    stats: GameStats,
    homePinned: Boolean,
    callbacks: GameDetailCallbacks
) {
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val activity = LocalContext.current as? MainActivity

    // Fullscreen is kept by the shell's tabs; the native Toolbar this screen used in portrait
    // (title + up arrow) is gone — portrait now has the same on-artwork back button as landscape.
    if (landscape) KeepLandscapeChromeHidden(activity)

    // The Library pager/tiles have usually decoded this banner/cover already (LibraryImageCache),
    // so start from it instead of flashing the exe icon first.
    // Banner when there is one, else the (portrait) cover. There is no icon fallback here on
    // purpose: an exe icon cropped over the whole header looked broken (see ArtworkViews.kt).
    val artworkPath = bannerPath ?: coverPath
    val coverOnly = bannerPath == null && coverPath != null
    val artworkKey = remember(artworkPath) { LibraryImageCache.keyFor(artworkPath) }
    val artwork by produceState<Bitmap?>(LibraryImageCache.peek(artworkKey), artworkKey) {
        value = withContext(Dispatchers.IO) { LibraryImageCache.load(artworkPath) }
    }
    var favorite by remember(initialFavorite) { mutableStateOf(initialFavorite) }
    val toggle = {
        val next = !favorite
        if (callbacks.onFavorite(next)) favorite = next
    }
    val configureLabel = stringResource(R.string.ui_configure)
    val configure = DetailActionItem(TablerIcons.Settings, configureLabel, configureLabel, callbacks::onConfigure)
    val enterContainer = DetailActionItem(
        TablerIcons.Server,
        stringResource(R.string.ui_container),
        stringResource(R.string.ui_enter_container),
        callbacks::onArguments
    )
    val firstActions = if (landscape) listOf(enterContainer, configure) else listOf(configure, enterContainer)
    val items = firstActions + listOf(
        DetailActionItem(TablerIcons.CloudUpload, stringResource(R.string.ui_backup), stringResource(R.string.ui_backup), callbacks::onSaves),
        DetailActionItem(
            TablerIcons.Home,
            if (homePinned) stringResource(R.string.ui_unpin) else stringResource(R.string.ui_home),
            stringResource(if (homePinned) R.string.ui_remove_from_home else R.string.ui_add_to_home),
            // The route asks "Remove ...?" with the app's standard confirm dialog before unpinning.
            if (homePinned) callbacks::onUnpinHome else callbacks::onPinHome,
            accent = homePinned
        ),
        DetailActionItem(TablerIcons.Trash, stringResource(R.string.remove), stringResource(R.string.remove), callbacks::onRemove, destructive = true)
    )
    if (landscape) LandscapeDetail(title, subtitle, artwork, artworkKey, coverOnly, coverIsUser, favorite, stats, items, callbacks, toggle)
    else PortraitDetail(
        title, subtitle, artwork, artworkKey, coverOnly, coverIsUser, showOfflineIcon,
        offlineIcon, fallback, favorite, stats, items, callbacks, toggle
    )
}

@Composable
private fun LandscapeDetail(
    title: String,
    subtitle: String,
    artwork: Bitmap?,
    artworkKey: String?,
    coverOnly: Boolean,
    coverIsUser: Boolean,
    favorite: Boolean,
    stats: GameStats,
    items: List<DetailActionItem>,
    callbacks: GameDetailCallbacks,
    toggleFavorite: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val artAlpha by animateFloatAsState(if (artwork != null) 1f else 0f, tween(420), label = "detailArt")
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = artAlpha }) {
            if (artwork != null) {
                DetailArtwork(artwork, artworkKey, coverOnly, coverIsUser, showPoster = false)
                if (coverIsUser && !usesAsBackground(artwork, coverOnly, coverIsUser)) {
                    val ratio = (artwork.width.toFloat() / artwork.height).coerceIn(0.5f, 1.29f)
                    val posterWidth = min(maxHeight * 0.68f * ratio, maxWidth * 0.36f)
                    Image(
                        artwork.asImageBitmap(), null,
                        Modifier.align(Alignment.CenterEnd)
                            .padding(end = maxWidth * 0.10f)
                            .width(posterWidth)
                            .aspectRatio(ratio)
                            .kenBurns(amplitude = 0.04f, periodMs = 18_000, pan = 0f, phase = 0.5f)
                            .clip(WinZShapes.Small),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }

        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Color(0xE6110E19),
            0.48f to Color(0x82110E19),
            0.78f to Color.Transparent
        )))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0x60110E19),
            0.36f to Color.Transparent,
            0.70f to Color(0x5E110E19),
            1f to Color(0xF2110E19)
        )))

        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val compact = maxHeight < 400.dp
            val side = if (compact) 24.dp else 36.dp
            val top = if (compact) 10.dp else 16.dp
            val bottom = if (compact) 12.dp else 28.dp
            val plateSize = if (compact) 48.dp else 52.dp
            val playHeight = if (compact) 52.dp else 60.dp
            val headingWidth = maxWidth * 0.58f
            val titleSize = if (compact) 34.sp else (maxWidth.value * 0.057f).coerceIn(42f, 62f).sp
            val statColumns = if (maxWidth < 600.dp || LocalDensity.current.fontScale > 1.25f) 2 else 4

            Column(
                Modifier.align(Alignment.BottomStart)
                    .padding(start = side, end = side, top = top + plateSize + 6.dp, bottom = bottom)
                    .widthIn(max = 900.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 18.dp)
            ) {
                DetailHeading(
                    title, subtitle, titleSize,
                    if (compact) 16.sp else 20.sp,
                    Modifier.widthIn(max = headingWidth)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    DetailPlayButton(
                        onClick = callbacks::onPlay,
                        modifier = Modifier.width(if (compact) 168.dp else 208.dp),
                        minHeight = playHeight
                    )
                    LandscapeDetailMenu(items, playHeight)
                }
                DetailStats(detailStatEntries(stats), columns = statColumns, onArtwork = true)
            }
            ArtPlateButton(callbacks::onBack, Modifier.align(Alignment.TopStart).padding(start = side, top = top), plateSize) {
                Icon(TablerIcons.ArrowLeft, stringResource(R.string.ui_back), Modifier.size(25.dp))
            }
            FavoriteButton(favorite, toggleFavorite, Modifier.align(Alignment.TopEnd).padding(end = side, top = top), plateSize)
        }
    }
}

@Composable
private fun LandscapeDetailMenu(items: List<DetailActionItem>, size: Dp) {
    var expanded by remember { mutableStateOf(false) }
    ArtPlateButton({ expanded = true }, Modifier, size) {
        Icon(TablerIcons.DotsVertical, stringResource(R.string.ui_more_options), Modifier.size(25.dp).rotate(90f))
    }

    if (expanded) {
        LibraryActionSheet(close = { expanded = false }) {
            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.forEachIndexed { index, item ->
                    LibraryActionTile(
                        item.icon,
                        item.listLabel,
                        Modifier.fillMaxWidth(),
                        destructive = item.destructive,
                        horizontal = true,
                        primary = index == 0,
                        maxLines = 2
                    ) {
                        expanded = false
                        item.onClick()
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArtPlateButton(
    onClick: () -> Unit,
    modifier: Modifier,
    size: Dp = 44.dp,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fill = when (ThemeManager.currentTheme()) {
        ThemeType.WHITE -> colors.surface
        ThemeType.BLACK -> colors.surfaceVariant
        ThemeType.AMOLED -> colors.background
    }
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = WinZShapes.Medium,
        color = fill.copy(alpha = 0.06f),
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.16f))
    ) { Box(contentAlignment = Alignment.Center) { content() } }
}

// Favorite star on the same plate as the back arrow; filled and in the accent colour when set.
@Composable
internal fun FavoriteButton(favorite: Boolean, onToggle: () -> Unit, modifier: Modifier, size: Dp = 44.dp) {
    ArtPlateButton(onClick = onToggle, modifier = modifier, size = size) {
        Icon(
            if (favorite) TablerIcons.StarFilled else TablerIcons.Star,
            if (favorite) stringResource(R.string.ui_remove_from_favorites) else stringResource(R.string.ui_add_to_favorites),
            modifier = Modifier.size(24.dp),
            tint = if (favorite) controlAccentColor() else LocalContentColor.current
        )
    }
}

// A wide picture of the user's own is the background itself; anything else that is only a cover
// gets the soft wash with the cover shown in front.
internal fun usesAsBackground(artwork: Bitmap, coverOnly: Boolean, coverIsUser: Boolean): Boolean =
    !coverOnly || (coverIsUser && artwork.width >= artwork.height * 1.3f)

// Same rule from the picture's width / height alone (known before the bitmap is decoded).
internal fun usesAsBackground(ratio: Float, coverOnly: Boolean, coverIsUser: Boolean): Boolean =
    !coverOnly || (coverIsUser && ratio >= 1.3f)

// What the header shows, by where the picture came from (all of it moves only when the screen
// allowed motion: LocalArtworkMotion, the "Animated artwork" setting):
//  - banner or the user's own background: sharp, full-bleed, slowly breathing;
//  - the user's own cover, wide enough (>= 1.3): the same, it is the background itself;
//  - any other cover: a soft colour wash drifting behind, with a portrait poster when requested.
//    In landscape the caller can show a user cover as a separate poster.
//  - the user's own cover keeps its own proportions instead of being cropped to 2:3.
@Composable
private fun DetailArtwork(
    artwork: Bitmap?,
    artworkKey: String?,
    coverOnly: Boolean,
    coverIsUser: Boolean,
    showPoster: Boolean,
    bottomReserve: Dp = 112.dp,
    bannerAlignment: Alignment = Alignment.Center
) {
    if (artwork == null) return
    val image = artwork.asImageBitmap()
    val ratio = artwork.width.toFloat() / artwork.height.toFloat()
    val frameRatio = if (coverIsUser) ratio.coerceIn(0.5f, 1.29f) else 2f / 3f
    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (usesAsBackground(artwork, coverOnly, coverIsUser)) {
            Image(image, null, Modifier.fillMaxSize().kenBurns(), alignment = bannerAlignment, contentScale = ContentScale.Crop)
        } else {
            // The soft wash used to be made right here in composition (a shrink + blur of the
            // full-size picture on the main thread, during the page's entrance). It is shared with
            // the Library's backdrops through SoftArt's cache (same key), so it is usually ready;
            // otherwise it is made off the main thread and drawn once done.
            val soft by produceState(SoftArt.peek(artworkKey), artwork, artworkKey) {
                if (value == null) value = withContext(Dispatchers.Default) { SoftArt.of(artworkKey, artwork) }
            }
            soft?.let { wash ->
                val washImage = remember(wash) { wash.asImageBitmap() }
                Image(
                    washImage,
                    null,
                    Modifier.fillMaxSize().kenBurns(amplitude = 0.12f, periodMs = 26_000, pan = 0.9f),
                    contentScale = ContentScale.Crop
                )
            }
            if (showPoster) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Image(
                        image,
                        null,
                        Modifier
                            .padding(top = 16.dp, bottom = bottomReserve)
                            .fillMaxHeight()
                            .aspectRatio(frameRatio)
                            .kenBurns(amplitude = 0.04f, periodMs = 18_000, pan = 0f, phase = 0.5f)
                            .clip(WinZShapes.Small),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineDetailIcon(icon: Bitmap, bottomReserve: Dp) {
    val image = remember(icon) { icon.asImageBitmap() }
    // Match the size and position used by ExeIconExtractor for generated covers.
    val iconFraction = if (maxOf(icon.width, icon.height) <= 32) 0.40f else 0.72f

    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(
            Modifier
                .padding(top = 16.dp, bottom = bottomReserve)
                .fillMaxHeight()
                .aspectRatio(2f / 3f)
                .kenBurns(amplitude = 0.04f, periodMs = 18_000, pan = 0f, phase = 0.5f)
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height * 0.46f)
                    val radius = size.width * iconFraction * 0.9f
                    val halo = Brush.radialGradient(
                        0.35f to Color.Black.copy(alpha = 0.28f),
                        0.62f to Color.Black.copy(alpha = 0.12f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius
                    )
                    onDrawBehind { drawCircle(halo, radius, center) }
                },
            contentAlignment = Alignment.Center
        ) {
            Image(
                image,
                null,
                Modifier.offset(y = -(maxHeight * 0.04f)).size(maxWidth * iconFraction),
                contentScale = ContentScale.FillBounds
            )
        }
    }
}

@Composable
private fun PortraitDetail(
    title: String,
    subtitle: String,
    artwork: Bitmap?,
    artworkKey: String?,
    coverOnly: Boolean,
    coverIsUser: Boolean,
    showOfflineIcon: Boolean,
    offlineIcon: Bitmap?,
    fallback: Bitmap?,
    favorite: Boolean,
    stats: GameStats,
    items: List<DetailActionItem>,
    callbacks: GameDetailCallbacks,
    toggleFavorite: () -> Unit
) {
    val background = MaterialTheme.colorScheme.background
    BoxWithConstraints(Modifier.fillMaxSize().background(background)) {
        val extraTextHeight = 88.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
        val minArtworkHeight = (maxWidth * 0.78f).coerceIn(224.dp, 460.dp) + extraTextHeight
        val viewportHeight = maxHeight
        val bottomPadding = if (maxWidth >= 600.dp) 54.dp else 18.dp
        Layout(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                if (artwork != null) {
                    val bottomReserve = 78.dp
                    DetailArtwork(
                        artwork, artworkKey, coverOnly, coverIsUser,
                        showPoster = !showOfflineIcon, bottomReserve = bottomReserve,
                        bannerAlignment = BiasAlignment(0.34f, 0f)
                    )
                    if (showOfflineIcon && offlineIcon != null) {
                        OfflineDetailIcon(offlineIcon, bottomReserve)
                    }
                } else if (fallback != null) {
                    IconTile(null, fallback, Modifier.fillMaxSize().padding(bottom = 64.dp))
                }

                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.34f),
                    0.37f to Color.Transparent
                )))
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.25f to background.copy(alpha = 0.58f),
                        0.70f to background.copy(alpha = 0.76f),
                        1f to background
                    )),
                    contentAlignment = Alignment.Center
                ) {
                    DetailHeading(
                        title, subtitle, 36.sp, 15.sp,
                        Modifier.widthIn(max = 720.dp).fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        color = MaterialTheme.colorScheme.onBackground,
                        secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shadow = Shadow(background.copy(alpha = 0.95f), Offset(0f, 2f), 8f)
                    )
                }
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ArtPlateButton(callbacks::onBack, Modifier) {
                        Icon(TablerIcons.ArrowLeft, stringResource(R.string.ui_back), Modifier.size(24.dp))
                    }
                    FavoriteButton(favorite, toggleFavorite, Modifier)
                }
            }
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(start = 18.dp, end = 18.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailStats(detailStatEntries(stats), columns = 2, onArtwork = false)
                DetailPlayButton(callbacks::onPlay, Modifier.fillMaxWidth(), 54.dp)
                if (items.isNotEmpty()) PreferenceGroup {
                    items.forEachIndexed { index, item ->
                        if (index > 0) PreferenceDivider(withIcon = false)
                        DetailAction(item, Modifier.fillMaxWidth())
                    }
                }
            }
        }) { (artworkContent, detailsContent), constraints ->
            // Grow the artwork on tall screens. When the content needs more room, scroll the whole page.
            val details = detailsContent.measure(constraints.copy(minWidth = 0, minHeight = 0))
            val artworkHeight = maxOf(minArtworkHeight.roundToPx(), viewportHeight.roundToPx() - details.height)
            val artwork = artworkContent.measure(Constraints.fixed(constraints.maxWidth, artworkHeight))
            layout(constraints.maxWidth, artwork.height + details.height) {
                artwork.placeRelative(0, 0)
                details.placeRelative((constraints.maxWidth - details.width) / 2, artwork.height)
            }
        }
    }
}

@Composable
private fun DetailHeading(
    title: String,
    subtitle: String,
    titleSize: TextUnit,
    subtitleSize: TextUnit,
    modifier: Modifier,
    color: Color = Color.White,
    secondaryColor: Color = OnArtwork.TextSecondary,
    shadow: Shadow? = Shadow(OnArtwork.TextShadow, Offset(0f, 2f), 6f)
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title, color = color,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = titleSize, lineHeight = titleSize * 1.12f, shadow = shadow
            ),
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle, color = secondaryColor,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = subtitleSize, shadow = shadow),
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DetailPlayButton(onClick: () -> Unit, modifier: Modifier, minHeight: Dp) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = minHeight),
        shape = WinZShapes.Medium,
        colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)
    ) {
        Icon(TablerIcons.PlayerPlayAccent, null, Modifier.size(26.dp))
        Spacer(Modifier.size(6.dp))
        Text(
            stringResource(R.string.ui_play),
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun DetailStats(entries: List<StatEntry>, columns: Int, onArtwork: Boolean) {
    val labelColor = if (onArtwork) OnArtwork.TextSecondary else MaterialTheme.colorScheme.onSurfaceVariant
    val valueColor = if (onArtwork) OnArtwork.Text else MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        entries.chunked(columns).forEach { entriesInRow ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                entriesInRow.forEachIndexed { index, entry ->
                    if (onArtwork) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (index > 0) {
                                Box(Modifier.width(1.dp).height(34.dp).background(OnArtwork.StatsDivider))
                                Spacer(Modifier.width(10.dp))
                            }
                            DetailStatContent(entry, labelColor, valueColor, 20.sp)
                        }
                    } else {
                        Surface(
                            Modifier.weight(1f),
                            shape = WinZShapes.Small,
                            color = MaterialTheme.colorScheme.surface,
                            border = preferenceEdge()
                        ) {
                            Box(Modifier.heightIn(min = rowDp(52, 48)).padding(horizontal = 10.dp, vertical = rowDp(7, 4))) {
                                DetailStatContent(entry, labelColor, valueColor, 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailStatContent(entry: StatEntry, labelColor: Color, valueColor: Color, valueSize: TextUnit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(entry.icon, null, Modifier.size(18.dp), tint = labelColor)
        Column {
            Text(
                entry.label, color = labelColor, style = MaterialTheme.typography.labelMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(
                entry.value, color = valueColor,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = valueSize).tabularNumbers(),
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun DetailAction(item: DetailActionItem, modifier: Modifier) {
    val tint = if (item.destructive) destructiveListColor() else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = item.onClick,
        modifier = modifier,
        color = Color.Transparent,
        contentColor = tint
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = rowDp(54, 48)).padding(horizontal = 14.dp, vertical = rowDp(8, 4)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(item.icon, null, Modifier.size(21.dp),
                tint = if (item.destructive) tint else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(12.dp))
            Text(item.listLabel, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

// Playtime, plays, last launch and size, as dark glass chips (they always sit on the artwork) with

// minValueWidth: the value never gets narrower than this, so a chip whose value arrives late (the
// folder size) does not change the row's width - and with it the row's layout - when it does.
internal class StatEntry(val icon: ImageVector, val label: String, val value: String, val minValueWidth: Dp = 0.dp)

private val SIZE_VALUE_MIN_WIDTH = 60.dp

// Keep all four chips visible while stats load and until the first recorded launch.
@Composable
internal fun detailStatEntries(stats: GameStats): List<StatEntry> {
    val entries = rememberStatEntries(stats, always = true)
    val hasPlayed = stats.lastPlayedMillis > 0L || stats.playCount > 0 || stats.playtimeMillis > 0L
    return if (stats.loaded && hasPlayed) entries else remember(entries) {
        entries.map { StatEntry(it.icon, it.label, "\u2014", it.minValueWidth) }
    }
}

@Composable
internal fun rememberStatEntries(stats: GameStats, always: Boolean = false): List<StatEntry> {
    // Labels resolved here: the remember block below is not a composable context.
    val playtimeLabel = stringResource(R.string.ui_stat_playtime)
    val playsLabel = stringResource(R.string.ui_stat_plays)
    val lastPlayedLabel = stringResource(R.string.ui_stat_last_played)
    val sizeLabel = stringResource(R.string.ui_stat_size)
    return remember(stats, playtimeLabel, always) {
        buildList {
            // always = the landscape page: the chips are drawn even for a game never run (zeros, and
            // a dash for the date); otherwise a chip with nothing to say is left out.
            if (always || stats.playtimeMillis > 0L) add(StatEntry(TablerIcons.Clock, playtimeLabel, if (stats.playtimeMillis > 0L) formatPlaytime(stats.playtimeMillis) else "0m"))
            if (always || stats.playCount > 0) add(StatEntry(TablerIcons.DeviceGamepad2, playsLabel, stats.playCount.toString()))
            if (stats.lastPlayedMillis > 0L) add(StatEntry(TablerIcons.History, lastPlayedLabel, formatLastPlayed(stats.lastPlayedMillis)))
            else if (always) add(StatEntry(TablerIcons.History, lastPlayedLabel, "\u2014"))
            // Size is measured later (or unknown for a broad folder): with always the chip is there
            // from the start, with a dash until the value arrives, so it doesn't pop in.
            if (stats.sizeText != null) add(StatEntry(TablerIcons.Database, sizeLabel, stats.sizeText, SIZE_VALUE_MIN_WIDTH))
            else if (always) add(StatEntry(TablerIcons.Database, sizeLabel, "\u2014", SIZE_VALUE_MIN_WIDTH))
        }
    }
}

internal class DetailActionItem(
    val icon: ImageVector,
    // Caption under the icon in the landscape panel / the row text in the portrait list.
    val label: String,
    val listLabel: String,
    val onClick: () -> Unit,
    val destructive: Boolean = false,
    val accent: Boolean = false
)
