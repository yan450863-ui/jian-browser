package com.cookiejarapps.android.smartcookieweb.browser

import android.content.Context
import android.util.Log
import androidx.annotation.MainThread
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import cn.jianbrowser.core.SiteConnection
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.appservices.RustComponentsInitializer
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SecurityInfo
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.engine.prompt.PromptRequest.SaveLoginPrompt
import mozilla.components.concept.engine.prompt.PromptRequest.SelectLoginPrompt
import mozilla.components.concept.storage.LoginEntry
import mozilla.components.concept.storage.Login
import mozilla.components.concept.storage.LoginHint
import mozilla.components.lib.dataprotect.SecureAbove22Preferences
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import mozilla.components.service.sync.logins.SyncableLoginsStorage
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult

internal class JianPasswords(context: Context, private val scope: CoroutineScope) : Middleware<BrowserState, BrowserAction> {
    private val preferences = UserPreferences(context)
    private val storage by lazy {
        // Initialize App Services before the first access to the encrypted login database.
        RustComponentsInitializer.init()
        SyncableLoginsStorage(context, lazy { SecureAbove22Preferences(context, "jian_password_keys") })
    }

    @get:MainThread
    @set:MainThread
    var presenter: Presenter? = null

    interface Presenter {
        fun show(offer: Offer)
        fun remove(sessionId: String, promptId: String)
    }

    class Offer(
        val sessionId: String,
        val site: String,
        val request: SaveLoginPrompt,
        val entry: LoginEntry,
        val isCurrent: () -> Boolean,
    )

    data class SavedAccount(val id: String, val origin: String, val username: String)

    class FillOffer(
        val page: TabSessionState,
        val site: String,
        val accounts: List<SavedAccount>,
        val request: SelectLoginPrompt,
        val isCurrent: () -> Boolean,
    )

    private val _fillOffer = MutableStateFlow<FillOffer?>(null)
    val fillOffer = _fillOffer.asStateFlow()

    suspend fun accounts(): List<SavedAccount> = withContext(Dispatchers.IO) {
        try {
            storage.list().map { SavedAccount(it.guid, it.origin, it.username) }
                .sortedWith(compareBy(SavedAccount::origin, SavedAccount::username))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            reportStorageFailure("read", error)
            throw error
        }
    }

    suspend fun remove(id: String): Boolean = withContext(Dispatchers.IO) { storage.delete(id) }

    suspend fun reveal(id: String): String? = withContext(Dispatchers.IO) { storage.get(id)?.password }

    private suspend fun accountsForSite(site: String, baseDomain: String): List<SavedAccount> = withContext(Dispatchers.IO) {
        try {
            storage.getByBaseDomain(baseDomain).filter { it.matchesFillSite(site) }
                .map { SavedAccount(it.guid, it.origin, it.username) }.sortedBy(SavedAccount::username)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            reportStorageFailure("lookup", error)
            throw error
        }
    }

    fun autocompleteStorage(selectedTab: () -> TabSessionState?) = object : Autocomplete.StorageDelegate {
        override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>> {
            val result = GeckoResult<Array<Autocomplete.LoginEntry>>()
            scope.launch {
                val tab = selectedTab()?.takeUnless { it.content.private || it.contextId != null }
                val site = tab?.let { passwordOrigin(it.content.url) }
                val host = site?.let { URI(it).host }
                val rows = if (site != null && host != null &&
                    (host.equals(domain, ignoreCase = true) || host.endsWith(".$domain", ignoreCase = true))
                ) passwordResult { accountsForSite(site, domain) }.orEmpty() else emptyList()
                if (site != null) {
                    Log.d("JianPasswordFill", if (rows.isEmpty()) "Native lookup found no matching account"
                        else "Native lookup found matching accounts")
                }
                val current = selectedTab()
                result.complete(if (tab != null && current?.id == tab.id && current.content.url == tab.content.url &&
                    current.engineState.engineSession === tab.engineState.engineSession
                ) rows.map {
                    Autocomplete.LoginEntry.Builder()
                        .guid(it.id)
                        .origin(it.origin)
                        .formActionOrigin(site)
                        .username(it.username)
                        // Gecko needs a candidate value. Keep the real password behind device verification.
                        .password("\u2022")
                        .build()
                }.toTypedArray() else emptyArray())
            }
            return result
        }

        override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>> = GeckoResult.fromValue(emptyArray())
    }

