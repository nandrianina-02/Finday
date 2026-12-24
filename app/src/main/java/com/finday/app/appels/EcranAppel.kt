package com.finday.app.appels

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.enregistrement.Enregistreur
import com.finday.app.core.appel.FondPhotoAppel
import com.finday.app.core.appel.HaloRespirant
import com.finday.app.core.appel.OndesAppel
import com.finday.app.core.appel.PhotosAppel
import com.finday.app.core.appel.rememberPhotoAppel
import com.finday.app.core.appel.sautAppel
import com.finday.app.ui.calls.rememberContactFor
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.ui.enregistrements.BoutonEnregistrement
import com.finday.app.ui.enregistrements.rememberBasculeEnregistrement
import com.finday.app.core.util.Dates
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Écran d'un appel Internet : appel entrant (accepter, refuser), appel
 * sortant, appel en cours (durée, code de vérification, micro, sortie audio,
 * raccrocher) et issue de l'appel avec sa durée et les données échangées.
 * L'état vient de [GestionnaireAppels].
 */
@Composable
fun EcranAppel(onFinish: () -> Unit, repondreAuto: Boolean = false) {
    val appel by LocalContext.current.app.appels.appel.collectAsStateWithLifecycle()

    // L'écran se ferme quand l'appel disparaît ; s'il n'y a jamais eu d'appel (écran rouvert trop tard), tout de suite.
    LaunchedEffect(appel == null) {
        if (appel == null) onFinish()
    }

    Surface(color = FindayTheme.colors.callBackground, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxSize()) {
        val a = appel
        if (a != null) {
            // Le fondu ne marque que le passage de la sonnerie à l'appel. Les étapes suivantes
            // (appel, sonne, connexion, en cours) ne changent que le statut et les boutons :
            // refaire un fondu de tout l'écran, photo et nom compris, faisait clignoter l'écran.
            val sonne = a.etat == EtatAppel.ENTRANT && !a.accepte
            AnimatedContent(
                targetState = sonne,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "ecran_appel_internet",
            ) { entrant ->
                // L'écran entrant pose lui-même les marges système : sa photo va jusqu'aux bords.
                Box(Modifier.fillMaxSize().then(if (entrant) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())) {
                    if (entrant) Entrant(a, repondreAuto) else EnCours(a)
                }
            }
        }
    }
}

@Composable
private fun Entete(
    a: AppelInternet,
    statut: String,
    /** Photo plein écran derrière : texte blanc, et la photo remplace l'avatar rond. */
    surPhoto: Boolean = false,
    /** Photo du contact pour l'avatar rond, quand le compte a un numéro connu. */
    photoContact: String? = null,
    /** Ondes autour de l'avatar pendant que l'appel sonne. */
    ondes: Boolean = false,
    extra: @Composable () -> Unit = {},
) {
    val secondaire = if (surPhoto) FindayTheme.colors.onPhoto.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(statut, style = MaterialTheme.typography.bodyLarge, color = secondaire)
        Spacer(Modifier.height(24.dp))
        if (!surPhoto) {
            Box(contentAlignment = Alignment.Center) {
                if (ondes) OndesAppel(MaterialTheme.colorScheme.primary, 212.dp, 56.dp)
                Avatar(name = a.nom, key = a.utilisateurId, photoUri = photoContact, size = 112.dp)
            }
            Spacer(Modifier.height(18.dp))
        } else {
            Spacer(Modifier.height(56.dp))
        }
        Text(
            a.nom,
            style = MaterialTheme.typography.headlineMedium,
            color = if (surPhoto) FindayTheme.colors.onPhoto else Color.Unspecified,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = secondaire, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(R.string.appel_chiffre),
                style = MaterialTheme.typography.labelMedium,
                color = secondaire,
            )
        }
        extra()
    }
}

/**
 * Code à six chiffres dérivé des deux empreintes DTLS : il est identique des
 * deux côtés si personne ne s'est glissé dans l'échange de clés. À comparer à
 * voix haute.
 */
