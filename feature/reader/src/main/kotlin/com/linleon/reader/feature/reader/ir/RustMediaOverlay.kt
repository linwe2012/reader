package com.linleon.reader.feature.reader.ir

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.model.BookIrBinaryCodec
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrInline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

data class RustZoomedImage(
    val resourcePath: String,
    val caption: String = "",
    val previewBitmap: Bitmap? = null,
)

internal enum class RustPinchSettleMode {
    NONE,
    EXPAND_TO_VIEWER,
    RETURN_TO_INLINE,
}

internal data class RustInlinePinchSession(
    val key: Long,
    val resourcePath: String,
    val previewBitmap: Bitmap,
    val sourceRectPx: Rect,
    val scale: Float = 1f,
    val offset: Offset = Offset.Zero,
    val settleMode: RustPinchSettleMode = RustPinchSettleMode.NONE,
)

data class RustFootnotePreviewBlock(
    val text: String,
    val isHeading: Boolean = false,
    val isQuote: Boolean = false,
    val isCode: Boolean = false,
)

data class RustFootnotePreviewData(
    val label: String,
    val blocks: List<RustFootnotePreviewBlock>,
    val targetChapterIndex: Int? = null,
)

@Composable
internal fun RustImageZoomDialog(
    image: RustZoomedImage,
    bookHandle: Long,
    onDismiss: () -> Unit,
) {
    var fullBitmap by remember(image.resourcePath, bookHandle) {
        mutableStateOf(image.previewBitmap)
    }
    LaunchedEffect(image.resourcePath, bookHandle) {
        if (bookHandle > 0L && image.resourcePath.isNotBlank()) {
            val decoded =
                withContext(Dispatchers.IO) {
                    val bytes = NativeBookIrBridge.nativeLoadResource(bookHandle, image.resourcePath)
                    if (bytes != null && bytes.isNotEmpty()) {
                        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                    } else {
                        null
                    }
                }
            if (decoded != null) {
                fullBitmap = decoded
            }
        }
    }

    var scale by remember(image.resourcePath) { mutableFloatStateOf(1f) }
    var panOffset by remember(image.resourcePath) { mutableStateOf(Offset.Zero) }

    // material-schema-ignore: fullscreen-lightbox
    Dialog(
        onDismissRequest = onDismiss,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .pointerInput(image.resourcePath) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            panOffset =
                                if (nextScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    panOffset + pan
                                }
                        }
                    }.pointerInput(image.resourcePath) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                            onTap = {
                                if (scale <= 1.05f) {
                                    onDismiss()
                                }
                            },
                        )
                    },
            contentAlignment = Alignment.Center,
        ) {
            val bmp = fullBitmap
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = image.caption.ifBlank { null },
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = panOffset.x,
                                translationY = panOffset.y,
                            ),
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 40.dp, end = 16.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape),
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = stringResource(UiR.string.action_close),
                    tint = Color.White,
                )
            }

            if (image.caption.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 20.dp, vertical = 32.dp),
                ) {
                    Text(
                        text = image.caption,
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun RustInlinePinchOverlay(
    session: RustInlinePinchSession,
    containerSize: IntSize,
    onExpandToViewer: (RustZoomedImage) -> Unit,
    onClearSession: (Long) -> Unit,
) {
    val density = LocalDensity.current
    val liveScrimAlpha = ((session.scale - 1f) / 1.15f).coerceIn(0f, 0.94f)
    val animScale = remember(session.key) { Animatable(session.scale) }
    val animOffsetX = remember(session.key) { Animatable(session.offset.x) }
    val animOffsetY = remember(session.key) { Animatable(session.offset.y) }
    val animScrimAlpha = remember(session.key) { Animatable(liveScrimAlpha) }
    var isAnimatingSettle by remember(session.key) { mutableStateOf(false) }
    val latestOnExpand by rememberUpdatedState(onExpandToViewer)
    val latestOnClear by rememberUpdatedState(onClearSession)

    LaunchedEffect(session.key, session.settleMode) {
        if (session.settleMode == RustPinchSettleMode.NONE) {
            isAnimatingSettle = false
            return@LaunchedEffect
        }
        animScale.snapTo(session.scale)
        animOffsetX.snapTo(session.offset.x)
        animOffsetY.snapTo(session.offset.y)
        animScrimAlpha.snapTo(liveScrimAlpha)
        isAnimatingSettle = true
        when (session.settleMode) {
            RustPinchSettleMode.EXPAND_TO_VIEWER -> {
                val targetScale =
                    if (session.sourceRectPx.width > 1f && containerSize.width > 0) {
                        (containerSize.width.toFloat() / session.sourceRectPx.width).coerceIn(1.2f, 3.5f)
                    } else {
                        1.8f
                    }
                val targetDx = containerSize.width * 0.5f - session.sourceRectPx.center.x
                val targetDy = containerSize.height * 0.5f - session.sourceRectPx.center.y
                val spec = tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)
                coroutineScope {
                    launch { animScale.animateTo(targetScale, spec) }
                    launch { animOffsetX.animateTo(targetDx, spec) }
                    launch { animOffsetY.animateTo(targetDy, spec) }
                    launch { animScrimAlpha.animateTo(0.94f, spec) }
                }
                latestOnExpand(
                    RustZoomedImage(
                        resourcePath = session.resourcePath,
                        previewBitmap = session.previewBitmap,
                    ),
                )
                latestOnClear(session.key)
            }
            RustPinchSettleMode.RETURN_TO_INLINE -> {
                val springSpec =
                    spring<Float>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    )
                coroutineScope {
                    launch { animScale.animateTo(1f, springSpec) }
                    launch { animOffsetX.animateTo(0f, springSpec) }
                    launch { animOffsetY.animateTo(0f, springSpec) }
                    launch { animScrimAlpha.animateTo(0f, springSpec) }
                }
                latestOnClear(session.key)
            }
            RustPinchSettleMode.NONE -> Unit
        }
    }

    val displayScale = if (isAnimatingSettle) animScale.value else session.scale
    val displayOffsetX = if (isAnimatingSettle) animOffsetX.value else session.offset.x
    val displayOffsetY = if (isAnimatingSettle) animOffsetY.value else session.offset.y
    val displayScrimAlpha = if (isAnimatingSettle) animScrimAlpha.value else liveScrimAlpha
    val widthDp = with(density) { session.sourceRectPx.width.toDp() }
    val heightDp = with(density) { session.sourceRectPx.height.toDp() }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .zIndex(20f)
                .background(Color.Black.copy(alpha = displayScrimAlpha)),
    ) {
        if (!session.previewBitmap.isRecycled) {
            Image(
                bitmap = session.previewBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier =
                    Modifier
                        .offset {
                            IntOffset(
                                x = session.sourceRectPx.left.roundToInt(),
                                y = session.sourceRectPx.top.roundToInt(),
                            )
                        }.size(width = widthDp, height = heightDp)
                        .graphicsLayer(
                            scaleX = displayScale,
                            scaleY = displayScale,
                            translationX = displayOffsetX,
                            translationY = displayOffsetY,
                        ),
            )
        }
    }
}

