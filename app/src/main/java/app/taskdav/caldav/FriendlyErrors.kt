package app.taskdav.caldav

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * Turns technical sync errors (HTTP codes, exception names) into short sentences a person can act on.
 * Works without a Context so the sync engine can use it; the text follows the app language
 * (German, English, Spanish, Italian, French; anything else falls back to English).
 */
object FriendlyErrors {
    /** Picks the text for the current app language; other languages fall back to English. */
    fun tr(de: String, en: String, es: String, ita: String, fr: String): String =
        when (Locale.getDefault().language) {
            "de" -> de
            "es" -> es
            "it" -> ita
            "fr" -> fr
            else -> en
        }

    /** Explanation for an HTTP status code from the server. */
    fun http(code: Int): String = when (code) {
        400 -> tr(
            "Der Server hat die Anfrage abgelehnt (400). Der Eintrag enthält etwas, das der Server nicht versteht.",
            "The server rejected the request (400). The item contains something the server does not understand.",
            "El servidor rechazó la solicitud (400). El elemento contiene algo que el servidor no entiende.",
            "Il server ha rifiutato la richiesta (400). L’elemento contiene qualcosa che il server non capisce.",
            "Le serveur a refusé la requête (400). L’élément contient quelque chose que le serveur ne comprend pas.",
        )
        401 -> tr(
            "Anmeldung fehlgeschlagen (401). Prüfe Benutzername und App-Passwort.",
            "Sign-in failed (401). Check your username and app password.",
            "Error de inicio de sesión (401). Comprueba el usuario y la contraseña de aplicación.",
            "Accesso non riuscito (401). Controlla nome utente e password per le app.",
            "Échec de la connexion (401). Vérifiez l’identifiant et le mot de passe d’application.",
        )
        403 -> tr(
            "Kein Zugriff (403). Der Kalender oder die Liste ist vermutlich schreibgeschützt oder das Konto darf dort nichts ändern.",
            "Access denied (403). The calendar or list is probably read-only, or the account may not change it.",
            "Acceso denegado (403). Probablemente el calendario o la lista es de solo lectura, o la cuenta no puede modificarlo.",
            "Accesso negato (403). Probabilmente il calendario o l’elenco è di sola lettura, oppure l’account non può modificarlo.",
            "Accès refusé (403). L’agenda ou la liste est probablement en lecture seule, ou le compte n’a pas le droit de la modifier.",
        )
        404 -> tr(
            "Nicht gefunden (404). Der Eintrag oder die Liste wurde auf dem Server gelöscht oder verschoben.",
            "Not found (404). The item or list was deleted or moved on the server.",
            "No encontrado (404). El elemento o la lista se eliminó o se movió en el servidor.",
            "Non trovato (404). L’elemento o l’elenco è stato eliminato o spostato sul server.",
            "Introuvable (404). L’élément ou la liste a été supprimé ou déplacé sur le serveur.",
        )
        405 -> tr(
            "Der Server erlaubt diese Aktion hier nicht (405).",
            "The server does not allow this action here (405).",
            "El servidor no permite esta acción aquí (405).",
            "Il server non consente questa azione qui (405).",
            "Le serveur n’autorise pas cette action ici (405).",
        )
        409 -> tr(
            "Konflikt (409). Der Eintrag wurde zwischenzeitlich auf dem Server geändert.",
            "Conflict (409). The item was changed on the server in the meantime.",
            "Conflicto (409). El elemento se modificó entretanto en el servidor.",
            "Conflitto (409). Nel frattempo l’elemento è stato modificato sul server.",
            "Conflit (409). L’élément a été modifié entre-temps sur le serveur.",
        )
        412 -> tr(
            "Der Eintrag wurde auf dem Server geändert (412). Er wird beim nächsten Abgleich neu geladen.",
            "The item changed on the server (412). It will be reloaded on the next sync.",
            "El elemento cambió en el servidor (412). Se volverá a cargar en la próxima sincronización.",
            "L’elemento è cambiato sul server (412). Verrà ricaricato alla prossima sincronizzazione.",
            "L’élément a changé sur le serveur (412). Il sera rechargé lors de la prochaine synchronisation.",
        )
        413 -> tr(
            "Der Eintrag ist zu groß für den Server (413).",
            "The item is too large for the server (413).",
            "El elemento es demasiado grande para el servidor (413).",
            "L’elemento è troppo grande per il server (413).",
            "L’élément est trop volumineux pour le serveur (413).",
        )
        423 -> tr(
            "Der Eintrag ist auf dem Server gesperrt (423). Versuche es später erneut.",
            "The item is locked on the server (423). Try again later.",
            "El elemento está bloqueado en el servidor (423). Inténtalo de nuevo más tarde.",
            "L’elemento è bloccato sul server (423). Riprova più tardi.",
            "L’élément est verrouillé sur le serveur (423). Réessayez plus tard.",
        )
        429 -> tr(
            "Zu viele Anfragen (429). Warte kurz und versuche es erneut.",
            "Too many requests (429). Wait a moment and try again.",
            "Demasiadas solicitudes (429). Espera un momento e inténtalo de nuevo.",
            "Troppe richieste (429). Attendi un momento e riprova.",
            "Trop de requêtes (429). Patientez un instant puis réessayez.",
        )
        in 500..599 -> tr(
            "Der Server hat ein Problem ($code). Versuche es später erneut.",
            "The server has a problem ($code). Try again later.",
            "El servidor tiene un problema ($code). Inténtalo de nuevo más tarde.",
            "Il server ha un problema ($code). Riprova più tardi.",
            "Le serveur rencontre un problème ($code). Réessayez plus tard.",
        )
        else -> tr(
            "Der Server hat mit Fehler $code geantwortet.",
            "The server answered with error $code.",
            "El servidor respondió con el error $code.",
            "Il server ha risposto con l’errore $code.",
            "Le serveur a répondu avec l’erreur $code.",
        )
    }

