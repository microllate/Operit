package com.ai.assistance.operit.ui.features.chat.components

import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.ui.common.markdown.FullScreenImageDialog
import com.ai.assistance.operit.ui.common.markdown.MarkdownPreviewImage
import java.io.File

@Composable
fun AttachmentChip(
    attachmentInfo: AttachmentInfo,
    onRemove: () -> Unit,
    onInsert: () -> Unit,
    inlinePreview: Boolean = false,
) {
    val context = LocalContext.current
    val isImage = attachmentInfo.mimeType.startsWith("image/")
    val icon: ImageVector = if (isImage) Icons.Default.Image else Icons.Default.Description
    val chipShape = RoundedCornerShape(13.dp)
    if (isImage) {
        val path = attachmentInfo.filePath
        val imageModel = remember(path) {
            if (path.startsWith("content://") || path.startsWith("file://")) Uri.parse(path)
            else Uri.fromFile(File(path))
        }
        val preview = remember(path) { mutableStateOf(false) }
        val expanded = inlinePreview && preview.value
        val thumbnailSize = when {
            expanded -> 192.dp
            inlinePreview -> 64.dp
            else -> 80.dp
        }
        Box(Modifier.size(thumbnailSize).clip(RoundedCornerShape(14.dp))) {
            // Siblings give direct hits on the photo priority over the expanded close touch target.
            AsyncImage(
                model = imageModel,
                contentDescription = attachmentInfo.fileName,
                modifier = Modifier.fillMaxSize().clickable(
                    role = Role.Button,
                    onClickLabel = context.getString(if (expanded) R.string.common_close else R.string.image_preview),
                ) { preview.value = !preview.value },
                contentScale = if (expanded) ContentScale.Fit else ContentScale.Crop,
            )
            Box(
                modifier = Modifier.align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.68f))
                    .clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = context.getString(R.string.remove_attachment),
                    modifier = Modifier.size(18.dp),
                    tint = Color.White,
                )
            }
        }
        if (preview.value && !inlinePreview) {
            FullScreenImageDialog(
                images = listOf(MarkdownPreviewImage(imageModel.toString(), attachmentInfo.fileName)),
                initialPage = 0,
                onDismiss = { preview.value = false },
            )
        }
    } else {
        Surface(
            modifier =
                Modifier.height(26.dp)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        shape = chipShape,
                    ),
            shape = chipShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )

                Spacer(modifier = Modifier.width(4.dp))

                Text(
                    text = attachmentInfo.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 80.dp),
                )

                Spacer(modifier = Modifier.width(2.dp))

                IconButton(onClick = onRemove, modifier = Modifier.size(14.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = context.getString(R.string.remove_attachment),
                        modifier = Modifier.size(10.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PendingAttachmentRow(
    attachments: List<AttachmentInfo>,
    onRemoveAttachment: (String) -> Unit,
    onInsertAttachment: (AttachmentInfo) -> Unit,
) {
    if (attachments.isEmpty()) return
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(attachments) { attachment ->
            AttachmentChip(
                attachmentInfo = attachment,
                onRemove = { onRemoveAttachment(attachment.filePath) },
                onInsert = { onInsertAttachment(attachment) },
            )
        }
    }
}
