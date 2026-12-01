package com.finday.app.ui.contacts

import android.content.Intent
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import androidx.activity.compose.BackHandler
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
import com.finday.app.data.contacts.ContactPhone
import com.finday.app.data.contacts.Labeled
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.navigation.Routes
import kotlinx.coroutines.launch

/** Ligne éditable (numéro, e-mail ou adresse) ; l'identifiant sert de clé stable à l'animation. */
private class Field(val id: Int, value: String, type: Int, label: String?) {
    var value by mutableStateOf(value)
    var type by mutableIntStateOf(type)
    var label by mutableStateOf(label)
}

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

    var prochainId by remember { mutableIntStateOf(0) }
    fun champ(value: String = "", type: Int = 0, label: String? = null) = Field(prochainId++, value, type, label)

    var detail by remember { mutableStateOf<ContactDetail?>(null) }
    var charge by remember { mutableStateOf(id == null) }
    var prenom by remember { mutableStateOf("") }
    var nom by remember { mutableStateOf("") }
    var organisation by remember { mutableStateOf("") }
    var poste by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val numeros = remember { mutableStateListOf<Field>() }
    val emails = remember { mutableStateListOf<Field>() }
    val adresses = remember { mutableStateListOf<Field>() }
    var initial by remember { mutableStateOf<ContactDraft?>(null) }
    var enregistrement by remember { mutableStateOf(false) }
    var confirmerAbandon by remember { mutableStateOf(false) }

    fun brouillon() = ContactDraft(
        givenName = prenom,
        familyName = nom,
        organization = organisation,
        jobTitle = poste,
        phones = numeros.filter { it.value.isNotBlank() }.map { ContactPhone(it.value.trim(), it.type, it.label) },
        emails = emails.filter { it.value.isNotBlank() }.map { Labeled(it.value.trim(), it.type, it.label) },
        addresses = adresses.filter { it.value.isNotBlank() }.map { Labeled(it.value.trim(), it.type, it.label) },
        note = note,
    )

    // Préremplissage : la fiche existante, ou le numéro transmis par le
    // journal d'appels ou une conversation (CDC 6 : ajout d'un inconnu).
    LaunchedEffect(id, perm.granted) {
        if (initial != null || !perm.granted) return@LaunchedEffect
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
                d.phones.forEach { numeros += champ(it.number, it.type, it.label) }
                d.emails.forEach { emails += champ(it.value, it.type, it.label) }
                d.addresses.forEach { adresses += champ(it.value, it.type, it.label) }
            }
        } else if (!number.isNullOrBlank()) {
            numeros += champ(number, CommonDataKinds.Phone.TYPE_MOBILE)
        }
        if (numeros.isEmpty()) numeros += champ("", CommonDataKinds.Phone.TYPE_MOBILE)
        initial = brouillon()
        charge = true
    }

    val actuel = brouillon()
    val modifie = initial != null && actuel != initial
    val vide = prenom.isBlank() && nom.isBlank() && organisation.isBlank() &&
        actuel.phones.isEmpty() && actuel.emails.isEmpty()

    fun quitter() {
        if (modifie) confirmerAbandon = true else nav.back()
    }

    fun enregistrer() {
        if (!perm.granted) {
            perm.request()
            return
        }
        enregistrement = true
        scope.launch {
            val nouvelId = container.contacts.save(actuel, detail?.rawContactIds?.firstOrNull())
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
                title = { Text(stringResource(if (id == null) R.string.contact_new else R.string.contact_edit)) },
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
                    val d = detail
                    if (d != null) {
                        // La photo passe par l'éditeur d'Android dans ce lot : Finday
                        // n'écrit pas encore d'image dans le répertoire.
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(name = d.name, key = d.phones.firstOrNull()?.number?.let { PhoneNumbers.key(it) } ?: d.name, photoUri = d.photoUri, size = 56.dp)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                TextButton(onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_EDIT, ContactsContract.Contacts.getLookupUri(d.id, d.lookupKey))
                                                .putExtra("finishActivityOnSaveCompleted", true),
                                        )
                                    }
                                }) { Text(stringResource(R.string.contact_edit_photo)) }
                                Text(
                                    stringResource(R.string.contact_edit_photo_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }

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
