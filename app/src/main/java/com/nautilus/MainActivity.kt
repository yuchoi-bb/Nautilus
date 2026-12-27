package com.nautilus

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.nautilus.reminder.NautilusReminder
import com.nautilus.sheet.DRIVE_FILE_SCOPE
import com.nautilus.ui.HabitPage
import com.nautilus.ui.NautilusSettingsDialog
import com.nautilus.habit.HabitGridDialog
import com.nautilus.update.ApkUpdater
import com.nautilus.habit.HabitGridState

/**
 * Nautilus — 습관 기록 전용 앱.
 *
 * 기록은 앱이 직접 만든 Google 스프레드시트 "Nautilus"에만 담는다.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: NautilusViewModel by viewModels()
    private lateinit var googleSignInClient: GoogleSignInClient

    /** 새 APK 내려받기 + 설치 */
    private val updater by lazy { ApkUpdater(this, "Nautilus") }

    private val signInLauncher: ActivityResultLauncher<Intent> =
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
                .requestScopes(Scope(DRIVE_FILE_SCOPE))
                .build()
        )

        askNotificationPermission()
        NautilusReminder.apply(this)

        updater.register()
        // 시작할 때 GitHub 최신 릴리즈와 견줘 더 높으면 업데이트 버튼을 띄운다.
        viewModel.checkForUpdate(BuildConfig.VERSION_NAME)

        // 이미 로그인한 적이 있으면 그대로 이어서 쓴다.
        val last = GoogleSignIn.getLastSignedInAccount(this)
        when {
            last == null -> viewModel.onSignInFailure("")
            // 예전 버전에서 로그인한 계정은 스프레드시트 권한이 아직 없다.
            !GoogleSignIn.hasPermissions(last, Scope(DRIVE_FILE_SCOPE)) ->
                viewModel.onSignInFailure("기록을 Google 스프레드시트에 담도록 바뀌었습니다. 한 번만 다시 로그인하세요.")
            else -> viewModel.onSignInSuccess(last, this)
        }

        setContent { NautilusApp() }
    }

    @Composable
    private fun NautilusApp() {
        val uiState by viewModel.uiState.collectAsState()
        var showSettings by remember { mutableStateOf(false) }
        var showGrid by remember { mutableStateOf(false) }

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
                    HabitPage(
                        state = uiState.page,
                        onAction = { action ->
                            when (action.getString("type")) {
                                "grid" -> showGrid = true
                                "settings" -> showSettings = true
                            }
                            // 창만 여는 동작도 넘겨야 동작 번호가 페이지와 맞는다.
                            viewModel.onPageAction(action)
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (showGrid) HabitGridDialog(
                        state = if (uiState.habitGridState is HabitGridState.Hidden) {
                            HabitGridState.Loading
                        } else {
                            uiState.habitGridState
                        },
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
                        onOpenSettings = { showSettings = true },
                        onDismiss = { showGrid = false }
                    )

                    if (showSettings) {
                        NautilusSettingsDialog(
                            onOpenSheet = uiState.sheetId?.let { id -> { openSheet(id) } },
                            reminderEnabled = uiState.reminderEnabled,
                            accountEmail = auth.email,
                            habits = uiState.habits,
                            habitMessage = uiState.habitMessage,
                            onApplyHabitOrder = viewModel::applyHabitOrder,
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
                        "로그인하면 내 Google 드라이브에 \"Nautilus\" 스프레드시트를 만들고 습관 기록을 거기에 담습니다."
                    } else {
                        errorMessage
                    }
                )
            },
            confirmButton = { TextButton(onClick = onSignInClick) { Text("Google 로그인") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
        )
    }

    private fun openSheet(id: String) {
        val url = Uri.parse("https://docs.google.com/spreadsheets/d/$id/edit")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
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