    suspend fun accountForFill(account: SavedAccount, site: String): Login? = withContext(Dispatchers.IO) {
        storage.get(account.id)?.takeIf { it.username == account.username && it.matchesFillSite(site) }
    }

    @MainThread
    fun finishFill(offer: FillOffer) {
        if (_fillOffer.value !== offer) return
        _fillOffer.value = null
        offer.request.onDismiss()
    }

    enum class SaveAction { CREATE, UPDATE, UNCHANGED }

    suspend fun saveAction(offer: Offer): SaveAction = withContext(Dispatchers.IO) {
        val stored = storage.findLoginToUpdate(offer.entry)
        when {
            stored == null || !stored.matchesFillSite(offer.site) ||
                stored.username != offer.entry.username -> SaveAction.CREATE
            stored.password == offer.entry.password -> SaveAction.UNCHANGED
            else -> SaveAction.UPDATE
        }
    }

    @MainThread
    fun save(offer: Offer, onResult: (Boolean) -> Unit) {
        if (!offer.isCurrent()) {
            Log.w("JianPasswords", "save rejected [stale_offer]")
            offer.request.onDismiss()
            return
        }
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) { storage.addOrUpdate(offer.entry) }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                reportStorageFailure("save", error)
                false
            }
            if (saved) offer.request.onConfirm(offer.entry) else offer.request.onDismiss()
            onResult(saved)
        }
    }

    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        when (action) {
            is ContentAction.UpdatePromptRequestAction -> when (val prompt = action.promptRequest) {
                is SaveLoginPrompt -> {
                    val stateAtRequest = store.state
                    scope.launch { offer(store, stateAtRequest, action.sessionId, prompt) }
                    return
                }
                is SelectLoginPrompt -> {
                    val stateAtRequest = store.state
                    scope.launch { offerFill(store, stateAtRequest, action.sessionId, prompt) }
                    return
                }
                else -> Unit
            }
            is ContentAction.ConsumePromptRequestAction -> when (action.promptRequest) {
                is SaveLoginPrompt, is SelectLoginPrompt -> {
                    scope.launch { removePrompt(action.sessionId, action.promptRequest.uid) }
                    return
                }
                else -> Unit
            }
            is ContentAction.ReplacePromptRequestAction -> {
                val prompt = action.promptRequest
                if (prompt is SaveLoginPrompt || prompt is SelectLoginPrompt) {
                    val stateAtRequest = store.state
                    scope.launch {
                        removePrompt(action.sessionId, action.previousPromptUid)
                        if (prompt is SaveLoginPrompt) offer(store, stateAtRequest, action.sessionId, prompt)
                        if (prompt is SelectLoginPrompt) offerFill(store, stateAtRequest, action.sessionId, prompt)
                    }
                    return
                }
            }
            else -> Unit
        }
        next(action)
    }

    private fun removePrompt(sessionId: String, promptId: String) {
        presenter?.remove(sessionId, promptId)
        val current = _fillOffer.value
        if (current?.page?.id == sessionId && current.request.uid == promptId) _fillOffer.value = null
    }

    private fun offerFill(
        store: Store<BrowserState, BrowserAction>,
        stateAtRequest: BrowserState,
        sessionId: String,
        request: SelectLoginPrompt,
    ) {
        val page = stateAtRequest.selectedTab?.takeIf { it.id == sessionId }
        val site = page?.let(::passwordFillSite)
        val session = page?.engineState?.engineSession
        if (page == null || site == null || session == null) {
            Log.d("JianPasswordFill", "Native picker skipped for unavailable page")
            request.onDismiss()
            return
        }

        fun isCurrent(): Boolean = store.state.selectedTab?.let {
            it.id == page.id && it.engineState.engineSession === session && it.content.url == page.content.url &&
                it.content.loadRequest == page.content.loadRequest && passwordFillSite(it) == site
        } == true

        val accounts = request.logins.filter {
            it.hint == LoginHint.MATCHING_ORIGIN && it.matchesFillSite(site)
        }.map { SavedAccount(it.guid, it.origin, it.username) }.distinctBy { it.id }.sortedBy { it.username }
        if (accounts.isEmpty() || !isCurrent()) {
            Log.d("JianPasswordFill", "Native picker skipped without current same-origin options")
            request.onDismiss()
            return
        }
        _fillOffer.value?.let { finishFill(it) }
        _fillOffer.value = FillOffer(page, site, accounts, request, ::isCurrent)
    }

    private fun offer(
        store: Store<BrowserState, BrowserAction>,
        stateAtRequest: BrowserState,
        sessionId: String,
        request: SaveLoginPrompt,
    ) {
        val tab = stateAtRequest.selectedTab?.takeIf { it.id == sessionId }
        val engine = tab?.engineState?.engineSession
        val entry = request.logins.singleOrNull()
        val site = tab?.let { passwordOrigin(it.content.url) }
        val target = presenter
        if (tab == null || tab.content.private || tab.contextId != null || engine == null || entry == null ||
            site == null || target == null || !maySavePasswordForSite(site, entry)
        ) {
            request.onDismiss()
            return
        }
        val normalizedEntry = entry.copy(formActionOrigin = entry.formActionOrigin ?: site)

        fun isCurrent(): Boolean {
            if (!preferences.saveSitePasswords || presenter !== target) return false
            val current = store.state.selectedTab ?: return false
            if (current.id != sessionId || current.content.private || current.contextId != null ||
                current.engineState.engineSession !== engine || current.engineState.crashed
            ) return false
            val content = current.content
            val security = content.securityInfo as? SecurityInfo.Secure ?: return false
            return passwordOrigin(content.url) == site &&
                SiteConnection.forPage(content.url, security.host, true, false).status == SiteConnection.Status.VERIFIED
        }

        if (isCurrent()) target.show(Offer(sessionId, site, request, normalizedEntry, ::isCurrent)) else request.onDismiss()
    }
}

