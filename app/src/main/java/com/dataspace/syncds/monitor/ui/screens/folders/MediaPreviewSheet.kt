package com.dataspace.syncds.monitor.ui.screens.folders

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewSheet(
    file: File,
    onDismiss: () -> Unit,
    onOpenExternal: (File) -> Unit,
) {
    val ext = file.extension.lowercase()
    val isImage = ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    val isPdf = ext == "pdf"
    val isText = ext in setOf("txt", "md", "json", "log", "xml", "kt", "go", "js", "html", "css", "csv", "yaml", "yml")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onOpenExternal(file) }) {
                    Text("فتح خارجياً")
                }
            }

            when {
                isImage -> {
                    val bmp = remember(file.absolutePath) {
                        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = file.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 440.dp),
                        )
                    } else {
                        Text("تعذر فك ترميز الصورة.", color = MaterialTheme.colorScheme.error)
                    }
                }

                isPdf -> {
                    PdfInlinePreview(file = file)
                }

                isText -> {
                    val text = remember(file.absolutePath) {
                        runCatching { file.readText().take(64_000) }.getOrElse { "تعذر قراءة الملف النصي" }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }

                else -> {
                    Text(
                        text = "نوع الملف ($ext) غير مدعوم للمعاينة الداخلية المباشرة.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { onOpenExternal(file) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("فتح عبر تطبيق مناسب")
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfInlinePreview(file: File) {
    var pageIndex by remember(file.absolutePath) { mutableIntStateOf(0) }
    val pfd = remember(file.absolutePath) {
        runCatching { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
    }
    val renderer = remember(pfd) {
        pfd?.let { runCatching { PdfRenderer(it) }.getOrNull() }
    }
    DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    if (renderer == null || renderer.pageCount <= 0) {
        Text("تعذر عرض مستند PDF.", color = MaterialTheme.colorScheme.error)
        return
    }
    val safeIndex = pageIndex.coerceIn(0, renderer.pageCount - 1)
    val pageBmp = remember(safeIndex, renderer) {
        runCatching {
            renderer.openPage(safeIndex).use { page ->
                val bmp = Bitmap.createBitmap(
                    page.width.coerceAtLeast(1),
                    page.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }.getOrNull()
    }

    if (pageBmp != null) {
        Image(
            bitmap = pageBmp.asImageBitmap(),
            contentDescription = "PDF Page ${safeIndex + 1}",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = { if (safeIndex > 0) pageIndex = safeIndex - 1 },
            enabled = safeIndex > 0,
        ) { Text("السابق") }
        Text("صفحة ${safeIndex + 1} / ${renderer.pageCount}", style = MaterialTheme.typography.labelMedium)
        OutlinedButton(
            onClick = { if (safeIndex < renderer.pageCount - 1) pageIndex = safeIndex + 1 },
            enabled = safeIndex < renderer.pageCount - 1,
        ) { Text("التالي") }
    }
}
