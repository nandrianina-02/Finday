package com.finday.app.core.util

import android.content.ContentResolver
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.FlowPreview

/**
 * Signale chaque changement d'un fournisseur Android (SMS, journal d'appels,
 * contacts), avec une première émission immédiate. Les rafales (réception de
 * plusieurs SMS, synchronisation de contacts) sont regroupées.
 */
@OptIn(FlowPreview::class)
fun ContentResolver.changes(vararg uris: Uri): Flow<Unit> = callbackFlow {
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            trySend(Unit)
        }
    }
    uris.forEach { uri ->
        runCatching { registerContentObserver(uri, true, observer) }
    }
    awaitClose { unregisterContentObserver(observer) }
}
    .buffer(1, BufferOverflow.DROP_OLDEST)
    .debounce(250)
    .onStart { emit(Unit) }
    .conflate()

fun Cursor.str(col: String): String? {
    val i = getColumnIndex(col)
    return if (i < 0 || isNull(i)) null else getString(i)
}

fun Cursor.long(col: String, def: Long = 0L): Long {
    val i = getColumnIndex(col)
    return if (i < 0 || isNull(i)) def else getLong(i)
}

fun Cursor.int(col: String, def: Int = 0): Int {
    val i = getColumnIndex(col)
    return if (i < 0 || isNull(i)) def else getInt(i)
}

/** Requête tolérante : un fournisseur absent ou refusé donne null plutôt qu'un plantage. */
fun ContentResolver.safeQuery(
    uri: Uri,
    projection: Array<String>? = null,
    selection: String? = null,
    args: Array<String>? = null,
    sort: String? = null,
): Cursor? = try {
    query(uri, projection, selection, args, sort)
} catch (_: SecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: UnsupportedOperationException) {
    null
} catch (_: android.database.sqlite.SQLiteException) {
    null
}