@Composable
internal fun RustEmbeddedMediaOverlay(
    displayList: RustDisplayList,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    bookHandle: Long,
    textColor: Color,
    accentColor: Color,
    surfaceColor: Color,
    modifier: Modifier = Modifier,
) {
    val cards = remember(displayList) { displayList.extractMediaCards() }
    if (cards.isEmpty() || displayList.widthPx <= 0f || displayList.heightPx <= 0f) return
    val scaleX = viewportWidthPx / displayList.widthPx
    val scaleY = viewportHeightPx / displayList.heightPx
    val density = LocalDensity.current

    Box(modifier = modifier.fillMaxSize()) {
        cards.forEach { card ->
            val leftPx = (card.x * scaleX).roundToInt()
            val topPx = (card.y * scaleY).roundToInt()
            val widthDp = with(density) { (card.w * scaleX).coerceAtLeast(120f).toDp() }
            val heightDp = with(density) { (card.h * scaleY).coerceAtLeast(48f).toDp() }
            RustEmbeddedMediaCard(
                card = card,
                bookHandle = bookHandle,
                textColor = textColor,
                accentColor = accentColor,
                surfaceColor = surfaceColor,
                modifier =
                    Modifier
                        .offset { IntOffset(leftPx, topPx) }
                        .size(width = widthDp, height = heightDp),
            )
        }
    }
}

