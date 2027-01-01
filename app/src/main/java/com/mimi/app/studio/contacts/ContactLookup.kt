package com.mimi.app.studio.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale
import org.json.JSONObject

data class Contact(val name: String, val phone: String)

sealed interface ContactLookupResult {
    data class Found(val contact: Contact) : ContactLookupResult
    data class Many(val matches: List<Contact>) : ContactLookupResult
    data object None : ContactLookupResult
    data object NoPermission : ContactLookupResult
}

/**
 * Looks up a spoken name in the phone contacts. Aliases come from assets/contact_aliases.json,
 * so "mom", "amma" and "அம்மா" all find the same contact.
 */
object ContactLookup {
    private const val ALIAS_ASSET = "contact_aliases.json"
    private val TAMIL_SUFFIXES = listOf("க்கு", "வை", "ஐ", "உ", "ிடம்", "கிட்ட")

    fun lookup(context: Context, query: String): ContactLookupResult {
        val q = normalize(query)
        if (q.isEmpty()) return ContactLookupResult.None
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return ContactLookupResult.NoPermission

        val terms = expand(context, q)
        val all = readContacts(context)
        if (all.isEmpty()) return ContactLookupResult.None
        val exact = all.filter { contact -> terms.any { term -> normalize(contact.name) == term } }
        val matches = if (exact.isNotEmpty()) {
            exact
        } else {
            all.filter { contact ->
                val name = normalize(contact.name)
                terms.any { term -> term.length >= 3 && (name.contains(term) || term.contains(name)) }
            }
        }
        val distinct = matches.distinctBy { it.phone }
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
        }
        val groups = loadGroups(context)
        val group = groups.firstOrNull { group ->
            group.any { alias -> variants.any { variant -> normalize(alias) == variant } }
        }
        return if (group != null) {
            (group + variants).map { normalize(it) }.filter { it.isNotEmpty() }.distinct()
        } else {
            variants.distinct()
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
        val result = mutableListOf<Contact>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC",
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                    val number = if (numberIndex >= 0) cursor.getString(numberIndex) else null
                    val digits = number?.filter { it.isDigit() }.orEmpty()
                    if (!name.isNullOrBlank() && digits.isNotEmpty()) {
                        result += Contact(name.trim(), digits)
                    }
                }
            }
        }
        return result
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
}
