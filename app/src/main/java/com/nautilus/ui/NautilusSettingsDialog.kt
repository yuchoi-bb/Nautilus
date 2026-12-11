package com.nautilus.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nautilus.TaskListItem
import com.tosker.habit.HabitDef
import com.tosker.habit.HabitOrderSection

/**
 * 어떤 Google Tasks 목록을 습관/일기로 쓸지 고른다.
 * Tosker에서 쓰던 목록을 그대로 고르면 같은 기록을 보게 된다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NautilusSettingsDialog(
    taskLists: List<TaskListItem>,
    habitListId: String?,
    journalListId: String?,
    reminderEnabled: Boolean,
    accountEmail: String,
    habits: List<HabitDef>,
    habitMessage: String?,
    onApplyHabitOrder: (titles: List<String>) -> Unit,
    onHabitListChange: (String?) -> Unit,
    onJournalListChange: (String?) -> Unit,
    onReminderChange: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
        title = { Text("설정") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Tosker와 같은 Google 계정·같은 목록을 고르면 기록이 그대로 공유됩니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                ListPicker("습관 목록", taskLists, habitListId, onHabitListChange)
                ListPicker("한 줄 일기 목록", taskLists, journalListId, onJournalListChange)

                Divider()
                HabitOrderSection(
                    habits = habits,
                    message = habitMessage,
                    onApply = onApplyHabitOrder
                )

                Divider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("저녁 8시 3분 알림", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = reminderEnabled, onCheckedChange = onReminderChange)
                }

                Divider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        accountEmail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onSignOut) {
                        Text("로그아웃", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListPicker(
    label: String,
    taskLists: List<TaskListItem>,
    selectedId: String?,
    onChange: (String?) -> Unit
) {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        taskLists.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pair.forEach { list ->
                    FilterChip(
                        selected = selectedId == list.id,
                        onClick = { onChange(if (selectedId == list.id) null else list.id) },
                        label = {
                            Text(
                                list.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
