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
import com.nautilus.habit.HabitDef
import com.nautilus.habit.HabitOrderSection

/**
 * 기록이 담긴 시트 열기, 습관 순서, 알림, 로그아웃.
 */
@Composable
fun NautilusSettingsDialog(
    /** 아직 시트를 못 찾았으면 null */
    onOpenSheet: (() -> Unit)?,
    reminderEnabled: Boolean,
    accountEmail: String,
    habits: List<HabitDef>,
    habitMessage: String?,
    onApplyHabitOrder: (titles: List<String>) -> Unit,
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
                    "기록은 내 Google 드라이브의 \"Nautilus\" 스프레드시트에 담깁니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )

                TextButton(onClick = { onOpenSheet?.invoke() }, enabled = onOpenSheet != null) {
                    Text("스프레드시트 열기")
                }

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
