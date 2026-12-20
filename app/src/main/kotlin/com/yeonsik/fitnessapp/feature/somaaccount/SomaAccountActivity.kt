package com.yeonsik.fitnessapp.feature.somaaccount

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yeonsik.fitness.shared.core.somaaccount.*
import com.yeonsik.fitnessapp.core.ui.*

/** Opened from Settings. Shows nothing usable unless the build has a SOMA environment. */
class SomaAccountActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = ViewModelProvider(this)[SomaAccountViewModel::class.java]
        setContent {
            val mode = intent.getStringExtra("theme")
            FitnessComposeTheme(dark = if (mode == "dark") true else if (mode == "light") false else isSystemInDarkTheme()) {
                val state by model.state.collectAsStateWithLifecycle()
                SomaAccountScreen(state, model, ::finish)
            }
        }
    }
}

private enum class EntryMode { SIGN_IN, SIGN_UP }

@Composable
private fun SomaAccountScreen(state: SomaAccountUiState, model: SomaAccountViewModel, close: () -> Unit) {
    BackHandler(enabled = state.operation == SomaOperation.SIGNING_OUT) { }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.gap)
        ) {
            AppHeader("SOMA 계정", "하나의 계정으로 SOMA 앱에 로그인", back = close)
            state.environment?.let { DevelopmentNotice(it) }
            OperationIndicator(state.operation)
            Messages(state, model)
            when (val session = state.session) {
                SomaSessionState.NotConfigured -> AppDataRow(
                    "이 빌드에서는 사용할 수 없어요",
                    "운영 SOMA 서버의 TLS와 이메일 확인이 준비되기 전에는 계정 기능을 제공하지 않아요. TERON 기록은 지금처럼 이 기기에서 사용할 수 있어요."
                )
                SomaSessionState.Restoring -> AppDataRow("저장된 로그인 확인 중", "기기 보안 저장소의 세션을 확인하고 있어요.")
                SomaSessionState.SignedOut -> SignedOutContent(state, model)
                is SomaSessionState.SignedIn -> SignedInContent(state, session.account, model)
            }
        }
    }
}

