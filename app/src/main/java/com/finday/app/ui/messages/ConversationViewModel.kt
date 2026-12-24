package com.finday.app.ui.messages

import com.finday.app.R
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.ArchivesLogique
import com.finday.app.unichat.ModeEcritureInternet
import com.finday.app.core.sons.DernierMessage
import com.finday.app.core.sons.LogiqueSons
import com.finday.app.core.sons.Son
import com.finday.app.unichat.ContactInternet
import com.finday.app.unichat.CitationInternet
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.MessageInternet
import com.finday.app.unichat.extraitCitation
import com.finday.app.unichat.donnees.EtatChiffrement
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.finday.app.AppContainer
import com.finday.app.core.util.Category
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.Message
import com.finday.app.data.sms.SendResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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

internal enum class ConversationEvent { SEND_FAILED, NO_PERMISSION, RETRY_FAILED, DELETE_FAILED, TOO_BIG, ATTACH_FAILED, SENT_BY_SMS, SENT_BY_INTERNET, ACTION_FAILED, TOO_MANY_ATTACHMENTS }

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

    /**
     * Compte sans numéro (« unichat:<id> ») ou groupe Internet (« groupe:<id> ») : la conversation
     * n'a ni fil SMS ni numéro. Aucun chemin SMS (fil système, envoi, blocage, programmation)
     * ne doit la toucher ; seul le canal Internet existe.
     */
    private val idCompteInterne = AdresseInterne.idCompte(addressArg)
    private val idGroupe = AdresseInterne.idGroupe(addressArg)
    val internetSeul: Boolean = idCompteInterne != null || idGroupe != null
    val estGroupe: Boolean = idGroupe != null

    /** Compte sans numéro de cette conversation, pour l'appel Internet (le correspondant joignable passe par [contactInternet]). */
    val compteInterne: String? = idCompteInterne

    /** Identifiant du groupe Internet, pour ouvrir ses infos. */
    val groupeId: String? = idGroupe

    /** Nom UniChat du compte ou nom du groupe, quand la conversation est interne. */
    val nomInterne: StateFlow<String?> = when {
        idGroupe != null -> c.internet.nomGroupe(idGroupe)
        idCompteInterne != null -> c.internet.nomPersonne(idCompteInterne)
        else -> flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val limit = MutableStateFlow(PAGE)

    private val _attachments = MutableStateFlow<List<Attachment>>(emptyList())
    /** Photos jointes : présentes, le message part en MMS (CDC 8). */
    val attachments: StateFlow<List<Attachment>> = _attachments

    fun addAttachment(a: Attachment?) {
        if (a == null) {
            _events.tryEmit(ConversationEvent.ATTACH_FAILED)
            return
        }
        if (_attachments.value.any { it.uri == a.uri }) return
        if (_attachments.value.size < 5) {
            _attachments.value = _attachments.value + a
        } else {
            // Ajout refusé : sans avis, la personne croyait sa sixième pièce jointe partie avec le message.
            _events.tryEmit(ConversationEvent.TOO_MANY_ATTACHMENTS)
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

    private val messagesSms = combine(_thread, limit) { t, l -> t to l }
        .flatMapLatest { (t, l) -> if (t <= 0L) flowOf<List<Message>?>(emptyList()) else c.sms.observeMessages(t, l) }

    /**
     * Compte Internet du correspondant (Finday ou UniChat), si la messagerie
     * Internet est active et que la conversation n'a qu'un destinataire.
     */
    val contactInternet: StateFlow<ContactInternet?> =
        combine(_addresses, c.internet.contactsInternet, c.internet.etat) { adresses, _, etat ->
            if (etat is EtatCompte.Connecte && adresses.size == 1) c.internet.contactPour(adresses.first()) else null
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Correspondant à un seul numéro, pas joignable par Internet alors que la messagerie est
     * connectée : on peut l'inviter sur Finday (feuille de partage, jamais de SMS automatique).
     */
    val peutInviter: StateFlow<Boolean> =
        combine(_addresses, c.internet.contactsInternet, c.internet.etat) { adresses, _, etat ->
            etat is EtatCompte.Connecte && adresses.size == 1 && PhoneNumbers.isDialable(adresses.first()) &&
                c.internet.contactPour(adresses.first()) == null
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Choix « SMS » forcé par l'utilisateur pour cette conversation (sinon : automatique). */
    private val _forcerSms = MutableStateFlow(false)
    val forcerSms: StateFlow<Boolean> = _forcerSms

    fun basculerCanal() {
        _forcerSms.value = !_forcerSms.value
    }

    /**
     * Compte Internet de la discussion que j'ai bloqué : le serveur refuserait
     * mes envois, la saisie par Internet est donc retirée (bandeau à la place).
     */
    val compteBloque: StateFlow<Boolean> =
        (
            idCompteInterne?.let { c.internet.blocages.estBloque(it) }
                ?: contactInternet.flatMapLatest { ci -> ci?.let { c.internet.blocages.estBloque(it.utilisateurId) } ?: flowOf(false) }
            ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Canal automatique : Internet si le correspondant y est joignable et le chiffrement prêt, sinon SMS. */
    val parInternet: StateFlow<Boolean> =
        combine(contactInternet, c.internet.chiffrement, _forcerSms, c.internet.messagerieAutorisee, compteBloque) { ci, chiffrement, force, autorisee, bloque ->
            // Messagerie Internet suspendue par l'administration, ou compte bloqué : tout part par SMS.
            ci != null && chiffrement == EtatChiffrement.PRET && !force && autorisee && !bloque
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val messagesInternet = contactInternet.flatMapLatest { ci ->
        if (ci == null) flowOf(emptyList()) else c.internet.messages(ci.utilisateurId)
    }

    private val messagesGroupe = if (idGroupe != null) c.internet.messagesGroupe(idGroupe) else flowOf(emptyList<com.finday.app.unichat.MessageInternet>())

    /**
     * Correspondant Internet, même sans compte connecté : les discussions gardées d'un compte déconnecté
     * ou ancien se rattachent à lui. Lecture seule, jamais utilisé pour écrire.
     */
    private val correspondantGarde: Flow<ContactInternet?> = combine(_addresses, c.internet.contactsInternet) { adresses, _ ->
        if (adresses.size == 1) c.internet.contactPour(adresses.first()) else null
    }

    /** Messages de cette discussion lus dans la base des comptes qui ne sont pas ouverts, marqués par leur compte. */
    private val messagesArchives: Flow<List<Message>> = correspondantGarde.flatMapLatest { ci ->
        val inconnu = c.context.getString(R.string.internet_auteur_inconnu)
        when {
            idGroupe != null -> c.internet.messagesGroupeArchives(idGroupe).map { l -> l.map { it.versMessage(_thread.value, addressArg.orEmpty(), inconnu) } }
            ci != null -> c.internet.messagesArchives(ci.utilisateurId).map { l -> l.map { it.versMessage(_thread.value, ci.numero) } }
            else -> flowOf(emptyList())
        }
    }

    val messages: StateFlow<List<Message>?> = combine(messagesSms, messagesInternet, messagesGroupe, contactInternet, messagesArchives) { sms, internet, groupe, ci, gardes ->
        if (sms == null) return@combine null
        if (idGroupe != null) {
            val inconnu = c.context.getString(R.string.internet_auteur_inconnu)
            return@combine (groupe.map { it.versMessage(_thread.value, addressArg.orEmpty(), inconnu) } + gardes).sortedByDescending { it.date }
        }
        val vivants = if (internet.isEmpty() || ci == null) sms else (sms + internet.map { it.versMessage(_thread.value, ci.numero) }).sortedByDescending { it.date }
        if (gardes.isEmpty()) vivants else (vivants + gardes).sortedByDescending { it.date }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Ce que la zone d'écriture permet pour la partie Internet : un groupe d'un ancien compte, ou un
     * correspondant sans numéro quand aucun compte n'est connecté, se lisent sans pouvoir y écrire ;
     * pour un numéro, les SMS restent possibles et un avis signale le compte déconnecté.
     */
    val modeEcriture: StateFlow<ModeEcritureInternet> =
        combine(c.internet.etat, c.internet.conversationsGroupes(), messagesArchives) { etat, groupesVivants, gardes ->
            ArchivesLogique.modeEcriture(
                groupe = idGroupe != null,
                sansNumero = idCompteInterne != null,
                compteConnecte = etat is EtatCompte.Connecte,
                groupeVivant = idGroupe != null && groupesVivants.any { it.id == idGroupe },
                aDesArchives = gardes.isNotEmpty(),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModeEcritureInternet.LIBRE)

    // --- Sons de la discussion -----------------------------------------------------------------

    private var dernierVu: DernierMessage? = null
    private var affichageA = 0L

    init {
        // Chargé dès l'ouverture : le premier son ne doit pas attendre le décodage.
        c.sons.precharger()
    }

    /**
     * Appelé par l'écran quand la liste affichée change : un message reçu dans la discussion ouverte (là
     * où aucune notification ne s'affiche) fait entendre le son de réception. Le premier affichage et
     * les changements dus au chargement n'en font jamais entendre (voir [LogiqueSons.sonDeReception]).
     */
    fun messagesAffiches(liste: List<Message>?, visible: Boolean) {
        if (liste == null) return
        val maintenant = android.os.SystemClock.elapsedRealtime()
        val courant = liste.firstOrNull()?.let { DernierMessage(it.key, it.date, !it.isOutgoing) }
        val precedent = dernierVu
        if (precedent == null && affichageA == 0L) {
            affichageA = maintenant
            dernierVu = courant ?: DernierMessage("", 0L, false)
            return
        }
        val son = LogiqueSons.sonDeReception(precedent, courant, visible, maintenant - affichageA)
        // Le repère suit toujours le plus récent : après une suppression, le message suivant est comparé à l'état affiché.
        if (courant != null) dernierVu = courant
        if (son != null) c.sons.jouer(son)
    }

    // --- Actions propres aux messages Internet : réponse, réaction, modification, suppression (CDC 14.3) ---

    /** Messages Internet par identifiant : réactions, citation et « modifié » que le message affiché ne porte pas. */
    val details: StateFlow<Map<String, MessageInternet>> = combine(messagesInternet, messagesGroupe) { direct, groupe ->
        (direct + groupe).associateBy { it.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _reponse = MutableStateFlow<CitationInternet?>(null)

    /** Message auquel la saisie répond (bandeau au-dessus de la zone d'écriture). */
    val reponse: StateFlow<CitationInternet?> = _reponse

    private val _edition = MutableStateFlow<MessageInternet?>(null)

    /** Message en cours de modification : la saisie remplace son texte au lieu d'en créer un autre. */
    val edition: StateFlow<MessageInternet?> = _edition

    private var brouillonAvantEdition = ""

    /** Dernier texte posé par le programme (brouillon, restauration) : il ne vaut pas « en train d'écrire ». */
    private var texteCharge = ""

    fun repondreA(m: MessageInternet) {
        annulerModification()
        _reponse.value = CitationInternet(m.id, m.de, extraitCitation(m.texte))
    }

    fun annulerReponse() {
        _reponse.value = null
    }

    fun commencerModification(m: MessageInternet) {
        _reponse.value = null
        if (_edition.value == null) brouillonAvantEdition = text.value
        _edition.value = m
        text.value = m.texte
    }

    /** Quitter la modification rend à la saisie le brouillon qu'elle remplaçait. */
    fun annulerModification() {
        if (_edition.value == null) return
        _edition.value = null
        texteCharge = brouillonAvantEdition
        text.value = brouillonAvantEdition
        brouillonAvantEdition = ""
    }

    private fun terminerModification(m: MessageInternet, corps: String) {
        if (corps.isEmpty()) return
        annulerModification()
        c.scope.launch {
            if (!c.internet.modifierMessage(m.id, corps)) _events.emit(ConversationEvent.ACTION_FAILED)
        }
    }

    /** Réagir au message, ou retirer sa réaction avec null. */
    fun reagir(m: MessageInternet, code: String?) {
        c.scope.launch {
            if (!c.internet.reagir(m.id, code)) _events.emit(ConversationEvent.ACTION_FAILED)
        }
    }

    fun supprimerPourTous(m: MessageInternet) {
        c.scope.launch {
            if (!c.internet.supprimerPourTous(m.id)) _events.emit(ConversationEvent.ACTION_FAILED)
        }
    }

    /** Nom affiché de l'auteur d'une citation : « Vous » pour moi, sinon le nom connu de l'annuaire. */
    fun nomAuteur(compteId: String, vous: String, inconnu: String): String = when {
        compteId == c.internet.monId() -> vous
        else -> c.internet.nomConnu(compteId)
            ?: contactInternet.value?.takeIf { it.utilisateurId == compteId }?.nom
            ?: (if (idGroupe == null) nomInterne.value else null)
            ?: inconnu
    }

    /**
     * Signale « en train d'écrire », seulement dans une discussion Internet : jamais vers un SMS (CDC 14.3).
     * La couche de messagerie limite elle-même la fréquence des signaux.
     */
    private fun signalerEcriture() {
        val utilisateur = idCompteInterne ?: contactInternet.value?.utilisateurId
        if (idGroupe == null && (utilisateur == null || !(internetSeul || parInternet.value))) return
        c.internet.signalerEcriture(utilisateur, idGroupe)
    }

    init {
        viewModelScope.launch {
            text.drop(1).collect { t ->
                if (t.isNotEmpty() && t != texteCharge && _edition.value == null) signalerEcriture()
            }
        }
    }

    val conversation: StateFlow<Conversation?> = combine(c.sms.conversations, _thread) { l, t ->
        if (t <= 0L) null else l?.firstOrNull { it.threadId == t }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun draftKey(): String =
        if (_thread.value > 0) _thread.value.toString() else "a:" + _addresses.value.firstOrNull().orEmpty()

    init {
        viewModelScope.launch {
            if (_thread.value <= 0 && !addressArg.isNullOrBlank() && !internetSeul) {
                val t = c.sms.threadIdFor(listOf(addressArg))
                if (t > 0) _thread.value = t
            }
            if (_thread.value > 0 && _addresses.value.isEmpty()) {
                _addresses.value = c.sms.addressesOf(_thread.value)
            }
            if (bodyArg.isNullOrBlank() && text.value.isEmpty()) {
                c.sms.draft(draftKey())?.let { if (text.value.isEmpty()) text.value = it }
            }
            texteCharge = text.value
            pret = true
            if (!internetSeul) _addresses.value.singleOrNull()?.let { _blocked.value = c.blocks.isBlocked(it) }
        }
        // Brouillon enregistré après 600 ms sans frappe. Pendant une modification, la saisie porte le
        // texte du message modifié : l'enregistrer remplacerait le vrai brouillon dans la liste.
        viewModelScope.launch {
            text.drop(1).debounce(600).collect { if (pret && _edition.value == null) c.sms.saveDraft(draftKey(), it) }
        }
    }

    /** Clés des messages importants, pour l'étoile des bulles. */
    val starredKeys: StateFlow<Set<String>> = c.sms.observeStarredKeys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setStarred(m: Message, starred: Boolean) {
        c.scope.launch { c.sms.setStarred(m, starred) }
    }

    /**
     * Conversation qui n'existe que par Internet : compte ou groupe interne, ou
     * correspondant joignable par Internet sans fil SMS. C'est là que le menu propose
     * la sourdine et la suppression locales ; une conversation SMS garde les siennes.
     */
    val seulementInternet: StateFlow<Boolean> = combine(_thread, contactInternet) { t, ci ->
        internetSeul || (t <= 0L && ci != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), internetSeul)

    /** Sourdine de la discussion Internet (null : ni compte ni groupe à qui la rattacher). */
    val notificationsCoupees: StateFlow<Boolean> = contactInternet.flatMapLatest { ci ->
        val utilisateur = idCompteInterne ?: ci?.utilisateurId
        if (idGroupe == null && utilisateur == null) flowOf(false) else c.internet.notificationsCoupees(utilisateur, idGroupe)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * Quelqu'un écrit dans la discussion Internet (signal temps réel, il s'éteint seul) : null si personne,
     * le prénom de l'auteur dans un groupe, une chaîne vide dans une discussion à deux. Jamais pour un SMS (CDC 14.3).
     */
    val ecriture: StateFlow<String?> = contactInternet.flatMapLatest { ci ->
        val utilisateur = idCompteInterne ?: ci?.utilisateurId
        if (idGroupe == null && utilisateur == null) flowOf(null) else c.internet.ecriture(utilisateur, idGroupe)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun couperNotificationsInternet(couper: Boolean) {
        c.internet.couperNotifications(idCompteInterne ?: contactInternet.value?.utilisateurId, idGroupe, couper)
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
        if (internetSeul) return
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
        _edition.value?.let {
            terminerModification(it, corps)
            return
        }
        val citation = _reponse.value
        _reponse.value = null
        if (internetSeul) {
            envoyerParInternet(corps, citation)
            return
        }
        text.value = ""
        _attachments.value = emptyList()
        val internet = contactInternet.value?.takeIf { parInternet.value && pieces.isEmpty() }
        c.scope.launch {
            c.sms.deleteDraft(draftKey())
            // Canal automatique : par Internet quand c'est possible ; en cas
            // d'échec (pas de réseau, serveur injoignable), le SMS prend le relais.
            if (internet != null) {
                if (c.internet.envoyer(internet.utilisateurId, corps, citation)) {
                    c.sons.jouer(Son.ENVOI)
                    return@launch
                }
                _events.emit(ConversationEvent.SENT_BY_SMS)
            }
            val resultat = if (pieces.isNotEmpty()) c.mms.send(dest, corps, pieces, subscriptionId)
            else c.smsSender.send(dest, corps, subscriptionId)
            when (resultat) {
                SendResult.Queued -> c.sons.jouer(Son.ENVOI)
                SendResult.NoPermission -> {
                    // Rien n'a été écrit dans la base : sans rendre le texte et les pièces, ils seraient perdus.
                    if (_attachments.value.isEmpty()) _attachments.value = pieces
                    if (text.value.isEmpty()) text.value = corps
                    _events.emit(ConversationEvent.NO_PERMISSION)
                }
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

    /**
     * Envoi d'une conversation sans numéro (compte inconnu, groupe) : Internet seulement. En cas
     * d'échec le texte revient dans la saisie, jamais de SMS de repli vers une adresse qui n'est pas un numéro.
     */
    private fun envoyerParInternet(corps: String, citation: CitationInternet? = null) {
        if (corps.isEmpty()) return
        text.value = ""
        _attachments.value = emptyList()
        c.scope.launch {
            c.sms.deleteDraft(draftKey())
            val parti = when {
                idGroupe != null -> c.internet.envoyerGroupe(idGroupe, corps, citation)
                idCompteInterne != null -> c.internet.envoyer(idCompteInterne, corps, citation)
                else -> false
            }
            if (!parti) {
                if (_reponse.value == null) _reponse.value = citation
                if (text.value.isEmpty()) text.value = corps
                _events.emit(ConversationEvent.SEND_FAILED)
            } else {
                c.sons.jouer(Son.ENVOI)
            }
        }
    }

    fun retry(m: Message) {
        c.scope.launch {
            if (m.viaInternet) {
                if (internetSeul) {
                    if (m.internetId == null || !c.internet.reessayer(m.internetId)) _events.emit(ConversationEvent.RETRY_FAILED)
                    return@launch
                }
                val ci = contactInternet.value
                if (ci == null || !c.internet.envoyer(ci.utilisateurId, m.body)) _events.emit(ConversationEvent.RETRY_FAILED)
                return@launch
            }
            // SMS échoué (forfait épuisé, le plus souvent) vers un correspondant joignable par
            // Internet : il repart par Internet, et le SMS en échec laisse sa place.
            val ci = contactInternet.value
            if (ci != null && parInternet.value && m.box == com.finday.app.data.sms.Box.FAILED && m.body.isNotBlank()) {
                if (c.internet.envoyer(ci.utilisateurId, m.body)) {
                    c.sms.deleteMessage(m)
                    _events.emit(ConversationEvent.SENT_BY_INTERNET)
                    return@launch
                }
            }
            if (c.smsSender.retry(m) != SendResult.Queued) _events.emit(ConversationEvent.RETRY_FAILED)
        }
    }

    fun deleteMessage(m: Message) {
        if (m.viaInternet) {
            // Base du téléphone : aucun droit SMS requis, et le correspondant garde son exemplaire.
            m.internetId?.let { c.internet.supprimerMessage(it) }
            return
        }
        viewModelScope.launch {
            if (!c.sms.deleteMessage(m)) _events.emit(ConversationEvent.DELETE_FAILED)
        }
    }

    fun markRead() {
        idGroupe?.let { c.internet.marquerLuGroupe(it) }
        contactInternet.value?.let { c.internet.marquerLu(it.utilisateurId) }
        val t = _thread.value
        if (t <= 0) return
        viewModelScope.launch {
            c.sms.markRead(t)
            c.messageNotifier.cancel(t)
        }
    }

    fun toggleBlock() {
        if (internetSeul) return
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
        if (internetSeul) return
        val a = _addresses.value.singleOrNull() ?: return
        viewModelScope.launch { c.sms.setCategory(a, category) }
    }

    fun deleteConversation(onDone: () -> Unit) {
        val t = _thread.value
        // Sans compte connecté, le correspondant se retrouve par son numéro : les discussions gardées partent aussi.
        val utilisateur = idCompteInterne ?: contactInternet.value?.utilisateurId
            ?: c.internet.contactPour(_addresses.value.singleOrNull())?.utilisateurId
        if (t <= 0 && idGroupe == null && utilisateur == null) return
        c.scope.launch {
            if (t > 0) {
                c.sms.deleteThreads(listOf(t))
                c.messageNotifier.cancel(t)
            }
            // La part Internet de la conversation part avec elle, sinon la discussion resterait dans la liste.
            if (idGroupe != null || utilisateur != null) c.internet.supprimerConversation(utilisateur, idGroupe)
        }
        onDone()
    }

    override fun onCleared() {
        // La portée du ViewModel est déjà annulée : on enregistre dans celle de l'application.
        if (pret) {
            val cle = draftKey()
            // En modification, la saisie porte le texte du message : c'est le brouillon d'avant qu'on garde.
            val brouillon = if (_edition.value != null) brouillonAvantEdition else text.value
            c.scope.launch { c.sms.saveDraft(cle, brouillon) }
        }
    }

    companion object {
        const val PAGE = 300

        /** Messages chargés au plus pour une recherche dans la conversation. */
        const val SEARCH_LIMIT = 5_000
    }
}
