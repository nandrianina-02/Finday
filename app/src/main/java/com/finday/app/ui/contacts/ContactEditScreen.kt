package com.finday.app.ui.contacts

import com.finday.app.data.contacts.PendingContact
import com.finday.app.data.birthdays.BirthDate
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import com.finday.app.core.ui.PhotoViewer
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.heading
import com.finday.app.core.ui.FindayLoader
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.animation.Crossfade
import android.content.Context
import android.graphics.BitmapFactory
import android.provider.ContactsContract.CommonDataKinds
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.contacts.ContactDetail
import com.finday.app.data.contacts.ContactDraft
import com.finday.app.data.contacts.ContactPhotos
import com.finday.app.data.contacts.ContactPhone
import com.finday.app.data.contacts.Labeled
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.Routes
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ligne éditable (numéro, e-mail ou adresse) ; l'identifiant sert de clé stable à l'animation. */
private class Field(val id: Int, value: String, type: Int, label: String?) {
    var value by mutableStateOf(value)
    var type by mutableIntStateOf(type)
    var label by mutableStateOf(label)
}

/**
 * Photo choisie et pas encore enregistrée. Ses quelques centaines de Ko dépasseraient la
 * limite de l'état sauvegardé d'Android : elle attend dans ce fichier du cache, dont l'état
 * ne garde que le chemin, pour survivre à une rotation ou à un changement de thème.
 * Un seul éditeur est ouvert à la fois, d'où un nom fixe.
 */
private fun photoEnCours(context: Context) = File(context.cacheDir, "contact-photo-en-cours.jpg")

/**
 * Champs gardés à travers une rotation ou un changement de thème : quatre valeurs par
 * champ (identifiant, texte, type, libellé), sans quoi la saisie en cours était perdue.
 */
private val champsSaver = listSaver<SnapshotStateList<Field>, Any?>(
    save = { liste -> liste.flatMap { listOf<Any?>(it.id, it.value, it.type, it.label) } },
    restore = { plat ->
        mutableStateListOf<Field>().apply {
            plat.chunked(4).forEach { (id, valeur, type, label) ->
                add(Field(id as Int, valeur as String, type as Int, label as String?))
            }
        }
    },
)

/** Valeurs (texte, type, libellé) d'une liste de numéros, e-mails ou adresses, mises à plat. */
private fun aPlat(valeurs: List<Triple<String, Int, String?>>): ArrayList<Any?> =
    valeurs.flatMapTo(ArrayList<Any?>()) { (v, type, label) -> listOf<Any?>(v, type, label) }

private fun dePlat(plat: Any?): List<Triple<String, Int, String?>> =
    (plat as List<*>).chunked(3).map { (v, type, label) -> Triple(v as String, type as Int, label as String?) }

/**
 * Brouillon de référence, gardé lui aussi : il sert à savoir si la fiche a été modifiée, et
 * sa présence indique que les champs ont déjà été remplis (pas de rechargement depuis la base).
 */
private val brouillonSaver = listSaver<ContactDraft?, Any?>(
    save = { d ->
        if (d == null) {
            emptyList()
        } else {
            listOf(
                d.givenName, d.familyName, d.organization, d.jobTitle, d.note, d.birthday,
                aPlat(d.phones.map { Triple(it.number, it.type, it.label) }),
                aPlat(d.emails.map { Triple(it.value, it.type, it.label) }),
                aPlat(d.addresses.map { Triple(it.value, it.type, it.label) }),
            )
        }
    },
    restore = { l ->
        ContactDraft(
            givenName = l[0] as String,
            familyName = l[1] as String,
            organization = l[2] as String,
            jobTitle = l[3] as String,
            note = l[4] as String,
            birthday = l[5] as String,
            phones = dePlat(l[6]).map { (v, type, label) -> ContactPhone(v, type, label) },
            emails = dePlat(l[7]).map { (v, type, label) -> Labeled(v, type, label) },
            addresses = dePlat(l[8]).map { (v, type, label) -> Labeled(v, type, label) },
        )
    },
)

