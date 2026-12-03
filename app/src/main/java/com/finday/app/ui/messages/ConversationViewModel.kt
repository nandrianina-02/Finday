package com.finday.app.ui.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.finday.app.AppContainer
import com.finday.app.core.util.Category
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.Message
import com.finday.app.data.sms.SendResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.finday.app.data.mms.Attachment
import com.finday.app.data.mms.MmsRepository
import com.finday.app.data.mms.PendingShare

internal enum class ConversationEvent { SEND_FAILED, NO_PERMISSION, RETRY_FAILED, DELETE_FAILED, TOO_BIG, ATTACH_FAILED }

/**
 * État d'une discussion. Les messages sont chargés par pages de 300 : une
 * conversation de plusieurs milliers de SMS s'ouvre aussi vite qu'une courte
 * (CDC 20).
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class ConversationViewModel(
    private val c: AppContainer,
    threadIdArg: Long,
    private val addressArg: String?,
    bodyArg: String?,
) : ViewModel() {

    private val _thread = MutableStateFlow(threadIdArg)
    val threadId: StateFlow<Long> = _thread

    private val _addresses = MutableStateFlow(listOfNotNull(addressArg?.takeIf { it.isNotBlank() }))
    val addresses: StateFlow<List<String>> = _addresses

    private val limit = MutableStateFlow(PAGE)

    private val _attachments = MutableStateFlow<List<Attachment>>(emptyList())
    /** Photos jointes : présentes, le message part en MMS (CDC 8). */
    val attachments: StateFlow<List<Attachment>> = _attachments

    fun addAttachment(a: Attachment?) {
        if (a == null) {
            _events.tryEmit(ConversationEvent.ATTACH_FAILED)
            return
        }
        if (_attachments.value.none { it.uri == a.uri } && _attachments.value.size < 5) {
            _attachments.value = _attachments.value + a
        }
    }

    fun removeAttachment(a: Attachment) {
        _attachments.value = _attachments.value - a
    }

    /** Texte en cours de saisie, conservé comme brouillon (CDC 7). */
    val text = MutableStateFlow(bodyArg.orEmpty())

    private val _blocked = MutableStateFlow(false)
    val blocked: StateFlow<Boolean> = _blocked

    private val _events = MutableSharedFlow<ConversationEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<ConversationEvent> = _events

    private var pret = false

    init {
        // Photos ou vidéos partagées depuis une autre application (CDC 7).
        PendingShare.take().takeIf { it.isNotEmpty() }?.let { _attachments.value = it }
    }

    val messages: StateFlow<List<Message>?> = combine(_thread, limit) { t, l -> t to l }
        .flatMapLatest { (t, l) -> if (t <= 0L) flowOf<List<Message>?>(emptyList()) else c.sms.observeMessages(t, l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val conversation: StateFlow<Conversation?> = combine(c.sms.conversations, _thread) { l, t ->
        if (t <= 0L) null else l?.firstOrNull { it.threadId == t }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun draftKey(): String =
        if (_thread.value > 0) _thread.value.toString() else "a:" + _addresses.value.firstOrNull().orEmpty()

    init {
        viewModelScope.launch {
            if (_thread.value <= 0 && !addressArg.isNullOrBlank()) {
                val t = c.sms.threadIdFor(listOf(addressArg))
                if (t > 0) _thread.value = t
            }
            if (_thread.value > 0 && _addresses.value.isEmpty()) {
                _addresses.value = c.sms.addressesOf(_thread.value)
            }
            if (bodyArg.isNullOrBlank() && text.value.isEmpty()) {
                c.sms.draft(draftKey())?.let { if (text.value.isEmpty()) text.value = it }
            }
            pret = true
            _addresses.value.singleOrNull()?.let { _blocked.value = c.blocks.isBlocked(it) }
        }
        // Brouillon enregistré après 600 ms sans frappe.
        viewModelScope.launch {
            text.drop(1).debounce(600).collect { if (pret) c.sms.saveDraft(draftKey(), it) }
        }
    }

    /** Clés des messages importants, pour l'étoile des bulles. */
    val starredKeys: StateFlow<Set<String>> = c.sms.observeStarredKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setStarred(m: Message, starred: Boolean) {
        c.scope.launch { c.sms.setStarred(m, starred) }
    }

    /**
     * Recherche dans la conversation : on charge tout l'historique (jusqu'à
     * une limite large) pour que les messages anciens soient trouvés aussi.
     */
    fun loadAllForSearch() {
        if (limit.value < SEARCH_LIMIT) limit.value = SEARCH_LIMIT
    }

    /** Sourdine de la conversation jusqu'à [until] ; 0 la lève. */
    fun setMuted(until: Long) {
        val t = _thread.value
        if (t > 0) c.scope.launch { c.sms.setMuted(listOf(t), until) }
    }

    /** Conversation privée : cachée de la liste principale. */
    fun setHidden(hidden: Boolean) {
        val t = _thread.value
        if (t > 0) c.scope.launch { c.sms.setHidden(listOf(t), hidden) }
    }

    fun loadMore() {
        val n = messages.value?.size ?: return
        if (n >= limit.value) limit.value += PAGE
    }

    /** Messages programmés de cette conversation, affichés au-dessus de la saisie. */
    val scheduled: StateFlow<List<com.finday.app.data.schedule.Scheduled>> = _thread
        .flatMapLatest { t -> if (t <= 0L) flowOf(emptyList()) else c.scheduled.observeThread(t) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Programme le texte saisi pour [at] (texte seul : les MMS ne sont pas programmables). */
    fun schedule(at: Long, subscriptionId: Int) {
        val corps = text.value.trim()
        val dest = _addresses.value
        if (corps.isEmpty() || dest.isEmpty()) return
        text.value = ""
        c.scope.launch {
            c.sms.deleteDraft(draftKey())
            var t = _thread.value
            if (t <= 0L) {
                t = c.sms.threadIdFor(dest)
                if (t > 0) _thread.value = t
            }
            c.scheduled.schedule(t, dest, corps, subscriptionId, at)
        }
    }

    fun send(subscriptionId: Int) {
        val corps = text.value.trim()
        val dest = _addresses.value
        val pieces = _attachments.value
        if (corps.isEmpty() && pieces.isEmpty() || dest.isEmpty()) return
        text.value = ""
        _attachments.value = emptyList()
        c.scope.launch {
            c.sms.deleteDraft(draftKey())
            val resultat = if (pieces.isNotEmpty()) c.mms.send(dest, corps, pieces, subscriptionId)
            else c.smsSender.send(dest, corps, subscriptionId)
            when (resultat) {
                SendResult.Queued -> Unit
                SendResult.NoPermission -> _events.emit(ConversationEvent.NO_PERMISSION)
                SendResult.Failed(MmsRepository.ECHEC_TAILLE) -> {
                    // On rend les pièces pour que l'utilisateur en retire une.
                    _attachments.value = pieces
                    if (text.value.isEmpty()) text.value = corps
                    _events.emit(ConversationEvent.TOO_BIG)
                }
                else -> _events.emit(ConversationEvent.SEND_FAILED)
            }
            if (_thread.value <= 0) {
                val t = c.sms.threadIdFor(dest)
                if (t > 0) _thread.value = t
            }
        }
    }

    fun retry(m: Message) {
        c.scope.launch {
            if (c.smsSender.retry(m) != SendResult.Queued) _events.emit(ConversationEvent.RETRY_FAILED)
        }
    }

    fun deleteMessage(m: Message) {
        viewModelScope.launch {
            if (!c.sms.deleteMessage(m)) _events.emit(ConversationEvent.DELETE_FAILED)
        }
    }

    fun markRead() {
        val t = _thread.value
        if (t <= 0) return
        viewModelScope.launch {
            c.sms.markRead(t)
            c.messageNotifier.cancel(t)
        }
    }

    fun toggleBlock() {
        val a = _addresses.value.singleOrNull() ?: return
        viewModelScope.launch {
            if (_blocked.value) c.blocks.unblock(a) else c.blocks.block(a)
            _blocked.value = c.blocks.isBlocked(a)
        }
    }

    fun setArchived(archived: Boolean) {
        val t = _thread.value
        if (t > 0) viewModelScope.launch { c.sms.setArchived(listOf(t), archived) }
    }

    fun setCategory(category: Category) {
        val a = _addresses.value.singleOrNull() ?: return
        viewModelScope.launch { c.sms.setCategory(a, category) }
    }

    fun deleteConversation(onDone: () -> Unit) {
        val t = _thread.value
        if (t <= 0) return
        c.scope.launch {
            c.sms.deleteThreads(listOf(t))
            c.messageNotifier.cancel(t)
        }
        onDone()
    }

    override fun onCleared() {
        // La portée du ViewModel est déjà annulée : on enregistre dans celle de l'application.
        if (pret) {
            val cle = draftKey()
            val brouillon = text.value
            c.scope.launch { c.sms.saveDraft(cle, brouillon) }
        }
    }

    companion object {
        const val PAGE = 300

        /** Messages chargés au plus pour une recherche dans la conversation. */
        const val SEARCH_LIMIT = 5_000
    }
}