    /** Explanation for an exception (network problems, timeouts, certificates, HTTP errors). */
    fun exception(e: Throwable): String {
        var t: Throwable? = e
        while (t != null) {
            when (t) {
                is CalDavException -> {
                    t.httpCode?.let { return http(it) }
                    val m = t.message.orEmpty()
                    if (m.contains("Invalid URL", true)) {
                        return tr(
                            "Die Server-Adresse ist ungültig. Prüfe die Eingabe (mit https://).",
                            "The server address is invalid. Check what you entered (with https://).",
                            "La dirección del servidor no es válida. Comprueba lo que escribiste (con https://).",
                            "L’indirizzo del server non è valido. Controlla quanto inserito (con https://).",
                            "L’adresse du serveur n’est pas valide. Vérifiez votre saisie (avec https://).",
                        )
                    }
                    if (m.contains("No address book", true)) {
                        return tr(
                            "Auf dem Server wurde kein Adressbuch gefunden.",
                            "No address book was found on the server.",
                            "No se encontró ninguna libreta de direcciones en el servidor.",
                            "Sul server non è stata trovata alcuna rubrica.",
                            "Aucun carnet d’adresses n’a été trouvé sur le serveur.",
                        )
                    }
                }
                is UnknownHostException -> return tr(
                    "Der Server ist nicht erreichbar. Prüfe die Internetverbindung und die Server-Adresse.",
                    "The server cannot be reached. Check your internet connection and the server address.",
                    "No se puede acceder al servidor. Comprueba la conexión a internet y la dirección del servidor.",
                    "Il server non è raggiungibile. Controlla la connessione a internet e l’indirizzo del server.",
                    "Le serveur est injoignable. Vérifiez la connexion internet et l’adresse du serveur.",
                )
                is SocketTimeoutException -> return tr(
                    "Der Server antwortet nicht rechtzeitig. Versuche es später erneut.",
                    "The server did not answer in time. Try again later.",
                    "El servidor no respondió a tiempo. Inténtalo de nuevo más tarde.",
                    "Il server non ha risposto in tempo. Riprova più tardi.",
                    "Le serveur n’a pas répondu à temps. Réessayez plus tard.",
                )
                is ConnectException -> return tr(
                    "Keine Verbindung zum Server. Ist er eingeschaltet und erreichbar?",
                    "Could not connect to the server. Is it running and reachable?",
                    "No se pudo conectar con el servidor. ¿Está encendido y accesible?",
                    "Impossibile connettersi al server. È acceso e raggiungibile?",
                    "Impossible de se connecter au serveur. Est-il allumé et joignable ?",
                )
                is SSLException -> return tr(
                    "Die sichere Verbindung (Zertifikat) zum Server ist fehlgeschlagen. Prüfe Adresse und Zertifikat.",
                    "The secure connection (certificate) to the server failed. Check the address and certificate.",
                    "Falló la conexión segura (certificado) con el servidor. Comprueba la dirección y el certificado.",
                    "La connessione sicura (certificato) al server non è riuscita. Controlla indirizzo e certificato.",
                    "La connexion sécurisée (certificat) au serveur a échoué. Vérifiez l’adresse et le certificat.",
                )
                is IOException -> if (t.cause == null) {
                    return fromText(t.message.orEmpty()) ?: tr(
                        "Netzwerkfehler. Prüfe die Internetverbindung.",
                        "Network error. Check your internet connection.",
                        "Error de red. Comprueba la conexión a internet.",
                        "Errore di rete. Controlla la connessione a internet.",
                        "Erreur réseau. Vérifiez la connexion internet.",
                    )
                }
            }
            t = t.cause
        }
        val m = e.message.orEmpty()
        return fromText(m) ?: tr("Unbekannter Fehler.", "Unknown error.", "Error desconocido.", "Errore sconosciuto.", "Erreur inconnue.")
    }