@Composable
private fun RustEmbeddedMediaCard(
    card: RustMediaCardTarget,
    bookHandle: Long,
    textColor: Color,
    accentColor: Color,
    surfaceColor: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var isPlaying by remember(card.resourcePath) { mutableStateOf(false) }
    var mediaPlayer by remember(card.resourcePath) { mutableStateOf<MediaPlayer?>(null) }
    var tempFile by remember(card.resourcePath) { mutableStateOf<File?>(null) }
    var loadError by remember(card.resourcePath) { mutableStateOf(false) }
    var pendingToggle by remember(card.resourcePath) { mutableStateOf(false) }

    DisposableEffect(card.resourcePath) {
        onDispose {
            runCatching { mediaPlayer?.stop() }
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { tempFile?.delete() }
            tempFile = null
        }
    }

    LaunchedEffect(pendingToggle) {
        if (!pendingToggle) return@LaunchedEffect
        pendingToggle = false
        if (card.isVideo) {
            val file =
                tempFile
                    ?: withContext(Dispatchers.IO) {
                        val bytes = NativeBookIrBridge.nativeLoadResource(bookHandle, card.resourcePath)
                        if (bytes == null || bytes.isEmpty()) return@withContext null
                        val ext = card.resourcePath.substringAfterLast('.', "mp4").take(8)
                        val out = File(context.cacheDir, "rust_media_${card.resourcePath.hashCode()}.$ext")
                        out.writeBytes(bytes)
                        out
                    }
            if (file == null) {
                loadError = true
                return@LaunchedEffect
            }
            tempFile = file
            runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent =
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "video/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                context.startActivity(intent)
            }.onFailure { loadError = true }
            return@LaunchedEffect
        }

        val existing = mediaPlayer
        if (existing != null) {
            if (isPlaying) {
                runCatching { existing.pause() }
                isPlaying = false
            } else {
                runCatching { existing.start() }
                isPlaying = true
            }
            return@LaunchedEffect
        }

        val file =
            withContext(Dispatchers.IO) {
                val bytes = NativeBookIrBridge.nativeLoadResource(bookHandle, card.resourcePath)
                if (bytes == null || bytes.isEmpty()) return@withContext null
                val ext = card.resourcePath.substringAfterLast('.', "mp3").take(8)
                val out = File(context.cacheDir, "rust_audio_${card.resourcePath.hashCode()}.$ext")
                out.writeBytes(bytes)
                out
            }
        if (file == null) {
            loadError = true
            return@LaunchedEffect
        }
        tempFile = file
        val player =
            runCatching {
                MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    setOnCompletionListener { isPlaying = false }
                    prepare()
                    start()
                }
            }.getOrNull()
        if (player == null) {
            loadError = true
        } else {
            mediaPlayer = player
            isPlaying = true
        }
    }

    val displayLabel =
        card.label
            .removePrefix("[Audio:")
            .removePrefix("[Video:")
            .removeSuffix("]")
            .trim()
            .ifBlank { card.resourcePath.substringAfterLast('/') }

    Surface(
        onClick = { pendingToggle = true },
        shape = RoundedCornerShape(12.dp),
        color = surfaceColor.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = modifier,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .background(accentColor.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector =
                        when {
                            card.isVideo -> Lucide.Film
                            isPlaying -> Lucide.Pause
                            else -> Lucide.Play
                        },
                    contentDescription = displayLabel,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        when {
                            loadError -> card.resourcePath.substringAfterLast('/')
                            card.isVideo -> "Video"
                            isPlaying -> "Playing audio"
                            else -> "Audio"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.65f),
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = if (card.isVideo) Lucide.Play else Lucide.Volume2,
                contentDescription = null,
                tint = textColor.copy(alpha = 0.45f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun RustFootnotePreviewPopup(
    preview: RustFootnotePreviewData,
    backgroundColor: Color,
    textColor: Color,
    accentColor: Color,
    onDismiss: () -> Unit,
    onJumpToTarget: ((Int) -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = backgroundColor,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, textColor.copy(alpha = 0.14f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = preview.label.ifBlank { "Note" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = stringResource(UiR.string.action_close),
                            tint = textColor.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = textColor.copy(alpha = 0.12f),
                )
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    preview.blocks.forEach { block ->
                        when {
                            block.isHeading -> {
                                Text(
                                    text = block.text,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = textColor,
                                )
                            }
                            block.isQuote -> {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .width(3.dp)
                                                .height(20.dp)
                                                .background(accentColor.copy(alpha = 0.6f)),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = block.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontStyle = FontStyle.Italic,
                                        color = textColor.copy(alpha = 0.85f),
                                        lineHeight = 22.sp,
                                    )
                                }
                            }
                            block.isCode -> {
                                Surface(
                                    color = textColor.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = block.text,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textColor,
                                        modifier = Modifier.padding(8.dp),
                                    )
                                }
                            }
                            else -> {
                                Text(
                                    text = block.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = textColor,
                                    lineHeight = 22.sp,
                                )
                            }
                        }
                    }
                }
                val targetCh = preview.targetChapterIndex
                if (targetCh != null && onJumpToTarget != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onJumpToTarget(targetCh)
                            },
                        ) {
                            Text(
                                text = stringResource(UiR.string.reader_footnote_go_to),
                                color = accentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun resolveRustFootnotePreview(
    bookHandle: Long,
    currentChapterIndex: Int,
    href: String,
    fallbackText: String,
): RustFootnotePreviewData? {
    if (href.startsWith("txtnote:inline:")) {
        val noteBody = href.removePrefix("txtnote:inline:").trim().ifBlank { fallbackText.trim() }
        if (noteBody.isBlank()) return null
        return RustFootnotePreviewData(
            label = fallbackText.trim().ifBlank { "Note" },
            blocks = listOf(RustFootnotePreviewBlock(text = noteBody)),
            targetChapterIndex = null,
        )
    }

    val (targetChapter, anchorId) =
        when {
            href.startsWith("reader://chapter/") -> {
                val rest = href.removePrefix("reader://chapter/")
                val chPart = rest.substringBefore('#')
                val anchor = rest.substringAfter('#', "")
                (chPart.toIntOrNull() ?: currentChapterIndex) to anchor
            }
            href.startsWith("txtnote:") -> {
                currentChapterIndex to href.removePrefix("txtnote:").trim()
            }
            href.startsWith("#") -> {
                currentChapterIndex to href.removePrefix("#").trim()
            }
            else -> return null
        }

    if (bookHandle > 0L && targetChapter >= 0 && anchorId.isNotBlank()) {
        val chapterBytes = NativeBookIrBridge.nativeLoadChapter(bookHandle, targetChapter, 0)
        val chapter =
            chapterBytes?.let {
                BookIrBinaryCodec.decodeChapterFull(it, 0).getOrNull()?.chapter
            }
        if (chapter != null) {
            val foundIdx =
                chapter.blocks.indexOfFirst { block ->
                    val blockId =
                        when (block) {
                            is IrBlock.Footnote -> block.id
                            is IrBlock.Paragraph -> block.id
                            is IrBlock.Heading -> block.id
                            is IrBlock.BlockQuote -> block.id
                            is IrBlock.ListItem -> block.id
                            is IrBlock.CodeBlock -> block.id
                            else -> ""
                        }
                    blockId == anchorId ||
                        (block is IrBlock.Footnote && block.label.equals(anchorId, ignoreCase = true))
                }
            if (foundIdx >= 0) {
                val blocks =
                    chapter.blocks
                        .drop(foundIdx)
                        .take(3)
                        .mapNotNull { irBlockToPreviewBlock(it) }
                if (blocks.isNotEmpty()) {
                    val found = chapter.blocks[foundIdx]
                    val label =
                        (found as? IrBlock.Footnote)
                            ?.label
                            ?.ifBlank { anchorId }
                            ?: fallbackText.trim().ifBlank { anchorId }
                    return RustFootnotePreviewData(
                        label = label,
                        blocks = blocks,
                        targetChapterIndex = targetChapter,
                    )
                }
            }
        }
    }

    val fallback = fallbackText.trim().ifBlank { anchorId }
    if (fallback.isBlank()) return null
    return RustFootnotePreviewData(
        label = fallback,
        blocks = listOf(RustFootnotePreviewBlock(text = fallback)),
        targetChapterIndex = targetChapter.takeIf { it >= 0 && it != currentChapterIndex },
    )
}

private fun irBlockToPreviewBlock(block: IrBlock): RustFootnotePreviewBlock? =
    when (block) {
        is IrBlock.Footnote -> {
            val t = irInlinesPlainText(block.inlines)
            if (t.isBlank()) null else RustFootnotePreviewBlock(text = t)
        }
        is IrBlock.Paragraph -> {
            val t = irInlinesPlainText(block.inlines)
            if (t.isBlank()) null else RustFootnotePreviewBlock(text = t)
        }
        is IrBlock.Heading -> {
            val t = irInlinesPlainText(block.inlines)
            if (t.isBlank()) null else RustFootnotePreviewBlock(text = t, isHeading = true)
        }
        is IrBlock.BlockQuote -> {
            val t = irInlinesPlainText(block.inlines)
            if (t.isBlank()) null else RustFootnotePreviewBlock(text = t, isQuote = true)
        }
        is IrBlock.ListItem -> {
            val t = irInlinesPlainText(block.inlines)
            if (t.isBlank()) null else RustFootnotePreviewBlock(text = "${block.marker} $t".trim())
        }
        is IrBlock.CodeBlock -> {
            val t = block.code.trim()
            if (t.isBlank()) null else RustFootnotePreviewBlock(text = t, isCode = true)
        }
        else -> null
    }

private fun irInlinesPlainText(inlines: List<IrInline>): String =
    buildString {
        inlines.forEach { inl ->
            when (inl) {
                is IrInline.Text -> append(inl.text)
                is IrInline.Link -> append(inl.text)
                is IrInline.InternalLink -> append(inl.text)
                is IrInline.Ruby -> append(inl.base)
                is IrInline.Math -> append(inl.source)
                is IrInline.InlineImage -> append(inl.alt)
                IrInline.LineBreak -> append('\n')
            }
        }
    }.trim()