/** Report only a fixed operation and exception class/category; messages may contain credentials. */
private fun reportStorageFailure(operation: String, error: Exception) {
    val kind = when (error.javaClass.simpleName) {
        "InvalidRecordException", "InvalidRecord" -> "invalid_record"
        "InvalidKey", "InvalidKeyException" -> "invalid_key"
        "KeyStoreException", "SecurityException", "GeneralSecurityException" -> "keystore_or_security"
        "IOException" -> "io"
        "LoginsApiException" -> "storage_api"
        else -> "unexpected"
    }
    Log.w("JianPasswords", "storage $operation failed [$kind] ${error.javaClass.name}")
}

internal fun passwordOrigin(url: String): String? {
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null) return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val port = uri.port
    if (port !in -1..65535 || port == 0) return null
    return if (port == -1 || port == 443) "https://$host" else "https://$host:$port"
}

internal fun maySavePasswordForSite(site: String, entry: LoginEntry): Boolean =
    entry.password.isNotEmpty() && entry.httpRealm == null && passwordOrigin(entry.origin) == site &&
        (entry.formActionOrigin == null || entry.formActionOrigin?.let(::passwordOrigin) == site)

private fun Login.matchesFillSite(site: String): Boolean =
    password.isNotEmpty() && httpRealm == null && passwordOrigin(origin) == site &&
        (formActionOrigin == null || formActionOrigin?.let(::passwordOrigin) == site)

internal suspend fun <Result : Any> passwordResult(block: suspend () -> Result?): Result? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
