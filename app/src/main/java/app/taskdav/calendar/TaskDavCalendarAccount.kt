package app.taskdav.calendar

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.provider.CalendarContract
import android.util.Log
import app.taskdav.caldav.FriendlyErrors

/**
 * Registers a device account so Calendar apps list TaskDav next to DAVx⁵ / Google,
 * including for local-only users (no CalDAV required).
 */
object TaskDavCalendarAccount {
    const val ACCOUNT_NAME = "compo"
    const val ACCOUNT_TYPE = "app.compo"

    private const val TAG = "TaskDavCalAccount"

    data class Status(
        val accountPresent: Boolean,
        val calendarId: Long?,
        val message: String,
    )

    fun ensure(context: Context): Account {
        val am = AccountManager.get(context)
        val existing = am.getAccountsByType(ACCOUNT_TYPE)
        val account = if (existing.isNotEmpty()) {
            existing[0]
        } else {
            val acc = Account(ACCOUNT_NAME, ACCOUNT_TYPE)
            val added = am.addAccountExplicitly(acc, null, null)
            if (!added) {
                Log.e(TAG, "addAccountExplicitly failed for $ACCOUNT_TYPE")
                // Still return the account object; calendar insert may still work if
                // the system registered the type after a race.
            } else {
                Log.i(TAG, "Created account $ACCOUNT_NAME / $ACCOUNT_TYPE")
            }
            acc
        }
        // Mark calendar authority syncable so Samsung / Google Calendar list the account.
        // Do not requestSync here — SyncAdapter cancellation after permission grant
        // used to crash the process.
        runCatching {
            ContentResolver.setIsSyncable(account, CalendarContract.AUTHORITY, 1)
            ContentResolver.setSyncAutomatically(account, CalendarContract.AUTHORITY, true)
        }.onFailure { Log.w(TAG, "setSyncAutomatic failed", it) }
        return account
    }

    fun isPresent(context: Context): Boolean =
        runCatching {
            AccountManager.get(context).getAccountsByType(ACCOUNT_TYPE).isNotEmpty()
        }.getOrDefault(false)

    fun status(context: Context): Status {
        return runCatching {
            val accountPresent = isPresent(context)
            val calendarId = findCalendarId(context)
            val message = when {
                accountPresent && calendarId != null ->
                    FriendlyErrors.tr(
                        "Das compo-Konto ist aktiv – aktiviere es in der Kalenderliste deiner Kalender-App.",
                        "The compo account is active — enable it in the Calendar app's calendar list.",
                        "La cuenta de compo está activa: actívala en la lista de calendarios de tu app de calendario.",
                        "L’account compo è attivo: attivalo nell’elenco calendari della tua app Calendario.",
                        "Le compte compo est actif : activez-le dans la liste des agendas de votre application Agenda.",
                    )
                accountPresent && calendarId == null ->
                    FriendlyErrors.tr(
                        "Das compo-Konto existiert, aber es gibt noch keinen Kalender. Schalte die Veröffentlichung aus und wieder ein.",
                        "The compo account exists but no calendar yet. Toggle publish off/on.",
                        "La cuenta de compo existe, pero aún no hay calendario. Desactiva y vuelve a activar la publicación.",
                        "L’account compo esiste ma non c’è ancora un calendario. Disattiva e riattiva la pubblicazione.",
                        "Le compte compo existe mais il n’y a pas encore d’agenda. Désactivez puis réactivez la publication.",
                    )
                else ->
                    FriendlyErrors.tr(
                        "Das compo-Konto wurde noch nicht angelegt. Schalte „compo im Android-Kalender anzeigen“ ein.",
                        "The compo account has not been created yet. Turn on showing compo in the Android calendar.",
                        "La cuenta de compo aún no se ha creado. Activa la opción de mostrar compo en el calendario de Android.",
                        "L’account compo non è ancora stato creato. Attiva la visualizzazione di compo nel calendario Android.",
                        "Le compte compo n’a pas encore été créé. Activez l’affichage de compo dans l’agenda Android.",
                    )
            }
            Status(accountPresent, calendarId, message)
        }.getOrElse { e ->
            Log.w(TAG, "status check failed", e)
            Status(
                accountPresent = false,
                calendarId = null,
                message = FriendlyErrors.tr(
                    "Der Kalenderstatus konnte nicht geprüft werden (eventuell fehlt eine Berechtigung).",
                    "Could not check calendar status (permission may be needed).",
                    "No se pudo comprobar el estado del calendario (puede faltar un permiso).",
                    "Impossibile verificare lo stato del calendario (potrebbe servire un’autorizzazione).",
                    "Impossible de vérifier l’état de l’agenda (une autorisation est peut-être nécessaire).",
                ),
            )
        }
    }

    fun findCalendarId(context: Context): Long? {
        return runCatching {
            val projection = arrayOf(CalendarContract.Calendars._ID)
            val selection =
                "${CalendarContract.Calendars.ACCOUNT_NAME}=? AND ${CalendarContract.Calendars.ACCOUNT_TYPE}=?"
            val args = arrayOf(ACCOUNT_NAME, ACCOUNT_TYPE)
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                args,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        }.onFailure { Log.w(TAG, "findCalendarId failed", it) }.getOrNull()
    }

    fun remove(context: Context) {
        val am = AccountManager.get(context)
        for (account in am.getAccountsByType(ACCOUNT_TYPE)) {
            runCatching {
                am.removeAccountExplicitly(account)
            }.onFailure { Log.w(TAG, "removeAccount failed", it) }
        }
    }
}
