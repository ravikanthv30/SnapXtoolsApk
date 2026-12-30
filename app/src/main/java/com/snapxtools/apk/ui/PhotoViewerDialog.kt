package com.snapxtools.apk.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.snapxtools.apk.domain.PlanPhotoItem

/**
 * Full-screen swipeable photo compare viewer with double-tap & pinch-to-zoom.
 * Lets users inspect eyes, blur, and expressions closely before deciding Keep vs Trash.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoViewerDialog(
    photos: List<PlanPhotoItem>,
    initialIndex: Int,
    selectedUris: Set<String>,
    showScore: Boolean,
    onToggleSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (photos.isEmpty()) {
        onDismiss()
        return
    }
    val safeStart = initialIndex.coerceIn(0, photos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeStart, pageCount = { photos.size })
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(pagerState.currentPage) {
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    val current = photos[pagerState.currentPage]
    val isSelected = current.uri in selectedUris

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF07090C))
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = zoomScale <= 1.02f,
                modifier = Modifier.fillMaxSize()
            ) { pageIdx ->
                val item = photos[pageIdx]
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageIdx) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoomScale > 1.2f) {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    } else {
                                        zoomScale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(pageIdx, zoomScale > 1.02f) {
                            if (zoomScale > 1.02f) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val next = (zoomScale * zoom).coerceIn(1f, 4f)
                                    zoomScale = next
                                    panOffset = if (next > 1.02f) panOffset + pan else Offset.Zero
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = Uri.parse(item.uri),
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = if (pageIdx == pagerState.currentPage) zoomScale else 1f,
                                scaleY = if (pageIdx == pagerState.currentPage) zoomScale else 1f,
                                translationX = if (pageIdx == pagerState.currentPage) panOffset.x else 0f,
                                translationY = if (pageIdx == pagerState.currentPage) panOffset.y else 0f,
                            )
                    )
                }
            }

            // Top bar overlay
            Surface(
                color = Color(0xCC0F1115),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            current.displayName,
                            color = Color(0xFFE6EDF3),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp
                        )
                        Text(
                            "${pagerState.currentPage + 1} / ${photos.size} · double-tap to zoom",
                            color = Color(0xFF9AA6B8),
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFE6EDF3))
                    }
                }
            }

            // Bottom metadata + Keep/Select toggle overlay
            Surface(
                color = Color(0xDD0F1115),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = if (current.isKeeper) Color(0xFF1F4729) else Color(0xFF423415),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    if (current.isKeeper) "KEEPER" else if (showScore) "DUPLICATE" else "REVIEW",
                                    color = if (current.isKeeper) Color(0xFF56D364) else Color(0xFFE3B341),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            if (showScore) {
                                Text(
                                    "Score ${"%.3f".format(current.score)}",
                                    color = Color(0xFFE6EDF3),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        Text(
                            "${current.width}×${current.height} · ${current.faceCount}f · sharp ${current.sharpnessFull}",
                            color = Color(0xFF9AA6B8),
                            fontSize = 11.sp
                        )
                    }

                    if (current.badges.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            current.badges.forEach { badge ->
                                val warn = badge in setOf("Blurry", "Blurry Face", "Edge-Cropped", "Head Down", "Eyes Closed", "Blurry Alt Count")
                                Surface(
                                    color = if (warn) Color(0xFF4A1E1E) else Color(0xFF1D3047),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        badge,
                                        color = if (warn) Color(0xFFFF7B72) else Color(0xFF79C0FF),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { onToggleSelect(current.uri) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSelected) Color(0xFF2EA043) else Color(0xFFDA3633)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            if (isSelected) Icons.Default.CheckCircle else Icons.Default.DeleteOutline,
                            contentDescription = null
                        )
                        Text(
                            if (isSelected) "  Switch to Keep" else "  Select for Trash",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