    private val httpRegex = Regex("""HTTP (\d{3})""")

    /** Plain-language reading of a stored technical text, or null when nothing is recognised. */
    fun fromText(raw: String): String? {
        httpRegex.find(raw)?.let { return http(it.groupValues[1].toInt()) }
        val l = raw.lowercase()
        return when {
            "unable to resolve host" in l || "unknownhost" in l -> tr(
                "Der Server ist nicht erreichbar. Prüfe die Internetverbindung.",
                "The server cannot be reached. Check your connection.",
                "No se puede acceder al servidor. Comprueba la conexión.",
                "Il server non è raggiungibile. Controlla la connessione.",
                "Le serveur est injoignable. Vérifiez la connexion.",
            )
            "timeout" in l || "timed out" in l -> tr(
                "Der Server antwortet nicht rechtzeitig.",
                "The server did not answer in time.",
                "El servidor no respondió a tiempo.",
                "Il server non ha risposto in tempo.",
                "Le serveur n’a pas répondu à temps.",
            )
            "ssl" in l || "certificate" in l -> tr(
                "Die sichere Verbindung zum Server ist fehlgeschlagen.",
                "The secure connection to the server failed.",
                "Falló la conexión segura con el servidor.",
                "La connessione sicura al server non è riuscita.",
                "La connexion sécurisée au serveur a échoué.",
            )
            "failed to connect" in l || "connection refused" in l || "connection reset" in l -> tr(
                "Keine Verbindung zum Server.",
                "Could not connect to the server.",
                "No se pudo conectar con el servidor.",
                "Impossibile connettersi al server.",
                "Impossible de se connecter au serveur.",
            )
            "account not configured" in l -> tr(
                "Es ist noch kein Konto eingerichtet.",
                "No account is set up yet.",
                "Todavía no hay ninguna cuenta configurada.",
                "Non è ancora stato configurato alcun account.",
                "Aucun compte n’est encore configuré.",
            )
            else -> null
        }
    }