@Composable
private fun DevelopmentNotice(environment: SomaEnvironment) {
    if (!environment.isDevelopment) return
    AppCard(Modifier.fillMaxWidth().testTag("soma-dev-notice")) {
        Column(Modifier.padding(AppSpacing.card), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("개발 환경", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            Text(
                "로컬 SOMA Foundation(${environment.baseUrl})에만 연결해요. @example.test 테스트 이메일만 가입할 수 있고, " +
                    "이메일 확인·비밀번호 재설정은 아직 없어요. 실제 이메일이나 다른 서비스의 비밀번호를 입력하지 마세요.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun OperationIndicator(operation: SomaOperation?) {
    operation ?: return
    val label = when (operation) {
        SomaOperation.RESTORING -> "저장된 로그인 확인 중"
        SomaOperation.SIGNING_UP -> "계정을 만드는 중"
        SomaOperation.SIGNING_IN -> "로그인 중"
        SomaOperation.SWITCHING -> "계정 전환 중"
        SomaOperation.SIGNING_OUT -> "로그아웃 중"
        SomaOperation.REFRESHING -> "계정 상태 확인 중"
        SomaOperation.LINKING -> "TERON 연결 중"
        SomaOperation.UNLINKING -> "연결 해제 중"
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("soma-operation"))
    }
}

@Composable
private fun Messages(state: SomaAccountUiState, model: SomaAccountViewModel) {
    state.failure?.let { failure ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                failure.message(state.product),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("soma-failure").semantics { liveRegion = LiveRegionMode.Polite }
            )
            val retryable = failure in setOf(SomaFailure.NETWORK, SomaFailure.SERVER_UNAVAILABLE, SomaFailure.RATE_LIMITED)
            if (retryable && state.session is SomaSessionState.SignedIn) {
                AppOutlinedButton(model::refresh, Modifier.fillMaxWidth().testTag("soma-retry"), enabled = !state.busy) {
                    Text("다시 시도")
                }
            }
        }
    }
    state.notice?.let {
        Text(
            it.message(state.product),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("soma-notice").semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun SignedOutContent(state: SomaAccountUiState, model: SomaAccountViewModel) {
    var mode by rememberSaveable { mutableStateOf(EntryMode.SIGN_IN) }
    SettingsLikeText(
        "TERON 기록은 계정과 관계없이 이 기기에 그대로 있어요. SOMA 계정에 로그인해도 기록을 옮기거나 합치지 않아요."
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.gap)) {
        AppOutlinedButton({ mode = EntryMode.SIGN_IN; model.dismiss() }, Modifier.weight(1f).testTag("soma-mode-signin"),
            selected = mode == EntryMode.SIGN_IN, enabled = !state.busy) { Text("로그인") }
        AppOutlinedButton({ mode = EntryMode.SIGN_UP; model.dismiss() }, Modifier.weight(1f).testTag("soma-mode-signup"),
            selected = mode == EntryMode.SIGN_UP, enabled = !state.busy) { Text("계정 만들기") }
    }
    val environment = state.environment ?: return
    when (mode) {
        EntryMode.SIGN_IN -> SignInForm(environment, state.busy, "로그인", model::signIn)
        EntryMode.SIGN_UP -> SignUpForm(environment, state.busy, model::signUp)
    }
}

@Composable
private fun SignInForm(
    environment: SomaEnvironment,
    busy: Boolean,
    action: String,
    submit: (String, String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    EmailField(email, { email = it; error = null }, busy, "soma-signin-email")
    PasswordField("비밀번호", password, { password = it; error = null }, busy, "soma-signin-password", ImeAction.Done)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("soma-input-error")) }
    AppButton(
        onClick = {
            error = SomaAccountInput.loginError(email, password, environment)
            if (error == null) {
                submit(email, password)
                password = ""
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("soma-signin-submit"),
        enabled = !busy
    ) { Text(action) }
}

@Composable
private fun SignUpForm(environment: SomaEnvironment, busy: Boolean, submit: (String, String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var errors by remember { mutableStateOf(emptyMap<String, String>()) }
    EmailField(email, { email = it; errors = errors - "email" }, busy, "soma-signup-email", errors["email"])
    PasswordField("비밀번호 (12자 이상)", password, { password = it; errors = errors - "password" }, busy,
        "soma-signup-password", ImeAction.Next, errors["password"])
    PasswordField("비밀번호 확인", confirmation, { confirmation = it; errors = errors - "confirmation" }, busy,
        "soma-signup-confirm", ImeAction.Next, errors["confirmation"])
    AppTextField(
        displayName, { displayName = it; errors = errors - "name" },
        Modifier.fillMaxWidth().testTag("soma-signup-name"),
        label = { Text("표시 이름") },
        enabled = !busy,
        isError = errors["name"] != null,
        supportingText = errors["name"]?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
    )
    AppButton(
        onClick = {
            errors = buildMap {
                SomaAccountInput.emailError(email, environment)?.let { put("email", it) }
                SomaAccountInput.passwordError(password)?.let { put("password", it) }
                SomaAccountInput.confirmationError(password, confirmation)?.let { put("confirmation", it) }
                SomaAccountInput.displayNameError(displayName)?.let { put("name", it) }
            }
            if (errors.isEmpty()) {
                submit(email, password, displayName)
                password = ""
                confirmation = ""
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("soma-signup-submit"),
        enabled = !busy
    ) { Text("계정 만들고 로그인") }
}

@Composable
private fun SignedInContent(state: SomaAccountUiState, account: SomaAccountView, model: SomaAccountViewModel) {
    var switching by rememberSaveable(account.somaUserId) { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth().testTag("soma-account-card")) {
        Column(Modifier.padding(AppSpacing.card), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(account.displayName ?: "이름 확인 전", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.testTag("soma-display-name"))
            Text(account.email, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("soma-email"))
            Text("SOMA 계정 ID", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(account.somaUserId, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("soma-user-id"))
            }
            Text(
                if (account.verified) "SOMA 계정 연결 상태 · 서버에서 확인됨" else "SOMA 계정 연결 상태 · 오프라인, 기기에 저장된 정보 (미확인)",
                style = MaterialTheme.typography.bodyMedium,
                color = if (account.verified) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("soma-verified")
            )
        }
    }
    ProductLinkCard(state, account, model)
    AppDataRow(
        "기록 동기화 · 꺼짐",
        "계정 연결과 기록 동기화는 별개예요. 동기화는 별도 동의를 받은 뒤 제공할 예정이며, 지금은 TERON 기록을 전송하지 않아요."
    )
    SettingsLikeText("이 화면은 TERON의 세션만 관리해요. 로그아웃하거나 전환해도 LATO 등 다른 앱의 로그인은 유지돼요.")
    AppOutlinedButton(model::refresh, Modifier.fillMaxWidth().testTag("soma-refresh"), enabled = !state.busy) {
        Text("상태 새로고침")
    }
    AppOutlinedButton({ switching = !switching; model.dismiss() }, Modifier.fillMaxWidth().testTag("soma-switch-toggle"),
        enabled = !state.busy, selected = switching) { Text(if (switching) "전환 취소" else "다른 계정으로 전환") }
    if (switching) {
        SettingsLikeText("전환하면 현재 계정의 TERON 세션을 종료하고 새 계정으로 로그인해요. 실패하면 현재 계정을 유지해요.")
        state.environment?.let { environment ->
            SignInForm(environment, state.busy, "이 계정으로 전환") { email, password -> model.signIn(email, password) }
        }
    }
    AppOutlinedButton({ confirmSignOut = true }, Modifier.fillMaxWidth().testTag("soma-signout"),
        enabled = !state.busy, destructive = true) { Text("로그아웃") }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("TERON에서 로그아웃할까요?") },
            text = { Text("이 기기의 TERON 세션과 저장된 로그인 정보를 지워요. 운동 기록은 그대로 남고, 다른 앱의 로그인에는 영향이 없어요.") },
            confirmButton = {
                TextButton({ confirmSignOut = false; model.signOut() }, Modifier.testTag("soma-signout-confirm")) { Text("로그아웃") }
            },
            dismissButton = { TextButton({ confirmSignOut = false }) { Text("취소") } }
        )
    }
}

@Composable
private fun ProductLinkCard(state: SomaAccountUiState, account: SomaAccountView, model: SomaAccountViewModel) {
    val environment = state.environment ?: return
    var confirmUnlink by remember { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth().testTag("soma-link-card")) {
        Column(Modifier.padding(AppSpacing.card), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("TERON 제품 연결", style = MaterialTheme.typography.titleMedium)
            Text(
                when (account.linkState) {
                    SomaLinkState.LINKED -> "연결됨"
                    SomaLinkState.NOT_LINKED -> "연결 안 됨"
                    SomaLinkState.UNKNOWN -> "확인 전"
                },
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag("soma-link-state")
            )
            account.productUid?.let {
                Text("연결된 TERON 테스트 계정 UID", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("soma-product-uid")) }
            }
            when {
                account.linkState == SomaLinkState.LINKED -> {
                    AppOutlinedButton({ confirmUnlink = true }, Modifier.fillMaxWidth().testTag("soma-unlink"),
                        enabled = !state.busy) { Text("연결 해제") }
                }
                !environment.devProductProofEnabled -> Text(
                    "기존 TERON 계정의 소유를 안전하게 확인하는 기능이 아직 없어 연결할 수 없어요.",
                    style = MaterialTheme.typography.bodyMedium
                )
                account.linkState == SomaLinkState.NOT_LINKED -> DevelopmentTeronLinkForm(environment, state.busy, model)
                else -> Unit
            }
        }
    }
    if (confirmUnlink) {
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            title = { Text("TERON 연결을 해제할까요?") },
            text = { Text("SOMA 계정과 TERON 테스트 계정의 연결만 끊어요. 이 기기의 운동 기록과 로그인은 그대로예요. 다시 연결할 때는 같은 TERON 계정만 연결할 수 있어요.") },
            confirmButton = { TextButton({ confirmUnlink = false; model.unlink() }, Modifier.testTag("soma-unlink-confirm")) { Text("연결 해제") } },
            dismissButton = { TextButton({ confirmUnlink = false }) { Text("취소") } }
        )
    }
}

@Composable
private fun DevelopmentTeronLinkForm(environment: SomaEnvironment, busy: Boolean, model: SomaAccountViewModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Text(
        "개발 전용 · Foundation의 합성 TERON 발급자에서 테스트 계정을 확인한 뒤 연결해요. 실제 TERON 로그인이나 Personal OS 계정과는 무관하며, " +
            "운동 기록·로컬 DB·기존 로그인은 바꾸지 않아요. 실제 비밀번호를 입력하지 마세요.",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag("soma-dev-link-notice")
    )
    EmailField(email, { email = it; error = null }, busy, "soma-teron-email", label = "TERON 테스트 계정 이메일")
    PasswordField("TERON 테스트 계정 비밀번호", password, { password = it; error = null }, busy, "soma-teron-password", ImeAction.Done)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    AppButton(
        onClick = {
            error = SomaAccountInput.loginError(email, password, environment)
            if (error == null) {
                model.linkDevelopmentTeron(email, password)
                password = ""
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("soma-teron-link"),
        enabled = !busy
    ) { Text("TERON 테스트 계정 확인 후 연결") }
}

@Composable
private fun EmailField(
    value: String,
    onChange: (String) -> Unit,
    busy: Boolean,
    tag: String,
    error: String? = null,
    label: String = "이메일",
) {
    AppTextField(
        value, onChange, Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        enabled = !busy,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        placeholder = { Text("name@example.test") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next)
    )
}

@Composable
private fun PasswordField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    busy: Boolean,
    tag: String,
    ime: ImeAction,
    error: String? = null,
) {
    AppTextField(
        value, onChange, Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        enabled = !busy,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ime)
    )
}

@Composable
private fun SettingsLikeText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
