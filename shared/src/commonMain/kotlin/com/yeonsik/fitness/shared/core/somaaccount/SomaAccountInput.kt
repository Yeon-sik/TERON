package com.yeonsik.fitness.shared.core.somaaccount

/** Client checks mirror the Foundation contract so users see errors before any request. */
object SomaAccountInput {
    /** Same pattern as Foundation `Credentials.email`; real mailboxes are rejected on purpose. */
    private val syntheticEmail = Regex("^[a-z0-9][a-z0-9._+-]{0,62}@example\\.test$")
    private val generalEmail = Regex("^[^\\s@]{1,64}@[^\\s@]+\\.[^\\s@]+$")
    private val controlCharacters = Regex("[\\u0000-\\u001f]")

    const val PASSWORD_MIN_CHARS = 12
    const val PASSWORD_MAX_BYTES = 72
    const val DISPLAY_NAME_MAX = 40

    fun normalizeEmail(raw: String) = raw.trim().lowercase()

    fun emailError(raw: String, environment: SomaEnvironment): String? {
        val email = normalizeEmail(raw)
        return when {
            email.isEmpty() -> "이메일을 입력하세요."
            environment.syntheticEmailOnly && !syntheticEmail.matches(email) ->
                "개발 서버는 @example.test 형식의 테스트 이메일만 받아요."
            !environment.syntheticEmailOnly && !generalEmail.matches(email) -> "이메일 형식을 확인하세요."
            else -> null
        }
    }

    fun passwordError(password: String): String? = when {
        password.length < PASSWORD_MIN_CHARS -> "비밀번호는 ${PASSWORD_MIN_CHARS}자 이상이어야 해요."
        password.encodeToByteArray().size > PASSWORD_MAX_BYTES -> "비밀번호가 너무 길어요. (UTF-8 ${PASSWORD_MAX_BYTES}바이트 이하)"
        else -> null
    }

    fun confirmationError(password: String, confirmation: String): String? =
        if (confirmation.isEmpty()) "비밀번호를 한 번 더 입력하세요."
        else if (password != confirmation) "비밀번호가 서로 달라요." else null

    fun displayNameError(raw: String): String? {
        val name = raw.trim()
        return when {
            name.isEmpty() -> "표시 이름을 입력하세요."
            name.length > DISPLAY_NAME_MAX -> "표시 이름은 ${DISPLAY_NAME_MAX}자 이하로 입력하세요."
            controlCharacters.containsMatchIn(name) -> "표시 이름에 쓸 수 없는 문자가 있어요."
            else -> null
        }
    }

    /** Fast path for login, where the server performs the authoritative check. */
    fun loginError(email: String, password: String, environment: SomaEnvironment): String? =
        emailError(email, environment) ?: if (password.isEmpty()) "비밀번호를 입력하세요."
        else if (password.encodeToByteArray().size > PASSWORD_MAX_BYTES) passwordError(password) else null
}

fun SomaFailure.message(product: SomaProduct): String = when (this) {
    SomaFailure.AUTH_FAILED -> "이메일 또는 비밀번호가 맞지 않아요."
    SomaFailure.DUPLICATE_ACCOUNT -> "이미 가입된 이메일이에요. 로그인해 주세요."
    SomaFailure.INVALID_INPUT -> "입력 형식이 SOMA 계정 조건에 맞지 않아요."
    SomaFailure.SESSION_EXPIRED -> "로그인이 만료됐어요. 다시 로그인해 주세요."
    SomaFailure.NOT_PERMITTED -> "이 작업을 할 권한이 없어요."
    SomaFailure.PRODUCT_PROOF_FAILED -> "${product.label} 테스트 계정을 확인하지 못했어요. 이메일과 비밀번호를 확인하세요."
    SomaFailure.LINK_CONFLICT -> "이 ${product.label} 계정은 이미 다른 SOMA 계정과 연결돼 있어요."
    SomaFailure.RATE_LIMITED -> "요청이 많아요. 잠시 후 다시 시도해 주세요."
    SomaFailure.SERVER_UNAVAILABLE -> "SOMA 서버에 일시적인 문제가 있어요. 잠시 후 다시 시도해 주세요."
    SomaFailure.NETWORK -> "SOMA 서버에 연결할 수 없어요. 네트워크와 개발 서버 실행 상태를 확인하세요."
    SomaFailure.UNEXPECTED_RESPONSE -> "SOMA 서버 응답을 확인할 수 없어요."
    SomaFailure.ACCOUNT_CHANGED -> "계정이 바뀌어 이전 요청 결과를 버렸어요. 다시 시도해 주세요."
    SomaFailure.STORAGE -> "기기 보안 저장소에 로그인 정보를 저장하지 못했어요."
    SomaFailure.NOT_CONFIGURED -> "이 빌드에는 사용할 수 있는 SOMA 계정 서버가 없어요."
}

fun SomaNotice.message(product: SomaProduct): String = when (this) {
    SomaNotice.SIGNED_UP -> "SOMA 계정을 만들고 ${product.label}에 로그인했어요."
    SomaNotice.SIGNED_IN -> "SOMA 계정으로 로그인했어요."
    SomaNotice.SWITCHED -> "다른 SOMA 계정으로 전환했어요. 이전 계정의 세션을 종료했어요."
    SomaNotice.SIGNED_OUT -> "${product.label}에서 로그아웃했어요. 다른 앱의 로그인은 그대로예요."
    SomaNotice.SIGNED_OUT_LOCAL_ONLY -> "이 기기에서 로그아웃했어요. 서버에 알리지 못해 세션은 만료 시각까지 남을 수 있어요."
    SomaNotice.SESSION_EXPIRED -> "로그인이 만료돼 이 기기에서 로그아웃했어요."
    SomaNotice.VERIFIED -> "계정 상태를 확인했어요."
    SomaNotice.LINKED -> "${product.label}과 SOMA 계정을 연결했어요. 기록 동기화는 켜지지 않았어요."
    SomaNotice.UNLINKED -> "${product.label} 연결을 해제했어요. 이 기기의 기록은 그대로예요."
}
