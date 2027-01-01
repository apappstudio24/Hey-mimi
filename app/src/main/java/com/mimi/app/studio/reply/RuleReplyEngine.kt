package com.mimi.app.studio.reply

import android.content.Context
import com.mimi.app.studio.actions.AppLauncher
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.data.LogRepository
import com.mimi.app.studio.data.PendingActionDao
import com.mimi.app.studio.data.PendingActionEntity
import com.mimi.app.studio.data.ReminderDao
import com.mimi.app.studio.data.ReminderEntity
import com.mimi.app.studio.reminders.ReminderScheduler
import com.mimi.app.studio.reminders.ReminderTimeParser
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class RuleReplyEngine(
    context: Context,
    private val pendingActionDao: PendingActionDao,
    private val reminderDao: ReminderDao,
    private val logRepository: LogRepository,
) : ReplyEngine {
    private val appContext = context.applicationContext
    private val scripts: List<ScriptEntry> by lazy { loadScripts() }
    private val byId: Map<String, ScriptEntry> by lazy { scripts.associateBy { it.id } }

    override suspend fun reply(input: String): String {
        val text = input.trim()
        val compact = normalize(text)
        if (text.isEmpty()) return defaultFallback()

        val pending = runCatching { withContext(Dispatchers.IO) { pendingActionDao.latestByKind(KIND_SCRIPT) } }
            .getOrNull()
        if (pending != null) {
            val continued = continueScript(pending, text, compact)
            if (continued != null) return continued
        }

        val appTarget = AppLauncher.match(text)
        if (appTarget != null) {
            logRoute("input=\"$compact\" intent=app:${appTarget.name} package=${appTarget.packageName}")
            val result = AppLauncher.open(appContext, appTarget)
            val outcome = if (result.success) "OK" else "FAIL"
            logRoute("LAUNCH $outcome intent=${appTarget.name} package=${result.packageName}")
            return result.message
        }

        val matched = matchTrigger(compact)
        if (matched != null) {
            logRoute("input=\"$compact\" intent=script:${matched.id} package=-")
            if (matched.category == "call_prompt") {
                val name = extractCallName(text)
                if (name != null) {
                    return startCallConfirm(name)
                }
            }
            return startScript(matched)
        }
        val builtIn = builtInReply(text, compact)
        logRoute("input=\"$compact\" intent=builtin package=-")
        return builtIn
    }

    private suspend fun logRoute(message: String) {
        runCatching { logRepository.log(LogLevels.INFO, ROUTE_TAG, message) }
    }

    private suspend fun startCallConfirm(name: String): String {
        val confirmScript = byId["call_confirm"]
        val answers = mapOf("name" to name)
        savePending("call_confirm", answers)
        return render(confirmScript?.reply ?: "{name}-க்கு கால் பண்ணவா?", answers)
    }

    private fun extractCallName(input: String): String? {
        val compact = normalize(input)
        if (compact.isEmpty()) return null
        val words = compact.split(" ")
            .filter { it.isNotBlank() && it !in CALL_STRIP_WORDS }
            .toMutableList()
        if (words.isEmpty()) return null
        val last = words.last()
        for (suffix in CALL_SUFFIXES) {
            if (last.length > suffix.length && last.endsWith(suffix)) {
                words[words.size - 1] = last.removeSuffix(suffix)
                break
            }
        }
        val name = words.joinToString(" ").trim()
        return name.takeIf { it.length >= 2 }
    }

    private suspend fun startScript(script: ScriptEntry): String {
        val answers = emptyMap<String, String>()
        if (script.ask) {
            savePending(script.id, answers)
        } else {
            clearPending()
        }
        return render(script.reply, answers)
    }

    private suspend fun continueScript(
        pending: PendingActionEntity,
        text: String,
        compact: String,
    ): String? {
        val script = byId[pending.state] ?: run {
            clearPending()
            return null
        }
        val answers = parseAnswers(pending.payloadJson).toMutableMap()

        if (script.confirm.isNotEmpty() || script.cancel.isNotEmpty()) {
            if (script.cancel.any { matches(compact, normalize(it)) }) {
                clearPending()
                val target = script.cancelScript?.let { byId[it] } ?: defaultCancel()
                return render(target?.reply ?: FALLBACK, answers)
            }
            if (script.confirm.any { matches(compact, normalize(it)) }) {
                clearPending()
                val target = script.confirmScript?.let { byId[it] }
                return render(target?.reply ?: script.reply, answers)
            }
            if (isNewCommand(text, compact)) {
                clearPending()
                return null
            }
            return render(script.reply, answers)
        }

        if (!script.ask) {
            clearPending()
            return null
        }

        if (isNewCommand(text, compact)) {
            clearPending()
            return null
        }

        answers[script.answerKey ?: "answer"] = text
        val next = script.next?.let { byId[it] }
        if (next == null) {
            clearPending()
            return render(script.reply, answers)
        }
        if (next.id == REMINDER_CONFIRM_ID) {
            return saveReminderOrAsk(answers, text)
        }
        if (next.ask) {
            savePending(next.id, answers)
        } else {
            clearPending()
        }
        return render(next.reply, answers)
    }

    private suspend fun saveReminderOrAsk(
        answers: Map<String, String>,
        whenText: String,
    ): String {
        val what = answers["what"].orEmpty().trim().ifEmpty { "நினைவூட்டல்" }
        val triggerAt = ReminderTimeParser.parse(whenText)
        if (triggerAt == null) {
            savePending(REMINDER_WHEN_ID, answers + ("when" to whenText))
            runCatching {
                logRepository.log(LogLevels.WARN, REMINDER_TAG, "No time found in: $whenText")
            }
            return REMINDER_ASK_TIME
        }
        val now = System.currentTimeMillis()
        val id = runCatching {
            withContext(Dispatchers.IO) {
                reminderDao.insert(
                    ReminderEntity(
                        title = what,
                        timeEpoch = triggerAt,
                        repeatRule = REPEAT_NONE,
                        enabled = true,
                        createdAt = now,
                    ),
                )
            }
        }.getOrDefault(-1L)
        clearPending()
        if (id <= 0L) {
            runCatching {
                logRepository.log(LogLevels.ERROR, REMINDER_TAG, "Reminder save failed for '$what'")
            }
            return "பாஸ், நினைவூட்டலை சேமிக்க முடியல."
        }
        val result = ReminderScheduler.schedule(appContext, id, triggerAt, what)
        val label = ReminderTimeParser.label(triggerAt)
        runCatching {
            logRepository.log(
                LogLevels.INFO,
                REMINDER_TAG,
                "Saved id=$id title=\"$what\" at=$label scheduled=${result.scheduled} exact=${result.exact}",
            )
            if (result.scheduled && !result.exact) {
                logRepository.log(
                    LogLevels.WARN,
                    REMINDER_TAG,
                    "Exact alarm not allowed; downgraded to setAndAllowWhileIdle",
                )
            }
            if (!result.scheduled) {
                logRepository.log(LogLevels.ERROR, REMINDER_TAG, "Alarm schedule failed id=$id")
            }
        }
        if (!result.scheduled) return "பாஸ், அலாரம் செட் பண்ண முடியல."
        return "சரி பாஸ், ${label}க்கு '$what' நினைவுபடுத்துறேன்."
    }

    private fun isNewCommand(text: String, compact: String): Boolean {
        if (AppLauncher.match(text) != null) return true
        return matchTrigger(compact) != null
    }

    private suspend fun savePending(scriptId: String, answers: Map<String, String>) {
        val payload = JSONObject().apply {
            put("answers", JSONObject().apply { answers.forEach { (key, value) -> put(key, value) } })
        }.toString()
        runCatching {
            withContext(Dispatchers.IO) {
                pendingActionDao.clearByKind(KIND_SCRIPT)
                pendingActionDao.insert(
                    PendingActionEntity(
                        kind = KIND_SCRIPT,
                        state = scriptId,
                        payloadJson = payload,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private suspend fun clearPending() {
        runCatching { withContext(Dispatchers.IO) { pendingActionDao.clearByKind(KIND_SCRIPT) } }
    }

    private fun parseAnswers(payloadJson: String): Map<String, String> {
        return runCatching {
            val json = JSONObject(payloadJson).optJSONObject("answers") ?: return emptyMap()
            val result = mutableMapOf<String, String>()
            json.keys().forEach { key -> result[key] = json.optString(key) }
            result
        }.getOrDefault(emptyMap())
    }

    private fun matchTrigger(compact: String): ScriptEntry? {
        return scripts.firstOrNull { script ->
            script.trigger.isNotEmpty() && script.trigger.any { matches(compact, normalize(it)) }
        }
    }

    private fun matches(compact: String, trigger: String): Boolean {
        if (trigger.isEmpty() || compact.isEmpty()) return false
        if (compact == trigger) return true
        if (compact.startsWith("$trigger ") ||
            compact.endsWith(" $trigger") ||
            compact.contains(" $trigger ")
        ) {
            return true
        }
        val hasTamil = trigger.any { it.code > 127 }
        return hasTamil && compact.contains(trigger)
    }

    private fun normalize(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private fun render(template: String, answers: Map<String, String>): String {
        return Regex("\\{(\\w+)\\}").replace(template) { match ->
            val key = match.groupValues[1]
            when (key) {
                "time" -> LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
                "date" -> LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))
                "day" -> LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
                else -> answers[key] ?: match.value
            }
        }
    }

    private fun defaultFallback(): String =
        scripts.firstOrNull { it.category == "fallback" }?.reply ?: FALLBACK

    private fun defaultCancel(): ScriptEntry? =
        scripts.firstOrNull { it.category == "cancel" }

    private fun builtInReply(text: String, compact: String): String {
        val englishGreeting = compact.hasAnyWord(
            "hi",
            "hello",
            "hey",
            "vanakkam",
            "good morning",
            "good afternoon",
            "good evening",
        )
        val tamilGreeting = text.containsAny("ஹாய்", "வணக்கம்", "ஹலோ")

        if (tamilGreeting && !englishGreeting) {
            return "வணக்கம் பாஸ்! நான் மிமி. என்ன உதவி வேணும்?"
        }
        if (englishGreeting) {
            if (compact.hasAnyWord("vanakkam")) {
                return "Vanakkam பாஸ்! நான் மிமி. என்ன உதவி வேணும்?"
            }
            return "Hi பாஸ்! நான் மிமி. எப்படி இருக்கீங்க?"
        }

        val asksWellbeing = compact.hasAnyWord(
            "how are you",
            "how r u",
            "how are you doing",
            "how is it going",
        ) || text.containsAny("எப்படி இருக்க", "எப்படி இருக்கீங்க", "நலமா")
        if (asksWellbeing) {
            return "நான் சூப்பரா இருக்கேன் பாஸ்! நீங்க எப்படி இருக்கீங்க?"
        }

        val saysThanks = compact.hasAnyWord("thanks", "thank you", "thank u") ||
            text.containsAny("நன்றி", "தேங்க்ஸ்")
        if (saysThanks) {
            return "பரவாயில்லை பாஸ்!"
        }

        val saysBye = compact.hasAnyWord("bye", "goodbye", "good bye", "see you", "good night") ||
            text.containsAny("பை பை", "அப்புறம் பேசலாம்")
        if (saysBye) {
            return "சரி பாஸ், அப்புறம் பேசலாம்!"
        }

        val saysOk = compact.hasAnyWord("ok", "okay", "fine", "got it", "sure") ||
            text.containsAny("சரி", "ஓகே")
        if (saysOk) {
            return "சரி பாஸ்."
        }

        return defaultFallback()
    }

    private fun loadScripts(): List<ScriptEntry> {
        return runCatching {
            val raw = appContext.assets.open(SCRIPTS_ASSET).bufferedReader().use { it.readText() }
            val categories = JSONObject(raw).getJSONObject("categories")
            val result = mutableListOf<ScriptEntry>()
            val categoryNames = categories.keys()
            while (categoryNames.hasNext()) {
                val category = categoryNames.next()
                val entries = categories.optJSONArray(category) ?: continue
                for (i in 0 until entries.length()) {
                    val item = entries.optJSONObject(i) ?: continue
                    result += ScriptEntry(
                        id = item.optString("id"),
                        category = category,
                        trigger = item.optJSONArray("trigger")?.let { array ->
                            (0 until array.length()).map { index -> array.optString(index) }
                        } ?: emptyList(),
                        reply = item.optString("reply"),
                        ask = item.optBoolean("ask", false),
                        next = item.optString("next").takeIf { it.isNotBlank() },
                        answerKey = item.optString("answerKey").takeIf { it.isNotBlank() },
                        confirm = item.optJSONArray("confirm")?.let { array ->
                            (0 until array.length()).map { index -> array.optString(index) }
                        } ?: emptyList(),
                        cancel = item.optJSONArray("cancel")?.let { array ->
                            (0 until array.length()).map { index -> array.optString(index) }
                        } ?: emptyList(),
                        confirmScript = item.optString("confirmScript").takeIf { it.isNotBlank() },
                        cancelScript = item.optString("cancelScript").takeIf { it.isNotBlank() },
                    )
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun String.hasAnyWord(vararg words: String): Boolean {
        return words.any { word ->
            Regex("(?:^|\\s)${Regex.escape(word)}(?:\\s|$)").containsMatchIn(this)
        }
    }

    private fun String.containsAny(vararg parts: String): Boolean {
        return parts.any { contains(it) }
    }

    private data class ScriptEntry(
        val id: String,
        val category: String,
        val trigger: List<String>,
        val reply: String,
        val ask: Boolean,
        val next: String?,
        val answerKey: String?,
        val confirm: List<String>,
        val cancel: List<String>,
        val confirmScript: String?,
        val cancelScript: String?,
    )

    companion object {
        const val FALLBACK = "இதுக்கு இப்போ பதில் தெரியல பாஸ், இன்னும் கத்துக்குவேன்."
        private const val SCRIPTS_ASSET = "mimi_scripts_ta.json"
        private const val KIND_SCRIPT = "script"
        private const val ROUTE_TAG = "ROUTE"
        private const val REMINDER_TAG = "Reminder"
        private const val REMINDER_WHEN_ID = "reminder_when"
        private const val REMINDER_CONFIRM_ID = "reminder_confirm"
        private const val REMINDER_ASK_TIME = "எப்போ நினைவுபடுத்தணும் பாஸ்?"
        private const val REPEAT_NONE = "none"
        private val CALL_STRIP_WORDS = setOf(
            "கூப்பிடு", "கூப்பிடுங்க", "கூப்பிடணும்",
            "கால்", "பண்ணு", "பண்ணுங்க", "பண்ணணும்",
            "அழைப்பு", "அழை", "போன்", "தயவுசெய்து",
            "call", "pannu", "pannunga", "pannava", "pannanuma",
            "make", "phone", "a", "please",
        )
        private val CALL_SUFFIXES = listOf("க்கு", "வை", "ஐ", "ை", "உ", "ிடம்", "கிட்ட")
    }
}