    private val putDelete = Regex("""^(PUT|DELETE)(?: (event|note))? (.*?): (.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val pull = Regex("""^Pull (tasks|events|notes) (.*?): (.*)$""", RegexOption.DOT_MATCHES_ALL)

    /** One entry of the "issues" list of a sync, e.g. "PUT event Zahnarzt: HTTP 403". */
    fun issue(raw: String): String {
        putDelete.matchEntire(raw.trim())?.let { m ->
            val (verb, kind, name, rest) = m.destructured
            val put = verb == "PUT"
            val what = when (kind) {
                "event" -> tr("Termin", "Event", "Evento", "Evento", "Événement")
                "note" -> tr("Notiz", "Note", "Nota", "Nota", "Note")
                else -> tr("Aufgabe", "Task", "Tarea", "Attività", "Tâche")
            }
            val reason = fromText(rest) ?: rest.lineSequence().firstOrNull().orEmpty()
            return if (put) {
                tr(
                    "$what „$name“ konnte nicht gespeichert werden: $reason",
                    "$what “$name”: saving failed – $reason",
                    "$what «$name»: error al guardar – $reason",
                    "$what «$name»: salvataggio non riuscito – $reason",
                    "$what « $name » : échec de l’enregistrement – $reason",
                )
            } else {
                tr(
                    "$what „$name“ konnte nicht gelöscht werden: $reason",
                    "$what “$name”: deleting failed – $reason",
                    "$what «$name»: error al eliminar – $reason",
                    "$what «$name»: eliminazione non riuscita – $reason",
                    "$what « $name » : échec de la suppression – $reason",
                )
            }
        }
        pull.matchEntire(raw.trim())?.let { m ->
            val (kind, name, rest) = m.destructured
            val reason = fromText(rest) ?: rest.lineSequence().firstOrNull().orEmpty()
            return when (kind) {
                "events" -> tr(
                    "Termine aus „$name“ konnten nicht geladen werden: $reason",
                    "Could not load events from “$name”: $reason",
                    "No se pudieron cargar los eventos de «$name»: $reason",
                    "Impossibile caricare gli eventi da «$name»: $reason",
                    "Impossible de charger les événements de « $name » : $reason",
                )
                "notes" -> tr(
                    "Notizen aus „$name“ konnten nicht geladen werden: $reason",
                    "Could not load notes from “$name”: $reason",
                    "No se pudieron cargar las notas de «$name»: $reason",
                    "Impossibile caricare le note da «$name»: $reason",
                    "Impossible de charger les notes de « $name » : $reason",
                )
                else -> tr(
                    "Aufgaben aus „$name“ konnten nicht geladen werden: $reason",
                    "Could not load tasks from “$name”: $reason",
                    "No se pudieron cargar las tareas de «$name»: $reason",
                    "Impossibile caricare le attività da «$name»: $reason",
                    "Impossible de charger les tâches de « $name » : $reason",
                )
            }
        }
        if (raw.startsWith("Collection refresh")) {
            val reason = fromText(raw) ?: raw.substringAfter(": ", raw)
            return tr(
                "Die Listen konnten nicht aktualisiert werden: $reason",
                "Could not refresh the lists: $reason",
                "No se pudieron actualizar las listas: $reason",
                "Impossibile aggiornare gli elenchi: $reason",
                "Impossible d’actualiser les listes : $reason",
            )
        }
        if (raw.startsWith("Refresh linked events")) {
            return tr(
                "Verknüpfte Termine konnten nicht aktualisiert werden.",
                "Could not refresh linked events.",
                "No se pudieron actualizar los eventos vinculados.",
                "Impossibile aggiornare gli eventi collegati.",
                "Impossible d’actualiser les événements liés.",
            )
        }
        return fromText(raw) ?: raw.lineSequence().firstOrNull().orEmpty()
    }

    /** Whole sync summary in plain language. */
    fun syncSummary(
        pushed: Int,
        pulled: Int?,
        pending: Int,
        issues: List<String>,
    ): String {
        val parts = mutableListOf<String>()
        if (issues.isEmpty()) {
            parts += if (pushed == 0 && (pulled ?: 0) == 0) {
                tr(
                    "Alles auf dem neuesten Stand.",
                    "Everything is up to date.",
                    "Todo está al día.",
                    "Tutto è aggiornato.",
                    "Tout est à jour.",
                )
            } else {
                buildString {
                    append(tr("Abgleich fertig", "Sync finished", "Sincronización terminada", "Sincronizzazione completata", "Synchronisation terminée"))
                    val bits = mutableListOf<String>()
                    if (pushed > 0) {
                        bits += tr("$pushed hochgeladen", "$pushed uploaded", "$pushed subidos", "$pushed caricati", "$pushed envoyés")
                    }
                    if ((pulled ?: 0) > 0) {
                        bits += tr("$pulled geladen", "$pulled downloaded", "$pulled descargados", "$pulled scaricati", "$pulled reçus")
                    }
                    if (bits.isNotEmpty()) append(" (").append(bits.joinToString(", ")).append(")")
                    append('.')
                }
            }
        } else {
            parts += tr(
                "Abgleich mit Problemen:",
                "Sync had problems:",
                "La sincronización tuvo problemas:",
                "La sincronizzazione ha avuto problemi:",
                "La synchronisation a rencontré des problèmes :",
            )
            parts += issues.take(3).joinToString(" ") { "• " + issue(it) }
            if (issues.size > 3) {
                val more = issues.size - 3
                parts += tr("… und $more weitere.", "… and $more more.", "… y $more más.", "… e altri $more.", "… et $more autres.")
            }
        }
        if (pending > 0) {
            parts += tr(
                "$pending Änderung(en) warten noch auf das Hochladen.",
                "$pending change(s) still waiting to upload.",
                "$pending cambio(s) pendiente(s) de subir.",
                "$pending modifica/modifiche in attesa di caricamento.",
                "$pending modification(s) en attente d’envoi.",
            )
        }
        return parts.joinToString(" ")
    }

    /** Message for an interrupted sync (offline or similar). */
    fun offline(e: Throwable): String {
        val why = exception(e)
        return tr(
            "Abgleich nicht möglich: $why Deine Änderungen bleiben auf dem Gerät erhalten.",
            "Sync not possible: $why Your changes are kept on this device.",
            "No se puede sincronizar: $why Tus cambios se conservan en este dispositivo.",
            "Sincronizzazione non possibile: $why Le tue modifiche restano su questo dispositivo.",
            "Synchronisation impossible : $why Vos modifications sont conservées sur cet appareil.",
        )
    }

    /** "Saved" messages shown after a local edit (see TaskRepository.tryPushLocalChanges). */
    fun savedOnDevice(): String = tr(
        "Auf diesem Gerät gespeichert.",
        "Saved on this device.",
        "Guardado en este dispositivo.",
        "Salvato su questo dispositivo.",
        "Enregistré sur cet appareil.",
    )

    fun savedWillSync(): String = tr(
        "Auf dem Gerät gespeichert. Wird abgeglichen, sobald du online bist.",
        "Saved on device. Will sync when online.",
        "Guardado en el dispositivo. Se sincronizará cuando haya conexión.",
        "Salvato sul dispositivo. Verrà sincronizzato quando sarai online.",
        "Enregistré sur l’appareil. Sera synchronisé dès que vous serez en ligne.",
    )

    fun localOnlyNothingToSync(): String = tr(
        "Nur-lokal-Modus – es gibt nichts abzugleichen.",
        "Local-only mode — nothing to sync.",
        "Modo solo local: no hay nada que sincronizar.",
        "Modalità solo locale: niente da sincronizzare.",
        "Mode local uniquement : rien à synchroniser.",
    )

    /** Title given to an item that was saved without one. */
    fun untitled(): String = tr("Ohne Titel", "Untitled", "Sin título", "Senza titolo", "Sans titre")
}
