package com.tosker.habit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 설정 화면의 "습관 순서" 칸.
 *
 * 순서는 Google Tasks 목록의 순서를 그대로 쓰므로, 여기서 옮기면
 * Tasks 앱에서 보는 순서도 같이 바뀐다.
 *
 * Tosker와 Nautilus 설정 화면이 같이 쓴다.
 */
@Composable
fun HabitOrderSection(
    habits: List<HabitDef>,
    /** 순서 변경이 실패한 이유. 설정 창 안에서 바로 보여준다. */
    message: String? = null,
    onMove: (title: String, up: Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "습관 순서",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.outline
        )

        if (habits.isEmpty()) {
            Text(
                "습관 목록을 먼저 지정하세요. 지정한 뒤에도 비어 있으면 습관 기록을 한 번 열어 주세요.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
            return@Column
        }

        Text(
            "여기서 옮기면 Google Tasks 목록의 순서도 같이 바뀝니다.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )

        message?.let { text ->
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        habits.forEachIndexed { index, habit ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = habit.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onMove(habit.title, true) },
                    enabled = index > 0
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = "위로",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { onMove(habit.title, false) },
                    enabled = index < habits.lastIndex
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "아래로",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