/** Types de numéro proposés ; un type existant hors de cette liste est conservé tel quel. */
private val typesNumero = listOf(
    CommonDataKinds.Phone.TYPE_MOBILE to R.string.contact_type_mobile,
    CommonDataKinds.Phone.TYPE_HOME to R.string.contact_type_home,
    CommonDataKinds.Phone.TYPE_WORK to R.string.contact_type_work,
    CommonDataKinds.Phone.TYPE_OTHER to R.string.contact_type_other,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactEditScreen(id: Long?, number: String?) {
    val context = LocalContext.current
    val container = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val perm = rememberPermissionState(Perms.CONTACTS)

    // La saisie survit à une rotation ou à un changement de thème (rememberSaveable) ; la fiche
    // lue en base (identifiants, photo actuelle) est relue, elle, mais sans écraser la saisie.
    var prochainId by rememberSaveable { mutableIntStateOf(0) }
    fun champ(value: String = "", type: Int = 0, label: String? = null) = Field(prochainId++, value, type, label)

    var detail by remember { mutableStateOf<ContactDetail?>(null) }
    var charge by remember { mutableStateOf(id == null) }
    var prenom by rememberSaveable { mutableStateOf("") }
    var nom by rememberSaveable { mutableStateOf("") }
    var organisation by rememberSaveable { mutableStateOf("") }
    var poste by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    // Anniversaire au format d'Android (« AAAA-MM-JJ » ou « --MM-JJ »), vide si aucun.
    var anniversaire by rememberSaveable { mutableStateOf("") }
    var choixAnniversaire by rememberSaveable { mutableStateOf(false) }
    val numeros = rememberSaveable(saver = champsSaver) { mutableStateListOf<Field>() }
    val emails = rememberSaveable(saver = champsSaver) { mutableStateListOf<Field>() }
    val adresses = rememberSaveable(saver = champsSaver) { mutableStateListOf<Field>() }
    var initial by rememberSaveable(stateSaver = brouillonSaver) { mutableStateOf<ContactDraft?>(null) }
    var enregistrement by remember { mutableStateOf(false) }
    // Photo choisie dans Finday (CDC 10) : écrite après l'enregistrement du contact. Gardée à
    // la rotation par son fichier du cache (voir photoEnCours), relu au retour.
    var photoChoisie by remember { mutableStateOf<ByteArray?>(null) }
    var photoFichier by rememberSaveable { mutableStateOf<String?>(null) }
    fun oublierPhotoChoisie() {
        photoChoisie = null
        photoFichier = null
        scope.launch(Dispatchers.IO) { runCatching { photoEnCours(context).delete() } }
    }
    LaunchedEffect(Unit) {
        val chemin = photoFichier
        if (chemin == null) {
            // Éditeur neuf : la photo d'un éditeur abandonné ne doit pas traîner dans le cache.
            withContext(Dispatchers.IO) { runCatching { photoEnCours(context).delete() } }
        } else if (photoChoisie == null) {
            photoChoisie = withContext(Dispatchers.IO) { runCatching { File(chemin).readBytes() }.getOrNull() }
            if (photoChoisie == null) photoFichier = null
        }
    }
    var photoRetiree by rememberSaveable { mutableStateOf(false) }
    var traitementPhoto by remember { mutableStateOf(false) }
    val choixPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            traitementPhoto = true
            scope.launch {
                val octets = ContactPhotos.prepare(context, uri)
                traitementPhoto = false
                if (octets != null) {
                    photoChoisie = octets
                    photoRetiree = false
                    photoFichier = withContext(Dispatchers.IO) {
                        runCatching { photoEnCours(context).apply { writeBytes(octets) }.path }.getOrNull()
                    }
                } else {
                    snackbar.showSnackbar(context.getString(R.string.contact_photo_failed))
                }
            }
        }
    }
    var confirmerAbandon by rememberSaveable { mutableStateOf(false) }

    fun brouillon() = ContactDraft(
        givenName = prenom,
        familyName = nom,
        organization = organisation,
        jobTitle = poste,
        phones = numeros.filter { it.value.isNotBlank() }.map { ContactPhone(it.value.trim(), it.type, it.label) },
        emails = emails.filter { it.value.isNotBlank() }.map { Labeled(it.value.trim(), it.type, it.label) },
        addresses = adresses.filter { it.value.isNotBlank() }.map { Labeled(it.value.trim(), it.type, it.label) },
        note = note,
        birthday = anniversaire,
    )

    // Préremplissage : la fiche existante, ou le numéro transmis par le
    // journal d'appels ou une conversation (CDC 6 : ajout d'un inconnu).
    LaunchedEffect(id, perm.granted) {
        if (!perm.granted) return@LaunchedEffect
        if (initial != null) {
            // Saisie restaurée après une rotation : seule la fiche est relue (sans elle,
            // l'enregistrement créerait un nouveau contact au lieu de modifier celui-ci).
            if (id != null && detail == null) detail = container.contacts.detail(id)
            charge = true
            return@LaunchedEffect
        }
        if (id != null) {
            val d = container.contacts.detail(id)
            detail = d
            if (d != null) {
                prenom = d.givenName
                nom = d.familyName
                if (prenom.isBlank() && nom.isBlank()) prenom = d.name
                organisation = d.organization.orEmpty()
                poste = d.jobTitle.orEmpty()
                note = d.note.orEmpty()
                anniversaire = d.birthday?.let { BirthDate.parse(it)?.encode() }.orEmpty()
                d.phones.forEach { numeros += champ(it.number, it.type, it.label) }
                d.emails.forEach { emails += champ(it.value, it.type, it.label) }
                d.addresses.forEach { adresses += champ(it.value, it.type, it.label) }
            }
        } else {
            // Fiche transmise en mémoire (QR code lu), sinon le numéro passé à l'écran.
            val attente = PendingContact.take()
            if (attente != null) {
                prenom = attente.givenName
                nom = attente.familyName
                organisation = attente.organization
                poste = attente.jobTitle
                note = attente.note
                anniversaire = attente.birthday
                attente.phones.forEach { numeros += champ(it.number, it.type, it.label) }
                attente.emails.forEach { emails += champ(it.value, it.type, it.label) }
                attente.addresses.forEach { adresses += champ(it.value, it.type, it.label) }
            } else if (!number.isNullOrBlank()) {
                numeros += champ(number, CommonDataKinds.Phone.TYPE_MOBILE)
            }
        }
        if (numeros.isEmpty()) numeros += champ("", CommonDataKinds.Phone.TYPE_MOBILE)
        initial = brouillon()
        charge = true
    }

    val actuel = brouillon()
    val modifie = initial != null && (actuel != initial || photoChoisie != null || photoRetiree)
    val vide = prenom.isBlank() && nom.isBlank() && organisation.isBlank() &&
        actuel.phones.isEmpty() && actuel.emails.isEmpty()

    fun quitter() {
        if (modifie) confirmerAbandon = true else nav.back()
    }

    val haptics = rememberHaptics()

    fun enregistrer() {
        if (!perm.granted) {
            perm.request()
            return
        }
        enregistrement = true
        scope.launch {
            val nouvelId = container.contacts.save(actuel, detail?.rawContactIds?.firstOrNull())
            if (nouvelId != null) haptics.confirm() else haptics.reject()
            if (nouvelId != null) {
                val photo = photoChoisie
                val photoOk = when {
                    photo != null -> {
                        val raw = detail?.rawContactIds?.firstOrNull() ?: container.contacts.rawContactIds(nouvelId).firstOrNull()
                        raw != null && container.contacts.setPhoto(raw, photo)
                    }
                    photoRetiree -> container.contacts.removePhoto(nouvelId)
                    else -> true
                }
                if (!photoOk) {
                    android.widget.Toast.makeText(context, R.string.contact_photo_failed, android.widget.Toast.LENGTH_SHORT).show()
                }
                oublierPhotoChoisie()
                photoRetiree = false
            }
            enregistrement = false
            when {
                nouvelId == null -> snackbar.showSnackbar(context.getString(R.string.contact_save_failed))
                id == null -> nav.controller.navigate("contact/$nouvelId") {
                    // L'éditeur est remplacé par la fiche : le retour ramène à la liste.
                    popUpTo(Routes.CONTACT_EDIT) { inclusive = true }
                }
                else -> {
                    initial = actuel
                    nav.back()
                }
            }
        }
    }

    BackHandler(enabled = modifie) { confirmerAbandon = true }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (id == null) R.string.contact_new else R.string.contact_edit), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { quitter() }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                    }
                },
                actions = {
                    Button(
                        onClick = { enregistrer() },
                        enabled = !vide && !enregistrement && charge,
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text(stringResource(R.string.common_save)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                !perm.granted -> PermissionRequest(
                    icon = Icons.Rounded.Person,
                    title = stringResource(R.string.perm_contacts_title),
                    text = stringResource(R.string.contact_write_needed),
                    state = perm,
                )
                !charge -> FullScreenLoader()
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .padding(bottom = 32.dp),
                ) {
                    PhotoEditor(
                        name = listOf(prenom, nom).filter { it.isNotBlank() }.joinToString(" ").ifBlank { detail?.name.orEmpty() },
                        avatarKey = detail?.phones?.firstOrNull()?.number?.let { PhoneNumbers.key(it) }?.takeIf { it.isNotEmpty() }
                            ?: detail?.name.orEmpty(),
                        existingPhoto = if (photoRetiree) null else detail?.photoUri,
                        chosen = photoChoisie,
                        busy = traitementPhoto,
                        onPick = {
                            runCatching {
                                choixPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        onRemove = {
                            oublierPhotoChoisie()
                            photoRetiree = detail?.photoUri != null
                        },
                    )

                    FieldGroup(Icons.Rounded.Person) {
                        OutlinedTextField(
                            value = prenom,
                            onValueChange = { prenom = it },
                            label = { Text(stringResource(R.string.contact_given_name)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = nom,
                            onValueChange = { nom = it },
                            label = { Text(stringResource(R.string.contact_family_name)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    FieldGroup(Icons.Rounded.Phone) {
                        numeros.forEach { f ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = f.value,
                                        onValueChange = { f.value = it },
                                        label = { Text(stringResource(R.string.contact_phone)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        modifier = Modifier.weight(1f),
                                    )
                                    RemoveButton { numeros.remove(f) }
                                }
                                PhoneTypeMenu(type = f.type, label = f.label) { t ->
                                    f.type = t
                                    f.label = null
                                }
                            }
                        }
                        AddButton(stringResource(R.string.contact_add_phone)) {
                            numeros += champ("", CommonDataKinds.Phone.TYPE_MOBILE)
                        }
                    }

                    FieldGroup(Icons.Rounded.Email) {
                        LabeledList(
                            fields = emails,
                            label = stringResource(R.string.contact_email),
                            keyboardType = KeyboardType.Email,
                        )
                        AddButton(stringResource(R.string.contact_add_email)) {
                            emails += champ("", CommonDataKinds.Email.TYPE_OTHER)
                        }
                    }

                    FieldGroup(Icons.Rounded.Business) {
                        OutlinedTextField(
                            value = organisation,
                            onValueChange = { organisation = it },
                            label = { Text(stringResource(R.string.contact_organization)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = poste,
                            onValueChange = { poste = it },
                            label = { Text(stringResource(R.string.contact_job_title)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    FieldGroup(Icons.Rounded.LocationOn) {
                        LabeledList(
                            fields = adresses,
                            label = stringResource(R.string.contact_address),
                            keyboardType = KeyboardType.Text,
                        )
                        AddButton(stringResource(R.string.contact_add_address)) {
                            adresses += champ("", CommonDataKinds.StructuredPostal.TYPE_HOME)
                        }
                    }

                    FieldGroup(Icons.Rounded.Cake) {
                        BirthdayField(
                            value = anniversaire,
                            onOpen = { choixAnniversaire = true },
                            onClear = { anniversaire = "" },
                        )
                    }

                    FieldGroup(Icons.Rounded.Notes) {
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text(stringResource(R.string.contact_note_field)) },
                            minLines = 2,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (choixAnniversaire) {
        BirthdayPicker(
            initial = BirthDate.parse(anniversaire),
            onPick = { anniversaire = it.encode() },
            onDismiss = { choixAnniversaire = false },
        )
    }

    if (confirmerAbandon) {
        ConfirmDialog(
            title = stringResource(R.string.contact_discard_title),
            text = stringResource(R.string.contact_discard_text),
            confirmLabel = stringResource(R.string.contact_discard),
            onConfirm = {
                initial = actuel
                nav.back()
            },
            onDismiss = { confirmerAbandon = false },
        )
    }
}

/**
 * Groupe de champs avec son pictogramme dans la marge, à la manière des
 * éditeurs de contacts natifs. Les ajouts et retraits de lignes s'animent
 * par la hauteur du groupe.
 */
@Composable
private fun FieldGroup(icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(44.dp).padding(top = 18.dp), contentAlignment = Alignment.TopCenter) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
        Column(
            Modifier.weight(1f).animateContentSize(animationSpec = tween(220)),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun LabeledList(fields: SnapshotStateList<Field>, label: String, keyboardType: KeyboardType) {
    fields.forEach { f ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = f.value,
                onValueChange = { f.value = it },
                label = { Text(label) },
                singleLine = keyboardType != KeyboardType.Text,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.weight(1f),
            )
            RemoveButton { fields.remove(f) }
        }
    }
}

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            Icons.Rounded.RemoveCircleOutline,
            contentDescription = stringResource(R.string.contact_remove),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AddButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

// menuAnchor() sans argument est déprécié en Material3 1.3 mais reste la forme la plus portable.
@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneTypeMenu(type: Int, label: String?, onChange: (Int) -> Unit) {
    var ouvert by remember { mutableStateOf(false) }
    val contacts = LocalContext.current.app.contacts
    val connu = typesNumero.firstOrNull { it.first == type }
    val texte = if (connu != null) stringResource(connu.second) else contacts.typeLabel(type, label)
    ExposedDropdownMenuBox(expanded = ouvert, onExpandedChange = { ouvert = it }) {
        OutlinedTextField(
            value = texte,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.contact_type)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = ouvert) },
            modifier = Modifier.menuAnchor().width(200.dp),
        )
        ExposedDropdownMenu(expanded = ouvert, onDismissRequest = { ouvert = false }) {
            typesNumero.forEach { (t, res) ->
                DropdownMenuItem(
                    text = { Text(stringResource(res)) },
                    onClick = {
                        onChange(t)
                        ouvert = false
                    },
                )
            }
        }
    }
}

/**
 * Grande photo touchable en tête du formulaire (CDC 10) : choisir une
 * image, ou retirer la photo actuelle. L'aperçu montre le recadrage carré
 * qui sera réellement enregistré.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoEditor(
    name: String,
    avatarKey: String,
    existingPhoto: String?,
    chosen: ByteArray?,
    busy: Boolean,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Appui long sur la photo : la voir en grand avant d'enregistrer.
    var visionneuse by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val apercu = remember(chosen) {
        chosen?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
    }
    val aUnePhoto = apercu != null || existingPhoto != null
    val description = stringResource(R.string.contact_photo_change)
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Box(
                Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClickLabel = description,
                        onLongClickLabel = stringResource(R.string.contact_view_photo),
                        onLongClick = if (aUnePhoto) {
                            {
                                haptics.longPress()
                                visionneuse = true
                            }
                        } else {
                            null
                        },
                        onClick = { if (aUnePhoto) menu = true else onPick() },
                    )
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(targetState = apercu, animationSpec = tween(220), label = "photo") { image ->
                    if (image != null) {
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(112.dp).clip(CircleShape),
                        )
                    } else {
                        Avatar(name = name, key = avatarKey, photoUri = existingPhoto, size = 112.dp)
                    }
                }
                if (busy) {
                    Box(
                        Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center,
                    ) { FindayLoader(size = 32.dp, color = MaterialTheme.colorScheme.inverseOnSurface) }
                }
            }
            // Pastille d'appareil photo : signale que la photo se touche.
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.contact_photo_choose)) },
                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                    onClick = {
                        menu = false
                        onPick()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.contact_photo_remove)) },
                    leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                    onClick = {
                        menu = false
                        onRemove()
                    },
                )
            }
        }
        TextButton(onClick = onPick) {
            Text(stringResource(if (aUnePhoto) R.string.contact_photo_change else R.string.contact_photo_add))
        }
    }
    if (visionneuse) {
        PhotoViewer(model = chosen ?: existingPhoto, title = name, onDismiss = { visionneuse = false })
    }
}
