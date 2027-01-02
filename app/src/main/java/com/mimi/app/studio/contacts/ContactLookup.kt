package com.mimi.app.studio.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale
import org.json.JSONObject
import kotlin.math.min

data class Contact(
    val id: Long = 0L,
    val name: String,
    val phone: String,
    val nicknames: List<String> = emptyList(),
)

sealed interface ContactLookupResult {
    data class Found(val contact: Contact) : ContactLookupResult
    data class Many(val matches: List<Contact>) : ContactLookupResult
    data object None : ContactLookupResult
    data object NoPermission : ContactLookupResult
}

/**
 * Looks up a spoken name in the phone contacts.
 * Matching order: 1) exact Tamil or Latin name, 2) alias from assets/contact_aliases.json,
 * 3) fuzzy match (Levenshtein distance 2 or less on normalized Latin letters).
 * So "AMA", "aamaa", "amma" and "அம்மா" all reach the same entries.
 */
object ContactLookup {
    private const val ALIAS_ASSET = "contact_aliases.json"
    private val TAMIL_SUFFIXES = listOf("க்கு", "வை", "ஐ", "உ", "ிடம்", "கிட்ட")

    fun lookup(context: Context, query: String): ContactLookupResult {
        val q = stripSuffix(normalize(query))
        if (q.isEmpty()) return ContactLookupResult.None
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return ContactLookupResult.NoPermission

        val all = readContacts(context)
        if (all.isEmpty()) return ContactLookupResult.None

        val terms = expand(context, q)
        val namesOf = { contact: Contact -> listOf(contact.name) + contact.nicknames }

        // Step 1: exact Tamil or Latin name (and alias expansion from the same group).
        val exact = all.filter { contact ->
            namesOf(contact).any { name -> normalize(name) in terms }
        }
        if (exact.isNotEmpty()) return toResult(exact)

        // Step 2: alias or partial name match.
        val latinTerms = terms.map { latinize(it) }.filter { it.length >= 3 }
        val partial = all.filter { contact ->
            namesOf(contact).any { name ->
                val normalizedName = normalize(name)
                val latinName = latinize(name)
                terms.any { term ->
                    term.length >= 3 &&
                        (normalizedName.contains(term) || term.contains(normalizedName))
                } || latinTerms.any { term ->
                    latinName.length >= 3 &&
                        (latinName.contains(term) || term.contains(latinName))
                }
            }
        }
        if (partial.isNotEmpty()) return toResult(partial)

        // Step 3: fuzzy match on normalized Latin letters (Levenshtein distance 2 or less).
        val fuzzy = all.filter { contact ->
            namesOf(contact).any { name ->
                val latinName = latinize(name)
                val normalizedName = normalize(name)
                terms.any { term ->
                    val latinTerm = latinize(term)
                    (latinTerm.length >= 3 && latinName.length >= 3 &&
                        levenshtein(latinTerm, latinName) <= 2) ||
                        (normalizedName.length >= 3 && term.length >= 3 &&
                            levenshtein(term, normalizedName) <= 2)
                }
            }
        }
        if (fuzzy.isNotEmpty()) return toResult(fuzzy)
        return ContactLookupResult.None
    }

    /** Picks one entry from a numbered list by its number or by its name. Never guesses between two names. */
    fun pick(text: String, candidates: List<Contact>): Contact? {
        if (candidates.isEmpty()) return null
        val compact = normalize(text)
        if (compact.isEmpty()) return null
        val number = compact.split(" ").firstOrNull()?.toIntOrNull()
        if (number != null) {
            return candidates.getOrNull(number - 1)
        }
        val exact = candidates.filter { candidate ->
            (listOf(candidate.name) + candidate.nicknames).any { normalize(it) == compact }
        }
        if (exact.size == 1) return exact.first()
        if (exact.size > 1) return null
        val latinQuery = latinize(compact)
        if (latinQuery.length < 3) return null
        val fuzzy = candidates.filter { candidate ->
            (listOf(candidate.name) + candidate.nicknames).any { name ->
                val latinName = latinize(name)
                latinName.length >= 3 && levenshtein(latinQuery, latinName) <= 2
            }
        }
        return fuzzy.singleOrNull()
    }

