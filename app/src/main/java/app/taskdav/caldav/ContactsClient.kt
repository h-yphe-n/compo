package app.taskdav.caldav

import app.taskdav.data.AccountCredentials
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URI

data class Contact(val name: String, val email: String)

/** [year] is null when the contact only stores day and month. */
data class Birthday(val name: String, val month: Int, val day: Int, val year: Int?)

/** Reads contacts (name + e-mail) from the CardDAV address books of the same account (e.g. Nextcloud Contacts). */
class ContactsClient(
    private val httpFactory: CalDavHttpFactory = CalDavHttpFactory(),
) {
    fun load(credentials: AccountCredentials): List<Contact> {
        val all = LinkedHashMap<String, Contact>()
        for (card in allCards(credentials)) {
            parseVCard(card)?.let { all.putIfAbsent(if (it.email.isNotBlank()) it.email.lowercase() else "name:" + it.name.lowercase(), it) }
        }
        return all.values.sortedBy { it.name.lowercase() }
    }

    /** Birthdays (BDAY) of all contacts that have one. */
    fun loadBirthdays(credentials: AccountCredentials): List<Birthday> =
        allCards(credentials).mapNotNull { parseBirthday(it) }
            .distinctBy { it.name.lowercase() + "|" + it.month + "-" + it.day }
            .sortedBy { it.name.lowercase() }

    private fun allCards(credentials: AccountCredentials): List<String> {
        val client = httpFactory.create(credentials)
        val base = MultistatusParser.ensureTrailingSlash(credentials.baseUrl)
        val home = discoverAddressbookHome(client, base, credentials)
            ?: throw CalDavException("No address book found on this server")
        val cards = ArrayList<String>()
        for (book in listAddressbooks(client, home)) {
            val xml = client.report(book, ADDRESSBOOK_QUERY).use { it.requireSuccess("REPORT contacts") }
            cards += extractAddressData(xml)
        }
        return cards
    }

    private fun parseBirthday(card: String): Birthday? {
        val lines = card.replace("\r\n ", "").replace("\n ", "").lines()
        val line = lines.firstOrNull { it.substringBefore(':').substringBefore(';').equals("BDAY", true) } ?: return null
        val value = line.substringAfter(':').trim()
        val omitYear = line.substringBefore(':').contains("OMIT-YEAR", true)
        val m = Regex("^(?:(\\d{4})-?|--)(\\d{2})-?(\\d{2})").find(value) ?: return null
        val year = m.groupValues[1].toIntOrNull()?.takeIf { !omitYear && it > 1604 }
        val month = m.groupValues[2].toInt()
        val day = m.groupValues[3].toInt()
        if (month !in 1..12 || day !in 1..31) return null
        val name = parseVCard(card)?.name ?: return null
        return Birthday(name, month, day, year)
    }

    private fun discoverAddressbookHome(
        client: okhttp3.OkHttpClient,
        base: String,
        credentials: AccountCredentials,
    ): String? {
        try {
            val principalHref = client.propfind(base, 0, CURRENT_USER_PRINCIPAL).use {
                MultistatusParser.firstHref(it.requireSuccess("PROPFIND principal"), "current-user-principal")
            }
            if (principalHref != null) {
                val principal = MultistatusParser.resolveHref(URI(base), principalHref)
                val homeHref = client.propfind(principal, 0, ADDRESSBOOK_HOME).use {
                    MultistatusParser.firstHref(it.requireSuccess("PROPFIND addressbook-home"), "addressbook-home-set")
                }
                if (homeHref != null) {
                    return MultistatusParser.ensureTrailingSlash(
                        MultistatusParser.resolveHref(URI(MultistatusParser.ensureTrailingSlash(principal)), homeHref),
                    )
                }
            }
        } catch (e: CalDavException) {
            if (e.isAuthFailure) throw e
        } catch (_: Exception) {
        }
        // Nextcloud default layout: https://host/remote.php/dav/addressbooks/users/<user>/
        val idx = base.indexOf("/remote.php/dav/")
        if (idx >= 0) {
            val root = base.substring(0, idx + "/remote.php/dav/".length)
            return root + "addressbooks/users/" + java.net.URLEncoder.encode(credentials.username, "UTF-8") + "/"
        }
        return null
    }

    private fun listAddressbooks(client: okhttp3.OkHttpClient, home: String): List<String> {
        val xml = client.propfind(home, 1, RESOURCE_TYPES).use { it.requireSuccess("PROPFIND address books") }
        val base = URI(home)
        val result = mutableListOf<String>()
        val parser = newParser(xml)
        var inResponse = false
        var href: String? = null
        var isBook = false
        var inResourceType = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when {
                    parser.name.equals("response", true) -> { inResponse = true; href = null; isBook = false }
                    inResponse && parser.name.equals("href", true) && href == null -> href = parser.nextText().trim()
                    inResponse && parser.name.equals("resourcetype", true) -> inResourceType = true
                    inResourceType && parser.name.equals("addressbook", true) -> isBook = true
                }
                XmlPullParser.END_TAG -> when {
                    parser.name.equals("resourcetype", true) -> inResourceType = false
                    parser.name.equals("response", true) -> {
                        if (inResponse && isBook && href != null) {
                            result += MultistatusParser.ensureTrailingSlash(MultistatusParser.resolveHref(base, href!!))
                        }
                        inResponse = false
                    }
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun extractAddressData(xml: String): List<String> {
        val cards = mutableListOf<String>()
        val parser = newParser(xml)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("address-data", true)) {
                cards += parser.nextText()
            }
            event = parser.next()
        }
        return cards
    }

    private fun parseVCard(card: String): Contact? {
        val lines = card.replace("\r\n ", "").replace("\n ", "").lines()
        var fn: String? = null
        var n: String? = null
        var email: String? = null
        var org: String? = null
        for (line in lines) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).substringBefore(';').uppercase()
            val value = line.substring(colon + 1).trim()
            when (key) {
                "FN" -> if (fn == null) fn = unescape(value)
                "N" -> if (n == null) n = value.split(';').filter { it.isNotBlank() }.reversed().joinToString(" ") { unescape(it) }
                "EMAIL" -> if (email == null && value.contains('@')) email = value
                "ORG" -> if (org == null) org = unescape(value.substringBefore(';'))
            }
        }
        // Contacts with only a first/last name (no e-mail) are kept: they are still useful as "with whom".
        val mail = email?.trim()?.takeIf { it.isNotBlank() }.orEmpty()
        val name = fn?.takeIf { it.isNotBlank() } ?: n?.takeIf { it.isNotBlank() }
            ?: org?.takeIf { it.isNotBlank() } ?: mail
        if (name.isBlank()) return null
        return Contact(name.replace('\t', ' ').trim(), mail)
    }

    private fun unescape(s: String) = s
    .replace("\\,", ",")
    .replace("\\;", ";")
    .replace("\\n", " ")
    .replace("\\N", " ")
    .replace("\\\\", "\\")
    
    private fun newParser(xml: String): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser().apply {
            setInput(StringReader(xml))
        }

    companion object {
        private const val CURRENT_USER_PRINCIPAL = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:"><d:prop><d:current-user-principal/></d:prop></d:propfind>"""
        private const val ADDRESSBOOK_HOME = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:" xmlns:card="urn:ietf:params:xml:ns:carddav"><d:prop><card:addressbook-home-set/></d:prop></d:propfind>"""
        private const val RESOURCE_TYPES = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
        private const val ADDRESSBOOK_QUERY = """<?xml version="1.0" encoding="utf-8" ?>
<card:addressbook-query xmlns:d="DAV:" xmlns:card="urn:ietf:params:xml:ns:carddav">
  <d:prop><card:address-data><card:prop name="FN"/><card:prop name="N"/><card:prop name="EMAIL"/><card:prop name="ORG"/><card:prop name="BDAY"/></card:address-data></d:prop>
</card:addressbook-query>"""

        @Volatile private var cache: List<Contact>? = null
        @Volatile private var cachedAt = 0L

        fun cached(maxAgeMs: Long = 10 * 60_000L): List<Contact>? =
            cache?.takeIf { System.currentTimeMillis() - cachedAt < maxAgeMs }

        fun remember(list: List<Contact>) {
            cache = list
            cachedAt = System.currentTimeMillis()
        }
    }
}
