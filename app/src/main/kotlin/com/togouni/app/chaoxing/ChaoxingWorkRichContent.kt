package com.togouni.app.chaoxing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.togouni.app.ToGoUniApplication
import com.togouni.core.model.ChaoxingRichSegment
import com.togouni.core.model.ChaoxingWorkOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private sealed interface WorkRichRun {
  data class InlineParagraph(val segments: List<ChaoxingRichSegment>) : WorkRichRun
  data class BlockImage(val imageUrl: String) : WorkRichRun
}

/**
 * Hybrid inline-formula + block-diagram renderer for Chaoxing stems and choice options ("文字夹图片").
 *
 * - Small formula/symbol PNGs (`height <= 120 && width <= 420`) sit directly inline inside the
 *   paragraph text flow via [InlineTextContent] on a crisp white pill backdrop (readable in Dark Mode).
 * - Larger figures/screenshots break out as proportionate [WorkRemoteImage] cards in exact reading order.
 */
@Composable
internal fun WorkRichContent(
  segments: List<ChaoxingRichSegment>,
  fallbackText: String,
  fallbackImages: List<String> = emptyList(),
  textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
  textColor: Color = LocalContentColor.current,
  compactImages: Boolean = false,
  enableImageTapZoom: Boolean = true,
  modifier: Modifier = Modifier,
) {
  val effectiveSegments = remember(segments, fallbackText, fallbackImages) {
    if (segments.isNotEmpty()) {
      val seenImgs = segments.filter { it.isImage }.map { it.imageUrl }.toSet()
      val extra = fallbackImages.filterNot { it in seenImgs }.map { ChaoxingRichSegment(imageUrl = it) }
      if (extra.isEmpty()) segments else segments + extra
    } else {
      buildList {
        if (fallbackText.isNotBlank()) add(ChaoxingRichSegment(text = fallbackText))
        fallbackImages.distinct().forEach { add(ChaoxingRichSegment(imageUrl = it)) }
      }
    }
  }

  val imageUrls = remember(effectiveSegments) {
    effectiveSegments.filter { it.isImage }.map { it.imageUrl }.distinct()
  }
  val hasAnyText = remember(effectiveSegments) {
    effectiveSegments.any { !it.isImage && it.text.isNotBlank() }
  }

  val appContext = LocalContext.current.applicationContext
  val appContainer = remember(appContext) { (appContext as? ToGoUniApplication)?.container }
  val decodedMap = remember(imageUrls) {
    mutableStateMapOf<String, DecodedWorkImage>().apply {
      imageUrls.forEach { url -> WORK_IMAGE_MEMORY_CACHE.get(url)?.let { put(url, it) } }
    }
  }
  val failedSet = remember(imageUrls) { mutableStateMapOf<String, Boolean>() }
  var activeLightboxImage by remember { mutableStateOf<DecodedWorkImage?>(null) }

  LaunchedEffect(imageUrls) {
    val uncached = imageUrls.filter { !decodedMap.containsKey(it) && failedSet[it] != true }
    if (uncached.isEmpty()) return@LaunchedEffect
    val gate = Semaphore(4)
    val results = withContext(Dispatchers.IO) {
      coroutineScope {
        uncached.map { url ->
          async {
            gate.withPermit {
              url to fetchHighResWorkImage(
                imageUrl = url,
                httpClient = appContainer?.chaoxingHttpClient,
                cookieStore = appContainer?.chaoxingCookieStore,
              )
            }
          }
        }.awaitAll()
      }
    }
    results.forEach { (url, img) ->
      if (img != null) {
        decodedMap[url] = img
        failedSet.remove(url)
      } else {
        failedSet[url] = true
      }
    }
  }

  // Partition into alternating inline text+formula paragraphs and full/medium block image cards
  val runs = remember(effectiveSegments, decodedMap.toMap(), failedSet.toMap(), hasAnyText) {
    val out = ArrayList<WorkRichRun>()
    val currentInline = ArrayList<ChaoxingRichSegment>()

    fun flushInline() {
      if (currentInline.isNotEmpty()) {
        out.add(WorkRichRun.InlineParagraph(currentInline.toList()))
        currentInline.clear()
      }
    }

    effectiveSegments.forEachIndexed { idx, seg ->
      if (!seg.isImage) {
        if (seg.text.isNotEmpty()) {
          currentInline.add(seg)
        }
      } else {
        val img = decodedMap[seg.imageUrl]
        val isFailed = failedSet[seg.imageUrl] == true
        val hasInlineNeighbor = hasAnyText && (
          currentInline.any { !it.isImage && it.text.isNotBlank() && !it.text.endsWith("\n") } ||
            effectiveSegments.getOrNull(idx + 1)?.let { !it.isImage && it.text.isNotBlank() && !it.text.startsWith("\n") } == true
          )
        val shouldRenderInline = when {
          !hasAnyText -> false
          img != null -> img.isInlineFormulaSized
          isFailed -> false
          else -> hasInlineNeighbor
        }
        if (shouldRenderInline) {
          currentInline.add(seg)
        } else {
          flushInline()
          out.add(WorkRichRun.BlockImage(seg.imageUrl))
        }
      }
    }
    flushInline()
    out
  }

  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(if (compactImages) 6.dp else 8.dp),
  ) {
    runs.forEach { run ->
      when (run) {
        is WorkRichRun.BlockImage -> {
          WorkRemoteImage(
            imageUrl = run.imageUrl,
            compact = compactImages,
            enableTapZoom = enableImageTapZoom,
          )
        }
        is WorkRichRun.InlineParagraph -> {
          val inlineContentMap = LinkedHashMap<String, InlineTextContent>()
          val annotated = buildAnnotatedString {
            run.segments.forEachIndexed { segIdx, seg ->
              if (!seg.isImage) {
                append(seg.text)
              } else {
                val img = decodedMap[seg.imageUrl]
                if (img != null && img.isBrokenPixel) return@forEachIndexed
                val tokenId = "img_$segIdx"
                if (img != null) {
                  val baseHeightSp = (img.height / 1.8f).coerceIn(20f, if (compactImages) 38f else 46f)
                  val aspect = img.width.toFloat() / img.height.coerceAtLeast(1).toFloat()
                  val maxWidthSp = if (compactImages) 180f else 240f
                  val rawWidthSp = baseHeightSp * aspect
                  val (finalWSp, finalHSp) = if (rawWidthSp > maxWidthSp) {
                    maxWidthSp to (maxWidthSp / aspect).coerceAtLeast(14f)
                  } else {
                    rawWidthSp.coerceAtLeast(16f) to baseHeightSp
                  }
                  inlineContentMap[tokenId] = InlineTextContent(
                    placeholder = Placeholder(
                      width = (finalWSp + 6f).sp,
                      height = (finalHSp + 4f).sp,
                      placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                    ),
                  ) {
                    Surface(
                      shape = RoundedCornerShape(4.dp),
                      color = Color.White,
                      contentColor = Color.Black,
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 2.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .let { m ->
                          if (enableImageTapZoom) m.clickable { activeLightboxImage = img } else m
                        },
                    ) {
                      Image(
                        bitmap = img.bitmap,
                        contentDescription = "公式图片",
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                          .fillMaxSize()
                          .padding(horizontal = 2.dp, vertical = 1.dp),
                      )
                    }
                  }
                  appendInlineContent(tokenId, "[图]")
                } else {
                  inlineContentMap[tokenId] = InlineTextContent(
                    placeholder = Placeholder(
                      width = 24.sp,
                      height = 18.sp,
                      placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                    ),
                  ) {
                    Box(
                      modifier = Modifier.fillMaxSize(),
                      contentAlignment = Alignment.Center,
                    ) {
                      CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                    }
                  }
                  appendInlineContent(tokenId, "[加载中]")
                }
              }
            }
          }
          if (annotated.isNotEmpty()) {
            Text(
              text = annotated,
              inlineContent = inlineContentMap,
              style = textStyle,
              color = textColor,
            )
          }
        }
      }
    }
  }

  activeLightboxImage?.let { lightboxImg ->
    WorkFullScreenImageDialog(
      image = lightboxImg,
      onDismiss = { activeLightboxImage = null },
    )
  }
}