    fun maskPhone(phone: String): String {
        val digits = phone.filter { it.isDigit() }
        if (digits.length <= 2) return digits
        return digits.take(2) + "x".repeat(digits.length - 2)
    }

    fun describe(contact: Contact): String = "${contact.name} (${maskPhone(contact.phone)})"

    private fun toResult(matches: List<Contact>): ContactLookupResult {
        val distinct = matches.distinctBy { it.phone }.sortedBy { it.name.lowercase(Locale.ROOT) }
        return when {
            distinct.isEmpty() -> ContactLookupResult.None
            distinct.size == 1 -> ContactLookupResult.Found(distinct.first())
            else -> ContactLookupResult.Many(distinct)
        }
    }

    private fun expand(context: Context, q: String): List<String> {
        val variants = buildList {
            add(q)
            TAMIL_SUFFIXES.forEach { suffix ->
                if (q.endsWith(suffix) && q.length > suffix.length) {
                    add(q.removeSuffix(suffix))
                }
            }
        }.map { normalize(it) }.filter { it.isNotEmpty() }.distinct()
        val groups = loadGroups(context)
        val group = groups.firstOrNull { group ->
            group.any { alias -> normalize(alias) in variants }
        }
        return if (group != null) {
            (group + variants).map { normalize(it) }.filter { it.isNotEmpty() }.distinct()
        } else {
            variants
        }
    }

    private fun loadGroups(context: Context): List<List<String>> = runCatching {
        val raw = context.assets.open(ALIAS_ASSET).bufferedReader().use { it.readText() }
        val array = JSONObject(raw).optJSONArray("groups") ?: return emptyList()
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val arr = obj.optJSONArray("aliases") ?: return@mapNotNull null
            val name = obj.optString("name").takeIf { it.isNotBlank() }
            (listOfNotNull(name) + (0 until arr.length()).map { arr.optString(it) })
                .filter { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    private fun readContacts(context: Context): List<Contact> {
        val nicknames = readNicknames(context)
        val result = mutableListOf<Contact>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC",
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val id = if (idIndex >= 0) cursor.getLong(idIndex) else 0L
                    val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                    val number = if (numberIndex >= 0) cursor.getString(numberIndex) else null
                    val digits = number?.filter { it.isDigit() }.orEmpty()
                    if (!name.isNullOrBlank() && digits.isNotEmpty()) {
                        result += Contact(
                            id = id,
                            name = name.trim(),
                            phone = digits,
                            nicknames = nicknames[id].orEmpty(),
                        )
                    }
                }
            }
        }
        return result
    }

    private fun readNicknames(context: Context): Map<Long, List<String>> {
        val result = mutableMapOf<Long, MutableList<String>>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.CONTACT_ID,
                    ContactsContract.Data.DATA1,
                ),
                ContactsContract.Data.MIMETYPE + " = ?",
                arrayOf(ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE),
                null,
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(ContactsContract.Data.CONTACT_ID)
                val dataIndex = cursor.getColumnIndex(ContactsContract.Data.DATA1)
                while (cursor.moveToNext()) {
                    val id = if (idIndex >= 0) cursor.getLong(idIndex) else 0L
                    val data = if (dataIndex >= 0) cursor.getString(dataIndex) else null
                    if (id != 0L && !data.isNullOrBlank()) {
                        result.getOrPut(id) { mutableListOf() }.add(data.trim())
                    }
                }
            }
        }
        return result
    }

    private fun stripSuffix(value: String): String {
        for (suffix in TAMIL_SUFFIXES) {
            if (value.endsWith(suffix) && value.length > suffix.length) {
                return value.removeSuffix(suffix).trim()
            }
        }
        return value
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun latinize(value: String): String =
        value.lowercase(Locale.ROOT).replace(Regex("[^a-z]+"), "")

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = min(
                    min(current[j - 1] + 1, previous[j] + 1),
                    previous[j - 1] + cost,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