@Composable
private fun CodeVerification(code: String) {
    Column(Modifier.padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.appel_code), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Text(codeEnGroupes(code), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.appel_code_aide),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Durée de la voix et données consommées, affichées à la fin d'un appel établi. */
@Composable
private fun Bilan(a: AppelInternet) {
    val contexte = LocalContext.current
    val duree = Dates.chrono(a.dureeSecondes)
    val texte = if (a.octetsEnvoyes != null && a.octetsRecus != null) {
        stringResource(R.string.appel_bilan, duree, android.text.format.Formatter.formatShortFileSize(contexte, a.octetsEnvoyes + a.octetsRecus))
    } else {
        stringResource(R.string.appel_bilan_duree, duree)
    }
    Text(texte, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
}

private fun iconeSortie(s: TypeSortie): ImageVector = when (s) {
    TypeSortie.ECOUTEUR -> Icons.Rounded.Hearing
    TypeSortie.HAUT_PARLEUR -> Icons.Rounded.VolumeUp
    TypeSortie.CASQUE_FILAIRE -> Icons.Rounded.Headset
    TypeSortie.BLUETOOTH -> Icons.Rounded.Bluetooth
}

private fun libelleSortie(s: TypeSortie): Int = when (s) {
    TypeSortie.ECOUTEUR -> R.string.appel_sortie_ecouteur
    TypeSortie.HAUT_PARLEUR -> R.string.appel_haut_parleur
    TypeSortie.CASQUE_FILAIRE -> R.string.appel_sortie_casque
    TypeSortie.BLUETOOTH -> R.string.appel_sortie_bluetooth
}

/**
 * Sélecteur de sortie audio. Avec seulement l'écouteur et le haut-parleur, un
 * toucher bascule de l'un à l'autre ; dès qu'un casque ou un Bluetooth est
 * là, un menu propose chaque sortie. Le Bluetooth n'est listé par Android que
 * si l'autorisation « appareils à proximité » est accordée : elle est demandée
 * au premier toucher, sans bloquer le choix.
 */
@Composable
private fun SelecteurSortie(a: AppelInternet, fond: Color, contenu: Color) {
    val context = LocalContext.current
    val gestionnaire = context.app.appels
    var menu by remember { mutableStateOf(false) }
    val demandeBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        gestionnaire.actualiserSorties()
        menu = true
    }
    val sorties = a.sorties.sortedBy { it.ordinal }
    val simple = sorties.all { it == TypeSortie.ECOUTEUR || it == TypeSortie.HAUT_PARLEUR }
    Box {
        Action(iconeSortie(a.sortie), stringResource(libelleSortie(a.sortie)), fond, contenu, taille = 64.dp) {
            val bluetoothManquant = android.os.Build.VERSION.SDK_INT >= 31 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            when {
                bluetoothManquant && simple -> demandeBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
                simple && (sorties.isEmpty() || TypeSortie.ECOUTEUR in sorties) ->
                    gestionnaire.choisirSortie(if (a.sortie == TypeSortie.HAUT_PARLEUR) TypeSortie.ECOUTEUR else TypeSortie.HAUT_PARLEUR)
                else -> menu = true
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            sorties.forEach { s ->
                DropdownMenuItem(
                    text = { Text(stringResource(libelleSortie(s))) },
                    leadingIcon = { Icon(iconeSortie(s), null) },
                    trailingIcon = { if (s == a.sortie) Icon(Icons.Rounded.Check, null) },
                    onClick = {
                        menu = false
                        gestionnaire.choisirSortie(s)
                    },
                )
            }
        }
    }
}

@Composable
private fun Action(
    icone: ImageVector,
    libelle: String,
    fond: Color,
    contenu: Color,
    taille: Dp = 72.dp,
    /** Couleur du libellé ; null : couleur secondaire du thème (blanc sur une photo plein écran). */
    couleurLibelle: Color? = null,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, shape = CircleShape, color = fond, contentColor = contenu, modifier = Modifier.size(taille)) {
            Box(contentAlignment = Alignment.Center) { Icon(icone, contentDescription = libelle, modifier = Modifier.size(taille * 0.42f)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(libelle, style = MaterialTheme.typography.labelMedium, color = couleurLibelle ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun Entrant(a: AppelInternet, repondreAuto: Boolean) {
    val context = LocalContext.current
    val gestionnaire = context.app.appels
    var explication by remember { mutableStateOf(false) }
    // « Répondre » touché dans la notification : même chemin que le bouton, micro compris.
    LaunchedEffect(repondreAuto) {
        if (repondreAuto) {
            if (microAccorde(context)) gestionnaire.accepter() else explication = true
        }
    }
    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accorde ->
        if (accorde) {
            gestionnaire.accepter()
        } else {
            Toast.makeText(context, R.string.appel_micro_refuse, Toast.LENGTH_LONG).show()
        }
    }
    // Photo plein écran : réglage du compte Internet, sinon du numéro qu'on lui connaît, sinon réglage général.
    // Suivi, pas lu une seule fois : réveillée par l'appel, Finday peut recevoir ses contacts Internet après l'écran.
    val contactsNet by context.app.internet.contactsInternet.collectAsStateWithLifecycle()
    val numero = remember(a.utilisateurId, contactsNet) {
        contactsNet.values.firstOrNull { it.utilisateurId == a.utilisateurId }?.numero?.takeIf { !it.startsWith("unichat:") }
    }
    val contact = rememberContactFor(numero)
    val photo = rememberPhotoAppel(listOf(PhotosAppel.cleInternet(a.utilisateurId), PhotosAppel.cleTelephone(numero)), contact?.photoUri)
    if (photo != null) FondPhotoAppel(photo)
    val libelles = if (photo != null) FindayTheme.colors.onPhoto else null
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Entete(a, stringResource(R.string.appel_entrant), surPhoto = photo != null, photoContact = contact?.photoUri, ondes = true)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Action(Icons.Rounded.CallEnd, stringResource(R.string.appel_refuser), FindayTheme.colors.callDecline, FindayTheme.colors.onColorFill, couleurLibelle = libelles) {
                gestionnaire.refuser()
            }
            Box(contentAlignment = Alignment.TopCenter) {
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    HaloRespirant(FindayTheme.colors.callAccept, 120.dp)
                }
                Box(Modifier.sautAppel()) {
                    Action(Icons.Rounded.Call, stringResource(R.string.appel_accepter), FindayTheme.colors.callAccept, FindayTheme.colors.onColorFill, couleurLibelle = libelles) {
                        if (microAccorde(context)) gestionnaire.accepter() else explication = true
                    }
                }
            }
        }
        Spacer(Modifier.height(48.dp))
    }
    if (explication) {
        ExplicationMicro(
            onContinuer = {
                explication = false
                demande.launch(Manifest.permission.RECORD_AUDIO)
            },
            onAnnuler = { explication = false },
        )
    }
}

@Composable
private fun EnCours(a: AppelInternet) {
    val gestionnaire = LocalContext.current.app.appels
    val maintenant by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    val statut = when {
        a.ailleurs -> stringResource(R.string.appel_ailleurs)
        a.etat == EtatAppel.EN_COURS && a.reconnexion -> stringResource(R.string.appel_reconnexion)
        a.etat == EtatAppel.EN_COURS && (a.enAttente || a.attenteDistante) -> stringResource(R.string.appel_attente)
        a.etat == EtatAppel.EN_COURS && a.connecteLe != null -> Dates.chrono(((maintenant - a.connecteLe) / 1000).coerceAtLeast(0))
        // Aucun téléphone du correspondant n'a encore sonné : on le dit, l'appel continue d'essayer.
        a.etat == EtatAppel.SORTANT && a.pasEncoreJoignable -> stringResource(R.string.appel_pas_encore_joignable)
        a.etat == EtatAppel.SORTANT -> stringResource(R.string.appel_sortant)
        a.etat == EtatAppel.SONNE -> stringResource(R.string.appel_sonne)
        a.etat == EtatAppel.ENTRANT -> stringResource(R.string.appel_connexion)
        a.etat == EtatAppel.TERMINE -> stringResource(R.string.appel_termine)
        a.etat == EtatAppel.REFUSE -> stringResource(R.string.appel_refuse)
        a.etat == EtatAppel.OCCUPE -> stringResource(R.string.appel_occupe)
        a.etat == EtatAppel.INJOIGNABLE -> stringResource(R.string.appel_injoignable)
        else -> stringResource(R.string.appel_echec)
    }
    val actif = !a.etat.termine
    val enregistreur = LocalContext.current.app.enregistreur
    val etatEnreg by enregistreur.etat.collectAsStateWithLifecycle()
    val cleEnreg = Enregistreur.cleInternet(a.id)
    val enregistre = etatEnreg.actif && etatEnreg.cle == cleEnreg
    // Appel Internet : les deux voix sont enregistrées (micro local et son reçu).
    val basculerEnreg = rememberBasculeEnregistrement(gsm = false, cle = cleEnreg) {
        enregistreur.demarrerInternet(cleEnreg, a.nom, a.utilisateurId, a.sortant)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Entete(a, statut) {
            if (actif && a.etat == EtatAppel.EN_COURS && a.code != null) CodeVerification(a.code)
            if (a.etat.termine && a.connecteLe != null) Bilan(a)
            if (a.etat == EtatAppel.INJOIGNABLE || (a.etat == EtatAppel.SORTANT && a.pasEncoreJoignable)) {
                Text(
                    stringResource(R.string.appel_injoignable_aide),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
        if (a.etat == EtatAppel.EN_COURS && (actif || enregistre)) {
            Spacer(Modifier.height(16.dp))
            BoutonEnregistrement(
                actif = enregistre,
                depuis = etatEnreg.depuis,
                explication = R.string.enreg_internet_explication,
                enabled = true,
                onClick = basculerEnreg,
            )
        }
        Spacer(Modifier.weight(1f))
        if (actif) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                // Mêmes teintes que les commandes de l'appel téléphonique (InCallScreen) : une option
                // active est un cercle plein clair, une option inactive un cercle neutre.
                val neutre = MaterialTheme.colorScheme.surfaceContainerHigh
                val choisi = MaterialTheme.colorScheme.onSurface
                val encreNeutre = MaterialTheme.colorScheme.onSurface
                val encreChoisie = FindayTheme.colors.callBackground
                Action(
                    if (a.microCoupe) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    stringResource(if (a.microCoupe) R.string.appel_micro_coupe else R.string.appel_micro),
                    if (a.microCoupe) choisi else neutre,
                    if (a.microCoupe) encreChoisie else encreNeutre,
                    taille = 64.dp,
                ) { gestionnaire.couperMicro(!a.microCoupe) }
                val special = a.sortie != TypeSortie.ECOUTEUR
                SelecteurSortie(
                    a,
                    if (special) choisi else neutre,
                    if (special) encreChoisie else encreNeutre,
                )
            }
            Spacer(Modifier.height(32.dp))
            Action(Icons.Rounded.CallEnd, stringResource(R.string.appel_raccrocher), FindayTheme.colors.callDecline, FindayTheme.colors.onColorFill) { gestionnaire.raccrocher() }
        }
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun ExplicationMicro(onContinuer: () -> Unit, onAnnuler: () -> Unit) {
    AlertDialog(
        onDismissRequest = onAnnuler,
        title = { Text(stringResource(R.string.appel_micro_titre)) },
        text = { Text(stringResource(R.string.appel_micro_texte)) },
        confirmButton = { TextButton(onClick = onContinuer) { Text(stringResource(R.string.appel_micro_continuer)) } },
        dismissButton = { TextButton(onClick = onAnnuler) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private fun microAccorde(contexte: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(contexte, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/**
 * Bouton « Appel Internet » d'une conversation : explique à quoi sert le
 * micro avant la première demande d'autorisation, puis lance l'appel et ouvre
 * l'écran d'appel. Rend la fonction à appeler avec (compte, nom).
 */
@Composable
fun rememberAppelInternet(): (String, String) -> Unit {
    val context = LocalContext.current
    var explique by remember { mutableStateOf<Pair<String, String>?>(null) }
    var enAttente by remember { mutableStateOf<Pair<String, String>?>(null) }

    val scope = rememberCoroutineScope()

    fun lancer(cible: Pair<String, String>) {
        scope.launch {
            when (context.app.appels.appeler(cible.first, cible.second)) {
                ResultatAppel.LANCE -> context.startActivity(Intent(context, AppelActivity::class.java))
                ResultatAppel.OCCUPE -> Toast.makeText(context, R.string.appel_ligne_occupee, Toast.LENGTH_SHORT).show()
                ResultatAppel.WIFI_REQUIS -> Toast.makeText(context, R.string.appel_wifi_requis, Toast.LENGTH_LONG).show()
            }
        }
    }

    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accorde ->
        val cible = enAttente
        enAttente = null
        if (accorde && cible != null) lancer(cible) else Toast.makeText(context, R.string.appel_micro_refuse, Toast.LENGTH_LONG).show()
    }
    explique?.let { cible ->
        ExplicationMicro(
            onContinuer = {
                explique = null
                enAttente = cible
                demande.launch(Manifest.permission.RECORD_AUDIO)
            },
            onAnnuler = { explique = null },
        )
    }
    return { id, nom ->
        if (microAccorde(context)) lancer(id to nom) else explique = id to nom
    }
}