@Composable
internal fun WorkSelectableOptionRow(
  option: ChaoxingWorkOption,
  selected: Boolean,
  multiSelect: Boolean,
  onClick: () -> Unit,
) {
  val rowContentColor = if (selected) {
    MaterialTheme.colorScheme.onPrimaryContainer
  } else {
    MaterialTheme.colorScheme.onSurface
  }
  val hasOptionImages = option.images.isNotEmpty() || option.richSegments.any { it.isImage }
  val firstOptionImageUrl = remember(option) {
    option.images.firstOrNull() ?: option.richSegments.firstOrNull { it.isImage }?.imageUrl
  }
  var showOptionImageLightbox by remember(option.key, firstOptionImageUrl) { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = if (selected) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    } else {
      MaterialTheme.colorScheme.surface
    },
    contentColor = rowContentColor,
    border = BorderStroke(
      width = if (selected) 1.5.dp else 1.dp,
      color = if (selected) {
        MaterialTheme.colorScheme.primary
      } else {
        MaterialTheme.colorScheme.outlineVariant
      },
    ),
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = if (multiSelect) RoundedCornerShape(6.dp) else CircleShape,
        color = if (selected) {
          MaterialTheme.colorScheme.primary
        } else {
          MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (selected) {
          MaterialTheme.colorScheme.onPrimary
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.size(26.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text(
            text = option.key,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          )
        }
      }

      if (option.richSegments.isNotEmpty() || option.images.isNotEmpty() || option.text.isNotBlank()) {
        WorkRichContent(
          segments = option.richSegments,
          fallbackText = option.text,
          fallbackImages = option.images,
          textStyle = MaterialTheme.typography.bodyMedium,
          textColor = rowContentColor,
          compactImages = true,
          enableImageTapZoom = false,
          modifier = Modifier.weight(1f),
        )
      } else {
        Text(
          text = "选项 ${option.key}（见上方题图）",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
      }

      if (hasOptionImages && firstOptionImageUrl != null) {
        IconButton(
          onClick = { showOptionImageLightbox = true },
          modifier = Modifier.size(30.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.ZoomIn,
            contentDescription = "放大选项图片",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (selected) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }

  if (showOptionImageLightbox && firstOptionImageUrl != null) {
    val cachedImg = WORK_IMAGE_MEMORY_CACHE.get(firstOptionImageUrl)
    if (cachedImg != null) {
      WorkFullScreenImageDialog(
        image = cachedImg,
        onDismiss = { showOptionImageLightbox = false },
      )
    } else {
      showOptionImageLightbox = false
    }
  }
}
