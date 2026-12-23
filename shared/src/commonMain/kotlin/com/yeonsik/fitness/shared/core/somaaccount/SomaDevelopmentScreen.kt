package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private enum class Form(val label: String) {
    LOGIN("로그인"), CREATE("계정 만들고 로그인"), SWITCH("계정 전환"), LINK("TERON 테스트 계정 확인 후 연결")
}

@Composable
internal fun SomaDevelopmentScreen(
    controller: SomaAccountController, bridge: SomaDevelopmentBridge, scope: CoroutineScope
) {
    val state by controller.state.collectAsState()
    val blocked by bridge.vaultBlocked.collectAsState()
    val env = state.environment ?: return
    val account = (state.session as? SomaSessionState.SignedIn)?.account
    LaunchedEffect(controller) {
        if (!controller.state.value.busy) scope.launch { controller.restore() }
    }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("하나의 계정으로 SOMA 앱에 로그인", style = MaterialTheme.typography.titleMedium)
        Text("개발 환경 · 로컬 SOMA Foundation(${env.baseUrl})에만 연결해요. @example.test 테스트 이메일을 사용하세요. " +
            "이메일 확인·비밀번호 재설정은 아직 없어요. 실제 이메일이나 비밀번호를 입력하지 마세요.",
            color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("soma-dev-notice"))
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("soma-operation"))
        if (blocked) {
            Text(SomaFailure.STORAGE.message(state.product), color = MaterialTheme.colorScheme.error)
            Action("보안 저장소 다시 확인", state.busy) { scope.launch { controller.restore() } }
            return@Column
        }
        state.failure?.let { Text(it.message(state.product), color = MaterialTheme.colorScheme.error) }
        state.notice?.let { Text(it.message(state.product), color = MaterialTheme.colorScheme.primary) }
        when {
            state.session == SomaSessionState.Restoring -> Text("저장된 로그인 확인 중")
            state.session == SomaSessionState.SignedOut -> {
                Text("SOMA 계정에 로그인해도 TERON 기록은 이 기기에 그대로 있어요. 기록을 옮기거나 합치지 않아요.")
                var create by remember { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ create = false; controller.dismissMessages() }, Modifier.weight(1f),
                        enabled = !state.busy) { Text("로그인") }
                    OutlinedButton({ create = true; controller.dismissMessages() }, Modifier.weight(1f),
                        enabled = !state.busy) { Text("계정 만들기") }
                }
                Credentials(if (create) Form.CREATE else Form.LOGIN, env, state.busy, controller, scope)
            }
            account != null -> key(account.somaUserId) {
                Text(account.displayName ?: "이름 확인 전", style = MaterialTheme.typography.titleLarge)
                Text(account.email)
                SelectionContainer { Text("SOMA 계정 ID\n${account.somaUserId}") }
                Text(if (account.verified) "SOMA 계정 연결 상태 · 서버에서 확인됨"
                    else "SOMA 계정 연결 상태 · 오프라인, 기기에 저장된 정보 (미확인)")
                Text("TERON 제품 연결", style = MaterialTheme.typography.titleMedium)
                var unlink by remember { mutableStateOf(false) }
                var logout by remember { mutableStateOf(false) }
                var switching by remember { mutableStateOf(false) }
                when (account.linkState) {
                    SomaLinkState.LINKED -> {
                        Text("연결됨")
                        account.productUid?.let { SelectionContainer { Text("연결된 TERON 테스트 계정 UID\n$it") } }
                        Action("연결 해제", state.busy) { unlink = true }
                    }
                    SomaLinkState.UNKNOWN -> Text("확인 전")
                    SomaLinkState.NOT_LINKED -> {
                        Text("연결 안 됨")
                        if (env.devProductProofEnabled && !switching) {
                            Text("개발용 TERON 테스트 계정만 연결해요. 실제 TERON 로그인과 Personal OS 계정은 바뀌지 않아요.")
                            Credentials(Form.LINK, env, state.busy, controller, scope)
                        } else if (!env.devProductProofEnabled) Text("이 환경에서는 TERON 테스트 계정 연결을 사용할 수 없어요.")
                    }
                }
                Text("기록 동기화 · 꺼짐", style = MaterialTheme.typography.titleMedium)
                Text("계정을 연결해도 TERON 기록은 전송하지 않아요. 로그인과 로그아웃은 이 앱에만 적용돼요.")
                Action("상태 새로고침", state.busy) { scope.launch { controller.refreshStatus() } }
                Action(if (switching) "전환 취소" else "다른 계정으로 전환", state.busy) {
                    switching = !switching
                    controller.dismissMessages()
                }
                if (switching) {
                    Text("전환하면 현재 계정의 TERON 세션을 종료해요. 로그인에 실패하면 현재 계정을 유지해요.")
                    Credentials(Form.SWITCH, env, state.busy, controller, scope)
                }
                Action("로그아웃", state.busy) { logout = true }
                if (unlink || logout) {
                    val unlinking = unlink
                    val dismiss = { unlink = false; logout = false }
                    AlertDialog(
                        onDismissRequest = dismiss,
                        title = { Text(if (unlinking) "TERON 연결을 해제할까요?" else "TERON에서 로그아웃할까요?") },
                        text = { Text(if (unlinking) "테스트 계정의 연결만 끊어요. 운동 기록과 로그인은 그대로예요. 같은 TERON 계정만 다시 연결할 수 있어요."
                            else "이 기기의 TERON 세션과 저장된 로그인 정보를 지워요. 운동 기록과 다른 앱의 로그인은 유지돼요.") },
                        confirmButton = {
                            TextButton({
                                dismiss()
                                scope.launch { if (unlinking) controller.unlink() else controller.signOut() }
                            }, enabled = !state.busy) { Text(if (unlinking) "연결 해제" else "로그아웃") }
                        },
                        dismissButton = { TextButton(dismiss) { Text("취소") } }
                    )
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun Action(title: String, busy: Boolean, action: () -> Unit) {
    OutlinedButton(action, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) { Text(title) }
}

@Composable
private fun Credentials(
    mode: Form, environment: SomaEnvironment, busy: Boolean, controller: SomaAccountController, scope: CoroutineScope
) {
    // Never persist credentials in saved state. Changing form or account destroys the old fields.
    var email by remember(mode) { mutableStateOf("") }
    var password by remember(mode) { mutableStateOf("") }
    var confirmation by remember(mode) { mutableStateOf("") }
    var display by remember(mode) { mutableStateOf("") }
    var error by remember(mode) { mutableStateOf<String?>(null) }
    val prefix = if (mode == Form.LINK) "TERON 테스트 계정 " else ""
    Field(prefix + "이메일", email, busy, KeyboardType.Email) { email = it; error = null }
    Field(prefix + "비밀번호", password, busy, KeyboardType.Password) { password = it; error = null }
    if (mode == Form.CREATE) {
        Field("비밀번호 확인", confirmation, busy, KeyboardType.Password) { confirmation = it; error = null }
        Field("표시 이름", display, busy, KeyboardType.Text) { display = it; error = null }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button({
        error = if (mode == Form.CREATE) {
            SomaAccountInput.emailError(email, environment) ?: SomaAccountInput.passwordError(password)
                ?: SomaAccountInput.confirmationError(password, confirmation) ?: SomaAccountInput.displayNameError(display)
        } else SomaAccountInput.loginError(email, password, environment)
        if (error == null) {
            val address = email
            val secret = password
            val name = display
            password = ""
            confirmation = ""
            scope.launch {
                when (mode) {
                    Form.CREATE -> controller.signUp(address, secret, name)
                    Form.LOGIN, Form.SWITCH -> controller.signIn(address, secret)
                    Form.LINK -> controller.linkTeronForDevelopment(address, secret)
                }
            }
        }
    }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) { Text(mode.label) }
}

@Composable
private fun Field(label: String, value: String, busy: Boolean, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None)
}
