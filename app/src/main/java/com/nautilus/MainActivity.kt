package com.nautilus

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.api.services.tasks.TasksScopes
import com.nautilus.reminder.NautilusReminder
import com.nautilus.ui.NautilusSettingsDialog
import com.tosker.habit.HabitGridDialog
import com.tosker.update.ApkUpdater
import com.tosker.habit.HabitGridState

/**
 * Nautilus — 습관 기록 전용 앱.
 *
 * 화면과 동작은 Tosker와 같은 공용 코드(shared/)를 그대로 쓴다.
 * 같은 Google 계정으로 로그인하고 같은 Tasks 목록을 고르면
 * Tosker에서 찍은 기록이 그대로 보인다.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: NautilusViewModel by viewModels()
    private lateinit var googleSignInClient: GoogleSignInClient

    /** 새 APK 내려받기 + 설치 (Tosker와 같은 공용 코드) */
    private val updater by lazy { ApkUpdater(this, "Nautilus") }

    private val signInLauncher: ActivityResultLauncher<android.content.Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                viewModel.onSignInSuccess(account, this)
            } catch (e: ApiException) {
                viewModel.onSignInFailure("로그인 실패 (code ${e.statusCode})")
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        googleSignInClient = GoogleSignIn.getClient(
            this,
            GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestScopes(Scope(TasksScopes.TASKS))
                .build()
        )

        askNotificationPermission()
        NautilusReminder.apply(this)

        updater.register()
        // 시작할 때 GitHub 최신 릴리즈와 견줘 더 높으면 업데이트 버튼을 띄운다.
        viewModel.checkForUpdate(BuildConfig.VERSION_NAME)

        // 이미 로그인한 적이 있으면 그대로 이어서 쓴다.
        val last = GoogleSignIn.getLastSignedInAccount(this)
        if (last != null) viewModel.onSignInSuccess(last, this) else viewModel.onSignInFailure("")

        setContent { NautilusApp() }
    }

    @Composable
    private fun NautilusApp() {
        val uiState by viewModel.uiState.collectAsState()
        var showSettings by remember { mutableStateOf(false) }

        MaterialTheme {
            // 새 버전이 있으면 먼저 알린다.
            uiState.updateInfo?.let { info ->
                AlertDialog(
                    onDismissRequest = { viewModel.dismissUpdate() },
                    title = { Text("새 버전 ${info.tagName}") },
                    text = { Text("받아서 설치할까요?") },
                    confirmButton = {
                        TextButton(onClick = {
                            updater.download(info)
                            viewModel.dismissUpdate()
                        }) { Text("업데이트") }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.dismissUpdate() }) { Text("나중에") }
                    }
                )
            }

            when (val auth = uiState.authState) {
                is AuthState.Loading -> LoadingDialog()

                is AuthState.LoggedOut -> LoginDialog(
                    errorMessage = uiState.authError,
                    onSignInClick = { signInLauncher.launch(googleSignInClient.signInIntent) },
                    onDismiss = { finish() }
                )

                is AuthState.LoggedIn -> {
                    // 습관 목록을 아직 안 골랐으면 설정부터 열어준다.
                    LaunchedEffect(uiState.habitListId, uiState.taskLists) {
                        if (uiState.habitListId.isNullOrBlank() && uiState.taskLists.isNotEmpty()) {
                            showSettings = true
                        }
                    }

                    HabitGridDialog(
                        state = if (uiState.habitGridState is HabitGridState.Hidden) {
                            HabitGridState.Loading
                        } else {
                            uiState.habitGridState
                        },
                        journalEnabled = !uiState.journalListId.isNullOrBlank(),
                        onToggle = viewModel::toggleHabitMark,
                        onChangeMonth = viewModel::changeHabitMonth,
                        onAddHabit = viewModel::addHabit,
                        onDeleteHabit = viewModel::deleteHabit,
                        onRenameHabit = viewModel::renameHabit,
                        onSaveJournal = viewModel::saveJournal,
                        loadJournalDraft = viewModel::loadJournalDraft,
                        saveJournalDraft = viewModel::saveJournalDraft,
                        message = uiState.habitMessage,
                        onClearMessage = viewModel::clearHabitMessage,
                        onOpenSettings = {
                            viewModel.refreshHabits()
                            showSettings = true
                        },
                        onDismiss = { finish() }
                    )

                    if (showSettings) {
                        NautilusSettingsDialog(
                            taskLists = uiState.taskLists,
                            habitListId = uiState.habitListId,
                            journalListId = uiState.journalListId,
                            reminderEnabled = uiState.reminderEnabled,
                            accountEmail = auth.email,
                            habits = uiState.habits,
                            habitMessage = uiState.habitMessage,
                            onApplyHabitOrder = viewModel::applyHabitOrder,
                            onHabitListChange = viewModel::setHabitList,
                            onJournalListChange = viewModel::setJournalList,
                            onReminderChange = {
                                viewModel.setReminderEnabled(it)
                                NautilusReminder.apply(this@MainActivity)
                            },
                            onSignOut = {
                                googleSignInClient.signOut().addOnCompleteListener {
                                    viewModel.setLoggedOut()
                                }
                                showSettings = false
                            },
                            onDismiss = { showSettings = false }
                        )
                    }
                }
            }

            uiState.message?.let { message ->
                AlertDialog(
                    onDismissRequest = viewModel::clearMessage,
                    confirmButton = {
                        TextButton(onClick = viewModel::clearMessage) { Text("닫기") }
                    },
                    text = { Text(message) }
                )
            }
        }
    }

    @Composable
    private fun LoadingDialog() {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Nautilus") },
            text = { Text("불러오는 중...") }
        )
    }

    @Composable
    private fun LoginDialog(
        errorMessage: String?,
        onSignInClick: () -> Unit,
        onDismiss: () -> Unit
    ) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Nautilus") },
            text = {
                Text(
                    if (errorMessage.isNullOrBlank()) {
                        "Tosker와 같은 Google 계정으로 로그인하면 같은 습관 기록을 보고 쓸 수 있습니다."
                    } else {
                        errorMessage
                    }
                )
            },
            confirmButton = { TextButton(onClick = onSignInClick) { Text("Google 로그인") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        updater.unregister()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
