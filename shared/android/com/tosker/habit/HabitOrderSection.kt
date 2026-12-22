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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 설정 화면의 "습관 순서" 칸.
 *
 * 화살표는 화면 안에서만 줄을 옮긴다. "저장"을 눌러야 그 순서가
 * Google Tasks 목록에 한 번에 적용된다. 누를 때마다 서버에 쓰지 않으므로
 * 중간에 순서가 되돌아가 보이는 일이 없다.
 *
 * Tosker와 Nautilus 설정 화면이 같이 쓴다.
 */
@Composable
fun HabitOrderSection(
    habits: List<HabitDef>,
    /** 순서 저장이 실패한 이유. 이 칸 안에서 바로 보여준다. */
    message: String? = null,
    onApply: (titles: List<String>) -> Unit
) {
    val serverOrder = habits.map { it.title }
    // 서버에서 읽어온 순서가 바뀌면 화면의 순서도 그걸 기준으로 다시 잡는다.
    var draft by remember(serverOrder) { mutableStateOf(serverOrder) }
    val changed = draft != serverOrder

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "습관 순서",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.outline
        )

        // Compose 에서는 그리는 도중에 return 으로 빠져나오면 안 된다.
        // 화면을 다시 그릴 때 구조가 달라져 터질 수 있다.
        // (습관을 읽어오기 전에는 비어 있다가 잠시 뒤 채워지므로 꼭 겪는다.)
        if (habits.isEmpty()) {
            Text(
                "습관 목록을 먼저 지정하세요. 지정한 뒤에도 비어 있으면 습관 기록을 한 번 열어 주세요.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        } else {

        Text(
            "화살표로 다 옮긴 뒤 저장을 누르세요. 저장하면 Google Tasks 목록의 순서도 같이 바뀝니다.",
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

        draft.forEachIndexed { index, title ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${index + 1}. $title",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { draft = draft.swapped(index, index - 1) },
                    enabled = index > 0
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = "위로",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { draft = draft.swapped(index, index + 1) },
                    enabled = index < draft.lastIndex
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "아래로",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { onApply(draft) }, enabled = changed) {
                Text("순서 저장", fontWeight = FontWeight.Bold)
            }
            if (changed) {
                TextButton(onClick = { draft = serverOrder }) { Text("되돌리기") }
            }
        }

        }
    }
}

/** 두 자리를 맞바꾼 새 목록 */
private fun List<String>.swapped(a: Int, b: Int): List<String> =
    toMutableList().also {
        val tmp = it[a]
        it[a] = it[b]
        it[b] = tmp
    }
