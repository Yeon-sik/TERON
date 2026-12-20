package com.yeonsik.fitnessapp.feature.somaaccount

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yeonsik.fitness.shared.core.somaaccount.SomaAccountController
import com.yeonsik.fitness.shared.core.somaaccount.SomaAccountUiState
import com.yeonsik.fitness.shared.core.somaaccount.SomaEnvironment
import com.yeonsik.fitness.shared.core.somaaccount.SomaIdentityApi
import com.yeonsik.fitness.shared.core.somaaccount.SomaProduct
import com.yeonsik.fitnessapp.BuildConfig
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** TERON's SOMA account. Independent of the Personal OS / Supabase login and local records. */
internal object TeronSomaAccount {
    val environment: SomaEnvironment?
        get() = SomaEnvironment.fromBuild(BuildConfig.SOMA_IDENTITY_ENV, BuildConfig.SOMA_DEV_PRODUCT_PROOF)

    fun controller(application: Application): SomaAccountController {
        val environment = environment
        val api = environment?.let { SomaIdentityApi(AndroidSomaTransport(it.baseUrl), SomaProduct.TERON) }
        return SomaAccountController(
            environment = environment,
            product = SomaProduct.TERON,
            api = api,
            vault = AndroidSomaSessionVault(application),
            nowEpochSeconds = { System.currentTimeMillis() / 1000 },
        )
    }
}

internal class SomaAccountViewModel(application: Application) : AndroidViewModel(application) {
    private val controller = TeronSomaAccount.controller(application)
    val state: StateFlow<SomaAccountUiState> = controller.state

    init {
        viewModelScope.launch { controller.restore() }
    }

    fun signUp(email: String, password: String, displayName: String) =
        launch { controller.signUp(email, password, displayName) }

    fun signIn(email: String, password: String) = launch { controller.signIn(email, password) }
    fun signOut() = launch { controller.signOut() }
    fun refresh() = launch { controller.refreshStatus() }
    fun linkDevelopmentTeron(email: String, password: String) =
        launch { controller.linkTeronForDevelopment(email, password) }

    fun unlink() = launch { controller.unlink() }
    fun dismiss() = controller.dismissMessages()

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
