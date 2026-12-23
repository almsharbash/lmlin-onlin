package com.lmline.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A single conversation row. Kept independent from screen state so it can be
 * previewed, tested, and reused by search/favorites screens.
 */
@Composable
internal fun ConversationListItem(
    name: String,
    preview: String,
    time: String,
    unread: Int,
    onClick: () -> Unit,
    onManageClick: () -> Unit
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(LMLinePalette.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1),
                    color = LMLinePalette.primary,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.width(13.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = LMLinePalette.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = preview,
                    color = LMLinePalette.textSecondary,
                    fontSize = 13.sp
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = time,
                    color = LMLinePalette.textSecondary,
                    fontSize = 11.sp
                )
                if (unread > 0) {
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(LMLinePalette.accent)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(text = unread.toString(), color = Color.White, fontSize = 11.sp)
                    }
                }
            }
            IconButton(onClick = onManageClick) {
                Icon(Icons.Default.MoreVert, contentDescription = "إدارة المحادثة", tint = LMLinePalette.textSecondary)
            }
        }
        HorizontalDivider(
            color = LMLinePalette.divider,
            modifier = Modifier.padding(start = 80.dp)
        )
    }
}
