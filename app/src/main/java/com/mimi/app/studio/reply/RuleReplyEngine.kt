package com.mimi.app.studio.reply

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.mimi.app.studio.actions.AppLauncher
import com.mimi.app.studio.actions.WhatsAppFlow
import com.mimi.app.studio.contacts.Contact
import com.mimi.app.studio.contacts.ContactLookup
import com.mimi.app.studio.contacts.ContactLookupResult
import com.mimi.app.studio.contacts.QuietWindow
import com.mimi.app.studio.data.BehaviorRuleDao
import com.mimi.app.studio.data.LogLevels
import com.mimi.app.studio.data.LogRepository
import com.mimi.app.studio.data.PendingActionDao
import com.mimi.app.studio.data.PendingActionEntity
import com.mimi.app.studio.data.ReminderDao
import com.mimi.app.studio.data.ReminderEntity
import com.mimi.app.studio.flow.ConfirmWords
import com.mimi.app.studio.llm.LlmEngine
import com.mimi.app.studio.reminders.ReminderScheduler
import com.mimi.app.studio.reminders.ReminderTimeParser
import com.mimi.app.studio.service.MimiAccessibilityService
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class RuleReplyEngine(
    context: Context,
    private val pendingActionDao: PendingActionDao,
    private val reminderDao: ReminderDao,
    private val logRepository: LogRepository,
    private val llmEngine: LlmEngine,
    private val behaviorRuleDao: BehaviorRuleDao,
    private val onFlowTimeout: suspend (String) -> Unit = {},
) : ReplyEngine {
    private val appContext = context.applicationContext
    private val scripts: List<ScriptEntry> by lazy { loadScripts() }
    private val byId: Map<String, ScriptEntry> by lazy { scripts.associateBy { it.id } }
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var timeoutJob: Job? = null
    private var timeoutGeneration = 0

    override suspend fun hasPendingFlow(): Boolean {
        return latestPending(KIND_WHATSAPP) != null || latestPending(KIND_SCRIPT) != null
    }

    override suspend fun reply(input: String): String {
        val text = input.trim()
        val compact = normalize(text)
        if (text.isEmpty()) return defaultFallback()

        // Any new user input cancels the running timeout timer. Waiting states reschedule it.
        cancelTimer()

        val whatsAppPending = latestPending(KIND_WHATSAPP)
        if (whatsAppPending != null) {
            val continued = continueWhatsApp(whatsAppPending, text, compact)
            if (continued != null) return continued
        }

        val pending = latestPending(KIND_SCRIPT)
        if (pending != null) {
            val continued = continueScript(pending, text, compact)
            if (continued != null) return continued
        }

        val whatsAppStart = whatsAppStart(text, compact)
        if (whatsAppStart != null) {
            val name = whatsAppStart.second
            if (whatsAppStart.first == "named") {
                logRoute("input=\"$compact\" intent=whatsapp_chat recipient=\"${name.orEmpty()}\"")
                clearPending(KIND_WHATSAPP)
                return startWhatsAppFlow(name, mutableMapOf(), openChatNow = true)
            }
            clearPending(KIND_WHATSAPP)
            logFlow("state=AWAIT_RECIPIENT from=\"$compact\"")
            return startWhatsAppFlow(null, mutableMapOf())
        }

        val youtubeQuery = AppLauncher.matchYouTubeSearch(text)
        if (youtubeQuery != null) {
            logRoute("input=\"$compact\" intent=youtube_search query=\"$youtubeQuery\"")
            val opened = AppLauncher.openYouTubeSearch(appContext, youtubeQuery)
            logRoute("LAUNCH ${if (opened) "OK" else "FAIL"} intent=youtube_search query=\"$youtubeQuery\"")
            return "சரி பாஸ், '$youtubeQuery' YouTube-ல தேடுறேன்."
        }

        val appTarget = AppLauncher.match(appContext, text)
        if (appTarget != null) {
            logRoute("input=\"$compact\" intent=app:${appTarget.key} package=${appTarget.packages.firstOrNull().orEmpty()}")
            val result = AppLauncher.open(appContext, appTarget)
            val outcome = if (result.success) "OK" else "FAIL"
            logRoute("LAUNCH $outcome intent=${appTarget.key} package=${result.packageName}")
            return result.message
        }

        val matched = matchTrigger(compact)
        if (matched != null) {
            logRoute("input=\"$compact\" intent=script:${matched.id} package=-")
            if (matched.category == "call_prompt") {
                val name = extractCallName(text)
                if (name != null) return beginCall(name)
            }
            return startScript(matched)
        }

        val builtIn = builtInReply(text, compact)
        if (builtIn != defaultFallback()) {
            logRoute("input=\"$compact\" intent=builtin package=-")
            return builtIn
        }
        val modelAnswer = runCatching { llmEngine.answer(text) }.getOrNull()?.trim()
        if (!modelAnswer.isNullOrBlank()) {
            logRoute("input=\"$compact\" intent=model package=-")
            return modelAnswer
        }
        logRoute("input=\"$compact\" intent=fallback package=-")
        return defaultFallback()
    }

    // ---------------------------------------------------------------- logging

    private suspend fun logRoute(message: String) {
        runCatching { logRepository.log(LogLevels.INFO, ROUTE_TAG, message) }
    }

    private suspend fun logFlow(message: String) {
        runCatching { logRepository.log(LogLevels.INFO, FLOW_TAG, message) }
    }

    // ---------------------------------------------------------------- timer

    private fun cancelTimer() {
        timeoutGeneration++
        timeoutJob?.cancel()
        timeoutJob = null
    }

    private fun scheduleTimeout(kind: String, message: String) {
        timeoutJob?.cancel()
        val generation = ++timeoutGeneration
        timeoutJob = engineScope.launch {
            delay(CONFIRM_TIMEOUT_MS)
            if (generation != timeoutGeneration) return@launch
            val pending = latestPending(kind) ?: return@launch
            runCatching {
                withContext(Dispatchers.IO) { pendingActionDao.clearByKind(kind) }
            }
            val answers = parseAnswers(pending.payloadJson)
            val detail = when (pending.kind) {
                KIND_WHATSAPP ->
                    "kind=whatsapp state=${pending.state} " +
                        "contact_id=${answers["contact_id"].orEmpty()} " +
                        "recipient=\"${answers["name"].orEmpty()}\""
                else -> {
                    val flowKind = if (pending.state == CALL_CONFIRM_ID) "call" else "reminder"
                    "kind=$flowKind state=${pending.state} " +
                        "contact_id=${answers["contact_id"].orEmpty()} " +
                        "recipient=\"${answers["name"] ?: answers["what"].orEmpty()}\""
                }
            }
            logFlow("state=CANCELLED reason=timeout $detail")
            runCatching { onFlowTimeout(message) }
        }
    }

    // ---------------------------------------------------------------- scripts

    private suspend fun startScript(script: ScriptEntry): String {
        val answers = emptyMap<String, String>()
        if (script.ask) {
            savePending(KIND_SCRIPT, script.id, answers)
        } else {
            clearPending(KIND_SCRIPT)
        }
        return render(script.reply, answers)
    }

    private suspend fun continueScript(
        pending: PendingActionEntity,
        text: String,
        compact: String,
    ): String? {
        val answers = parseAnswers(pending.payloadJson).toMutableMap()

        when (pending.state) {
            CALL_CONFIRM_ID -> return handleCallConfirm(answers, text, compact)
            CALL_PICK_ID -> return handleCallPick(answers, text, compact)
            REMINDER_CONFIRM_ID -> return handleReminderConfirm(answers, text, compact)
            REMINDER_WHEN_ID -> return handleReminderWhen(answers, text, compact)
        }

        val script = byId[pending.state] ?: run {
            clearPending(KIND_SCRIPT)
            return null
        }

        if (script.confirm.isNotEmpty() || script.cancel.isNotEmpty()) {
            val answer = ConfirmWords.classify(appContext, compact)
            if (answer == ConfirmWords.Answer.NO || script.cancel.any { matches(compact, normalize(it)) }) {
                clearPending(KIND_SCRIPT)
                logFlow("state=CANCELLED kind=script script=${script.id} reason=user")
                val target = script.cancelScript?.let { byId[it] } ?: defaultCancel()
                return render(target?.reply ?: CANCEL_MSG, answers)
            }
            if (answer == ConfirmWords.Answer.YES || script.confirm.any { matches(compact, normalize(it)) }) {
                clearPending(KIND_SCRIPT)
                logFlow("state=CONFIRMED kind=script script=${script.id}")
                val target = script.confirmScript?.let { byId[it] }
                return render(target?.reply ?: script.reply, answers)
            }
            if (isNewCommand(text, compact)) {
                clearPending(KIND_SCRIPT)
                logFlow("state=CANCELLED kind=script script=${script.id} reason=new_command")
                return null
            }
            scheduleTimeout(KIND_SCRIPT, TIMEOUT_MSG)
            logFlow("state=${pending.state} reason=retry kind=script")
            return "ஆமா அல்லது வேண்டாம்-னு சொல்லுங்க பாஸ்."
        }

        if (!script.ask) {
            clearPending(KIND_SCRIPT)
            return null
        }

        if (isNewCommand(text, compact)) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=script script=${script.id} reason=new_command")
            return null
        }

        answers[script.answerKey ?: "answer"] = text
        val next = script.next?.let { byId[it] }
        if (next == null) {
            clearPending(KIND_SCRIPT)
            return render(script.reply, answers)
        }
        if (next.id == CALL_CONFIRM_ID) {
            clearPending(KIND_SCRIPT)
            return beginCall(text.trim())
        }
        if (next.ask) {
            savePending(KIND_SCRIPT, next.id, answers)
        } else {
            clearPending(KIND_SCRIPT)
        }
        return render(next.reply, answers)
    }

    // ---------------------------------------------------------------- reminders

    private suspend fun handleReminderWhen(
        answers: MutableMap<String, String>,
        whenText: String,
        compact: String,
    ): String? {
        if (isNewCommand(whenText, compact)) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=reminder reason=new_command")
            return null
        }
        val what = answers["what"].orEmpty().trim().ifEmpty { "நினைவூட்டல்" }
        val triggerAt = ReminderTimeParser.parse(whenText)
        if (triggerAt == null) {
            savePending(KIND_SCRIPT, REMINDER_WHEN_ID, answers + ("when" to whenText))
            runCatching {
                logRepository.log(LogLevels.WARN, REMINDER_TAG, "No time found in: $whenText")
            }
            return REMINDER_ASK_TIME
        }
        val label = ReminderTimeParser.label(triggerAt)
        val stored = answers.toMutableMap()
        stored["what"] = what
        stored["when"] = label
        stored["when_text"] = whenText
        stored["trigger_at"] = triggerAt.toString()
        savePending(KIND_SCRIPT, REMINDER_CONFIRM_ID, stored)
        logFlow("state=AWAIT_CONFIRM kind=reminder task=\"$what\"")
        return "சரி பாஸ், ${label}க்கு '$what' நினைவூட்டணுமா?"
    }

    private suspend fun handleReminderConfirm(
        answers: MutableMap<String, String>,
        text: String,
        compact: String,
    ): String? {
        val what = answers["what"].orEmpty().trim().ifEmpty { "நினைவூட்டல்" }
        val label = answers["when"].orEmpty()
        val triggerAt = answers["trigger_at"]?.toLongOrNull()
        val answer = ConfirmWords.classify(appContext, compact)
        if (answer == ConfirmWords.Answer.NO) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=reminder task=\"$what\" reason=user")
            return render(defaultCancel()?.reply ?: CANCEL_MSG, answers)
        }
        if (answer == ConfirmWords.Answer.YES) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CONFIRMED kind=reminder task=\"$what\"")
            if (triggerAt == null) return "பாஸ், நேரத்தை மறுபடி சொல்லுங்க."
            return saveReminder(what, triggerAt, label)
        }
        if (isNewCommand(text, compact)) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=reminder task=\"$what\" reason=new_command")
            return null
        }
        scheduleTimeout(KIND_SCRIPT, TIMEOUT_MSG)
        logFlow("state=AWAIT_CONFIRM reason=retry kind=reminder task=\"$what\"")
        return "ஆமா அல்லது வேண்டாம்-னு சொல்லுங்க பாஸ்."
    }

    private suspend fun saveReminder(what: String, triggerAt: Long, label: String): String {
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
        if (id <= 0L) {
            runCatching {
                logRepository.log(LogLevels.ERROR, REMINDER_TAG, "Reminder save failed for '$what'")
            }
            return "பாஸ், நினைவூட்டலை சேமிக்க முடியல."
        }
        val result = ReminderScheduler.schedule(appContext, id, triggerAt, what)
        val display = label.ifBlank { ReminderTimeParser.label(triggerAt) }
        runCatching {
            logRepository.log(
                LogLevels.INFO,
                REMINDER_TAG,
                "Saved id=$id title=\"$what\" at=$display scheduled=${result.scheduled} exact=${result.exact}",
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
        return "சரி பாஸ், ${display}க்கு '$what' நினைவுபடுத்துறேன்."
    }

    private fun isNewCommand(text: String, compact: String): Boolean {
        if (AppLauncher.match(appContext, text) != null) return true
        if (AppLauncher.matchYouTubeSearch(text) != null) return true
        if (whatsAppStart(text, compact) != null) return true
        return matchTrigger(compact) != null
    }

    // ---------------------------------------------------------------- WhatsApp flow

    /**
     * Recognises commands that start the WhatsApp message flow.
     * Returns ("bare", null) for "chat pannu" / "message anuppu" / "whatsapp message", or
     * ("named", name) for "open whatsapp chat <name>". Returns null for other input.
     */
    private fun whatsAppStart(text: String, compact: String): Pair<String, String?>? {
        if (compact in WA_BARE_COMMANDS) return "bare" to null
        val namedPatterns = listOf(
            Regex("^(?:open\\s+|please\\s+)?whatsapp\\s+chat\\s+(.+)$"),
            Regex("^(?:open\\s+|please\\s+)?chat\\s+with\\s+(.+)$"),
            Regex("^(?:open\\s+)?வாட்ஸ்அப்\\s+(.+?)\\s+சாட்$"),
        )
        for (pattern in namedPatterns) {
            val match = pattern.find(compact) ?: continue
            val name = match.groupValues[1].trim()
            if (name.isNotEmpty()) return "named" to name
        }
        return null
    }

    private suspend fun startWhatsAppFlow(
        name: String?,
        answers: MutableMap<String, String>,
        openChatNow: Boolean = false,
    ): String {
        if (name != null) {
            return handleRecipient(name, answers, openChatNow)
        }
        savePending(KIND_WHATSAPP, WA_RECIPIENT, answers)
        logFlow("state=AWAIT_RECIPIENT")
        return WA_ASK_RECIPIENT
    }

    private suspend fun handleRecipient(
        query: String,
        answers: MutableMap<String, String>,
        openChatNow: Boolean = false,
    ): String {
        return when (val result = ContactLookup.lookup(appContext, query)) {
            is ContactLookupResult.Found -> {
                if (openChatNow) {
                    val opened = WhatsAppFlow.openChatOnly(appContext, result.contact.phone)
                    logFlow("state=AWAIT_MESSAGE chat_opened=$opened contact_id=${result.contact.id}")
                }
                askWhatsAppMessage(result.contact, answers)
            }
            is ContactLookupResult.Many -> {
                answers["candidates"] = encodeCandidates(result.matches)
                answers.remove("name")
                answers.remove("phone")
                answers.remove("contact_id")
                savePending(KIND_WHATSAPP, WA_RECIPIENT, answers)
                logFlow("state=AWAIT_RECIPIENT reason=multiple count=${result.matches.size}")
                "${numberedList(result.matches)}. எந்த நம்பர் பாஸ்?"
            }
            ContactLookupResult.None -> {
                answers.remove("candidates")
                savePending(KIND_WHATSAPP, WA_RECIPIENT, answers)
                logFlow("state=AWAIT_RECIPIENT reason=no_match")
                "அந்த பேர்ல Contacts-ல யாரும் கிடைக்கல பாஸ். இன்னொரு பேர் சொல்லுங்க."
            }
            ContactLookupResult.NoPermission -> {
                savePending(KIND_WHATSAPP, WA_RECIPIENT, answers)
                logFlow("state=AWAIT_RECIPIENT reason=no_contacts_permission")
                "Contacts permission இல்லாம யாருக்கு அனுப்பணும்னு தெரியல பாஸ். Permission Hub-ல Contacts-ஐ allow பண்ணுங்க."
            }
        }
    }

    private suspend fun askWhatsAppMessage(
        contact: Contact,
        answers: MutableMap<String, String>,
    ): String {
        answers["name"] = contact.name
        answers["phone"] = contact.phone
        answers["contact_id"] = contact.id.toString()
        answers.remove("candidates")
        savePending(KIND_WHATSAPP, WA_MESSAGE, answers)
        logFlow("state=AWAIT_MESSAGE contact_id=${contact.id} recipient=\"${contact.name}\"")
        return WA_ASK_MESSAGE
    }

    private suspend fun continueWhatsApp(
        pending: PendingActionEntity,
        text: String,
        compact: String,
    ): String? {
        if (whatsAppStart(text, compact) != null) {
            clearPending(KIND_WHATSAPP)
            logFlow("state=CANCELLED reason=new_command")
            return null
        }
        val answers = parseAnswers(pending.payloadJson).toMutableMap()
        val state = pending.state

        if (state == WA_DONE || state == WA_CANCELLED) {
            clearPending(KIND_WHATSAPP)
            return null
        }

        when (state) {
            WA_RECIPIENT -> {
                val candidates = decodeCandidates(answers["candidates"])
                if (candidates.isNotEmpty()) {
                    val picked = ContactLookup.pick(text, candidates)
                    if (picked != null) {
                        logFlow("state=AWAIT_RECIPIENT picked contact_id=${picked.id}")
                        return askWhatsAppMessage(picked, answers)
                    }
                    if (isNewCommand(text, compact)) {
                        clearPending(KIND_WHATSAPP)
                        logFlow("state=CANCELLED reason=new_command")
                        return null
                    }
                    val number = compact.toIntOrNull()
                    if (number != null) {
                        scheduleTimeout(KIND_WHATSAPP, WA_TIMEOUT_MSG)
                        return "${numberedList(candidates)}. எந்த நம்பர் பாஸ்?"
                    }
                    return handleRecipient(text.trim(), answers)
                }
                if (isNewCommand(text, compact)) {
                    clearPending(KIND_WHATSAPP)
                    logFlow("state=CANCELLED reason=new_command")
                    return null
                }
                return handleRecipient(text.trim(), answers)
            }

            WA_MESSAGE -> {
                val answer = ConfirmWords.classify(appContext, compact)
                if (answer == ConfirmWords.Answer.NO) {
                    clearPending(KIND_WHATSAPP)
                    logFlow("state=CANCELLED reason=user")
                    return WA_CANCELLED_MSG
                }
                if (isNewCommand(text, compact)) {
                    clearPending(KIND_WHATSAPP)
                    logFlow("state=CANCELLED reason=new_command")
                    return null
                }
                val name = answers["name"].orEmpty()
                val message = text.trim()
                answers["message"] = message
                savePending(KIND_WHATSAPP, WA_CONFIRM, answers, WA_TIMEOUT_MSG)
                logFlow(
                    "state=AWAIT_CONFIRM contact_id=${answers["contact_id"].orEmpty()} " +
                        "recipient=\"$name\" message=\"$message\"",
                )
                return "$name-க்கு '$message' சென்ட் பண்ணவா?"
            }

            WA_CONFIRM -> {
                val name = answers["name"].orEmpty()
                val phone = answers["phone"].orEmpty()
                val contactId = answers["contact_id"].orEmpty()
                val message = answers["message"].orEmpty()
                val answer = ConfirmWords.classify(appContext, compact)
                if (answer == ConfirmWords.Answer.NO) {
                    clearPending(KIND_WHATSAPP)
                    logFlow("state=CANCELLED reason=user contact_id=$contactId recipient=\"$name\"")
                    return WA_CANCELLED_MSG
                }
                if (answer == ConfirmWords.Answer.YES) {
                    clearPending(KIND_WHATSAPP)
                    logFlow("state=CONFIRMED contact_id=$contactId recipient=\"$name\"")
                    return sendWhatsApp(phone, message, name, contactId)
                }
                if (isNewCommand(text, compact)) {
                    clearPending(KIND_WHATSAPP)
                    logFlow("state=CANCELLED reason=new_command contact_id=$contactId recipient=\"$name\"")
                    return null
                }
                scheduleTimeout(KIND_WHATSAPP, WA_TIMEOUT_MSG)
                logFlow("state=AWAIT_CONFIRM reason=retry contact_id=$contactId recipient=\"$name\"")
                return "சென்ட் பண்ணவா பாஸ்? ஆமா அல்லது வேண்டாம்னு சொல்லுங்க."
            }

            else -> {
                clearPending(KIND_WHATSAPP)
                return null
            }
        }
    }

    private suspend fun sendWhatsApp(
        phone: String,
        message: String,
        name: String,
        contactId: String,
    ): String {
        val accessibilityOn = MimiAccessibilityService.isConnected
        val ok = withTimeoutOrNull(SEND_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                WhatsAppFlow.send(appContext, phone, message, accessibilityOn) { sent ->
                    if (continuation.isActive) continuation.resume(sent)
                }
            }
        } ?: false
        if (!accessibilityOn) {
            logFlow("state=DONE kind=whatsapp contact_id=$contactId result=opened ok=$ok")
            return if (ok) {
                "WhatsApp-ல Send பட்டனை தட்டுங்க பாஸ்."
            } else {
                "பாஸ், $name-க்கு WhatsApp திறக்க முடியல."
            }
        }
        logFlow("state=DONE kind=whatsapp contact_id=$contactId result=sent ok=$ok")
        return if (ok) {
            "சரி பாஸ், $name-க்கு மெசேஜ் அனுப்பிட்டேன்."
        } else {
            "பாஸ், $name-க்கு மெசேஜ் அனுப்ப முடியல. WhatsApp-ஐ திறந்து Send பட்டனை தட்டுங்க."
        }
    }

    private fun encodeCandidates(list: List<Contact>): String {
        val array = JSONArray()
        list.forEach { contact ->
            array.put(
                JSONObject().apply {
                    put("id", contact.id)
                    put("name", contact.name)
                    put("phone", contact.phone)
                    put("nicknames", JSONArray(contact.nicknames))
                },
            )
        }
        return array.toString()
    }

    private fun decodeCandidates(raw: String?): List<Contact> = runCatching {
        val array = JSONArray(raw ?: return emptyList())
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val nicknames = item.optJSONArray("nicknames")
            Contact(
                id = item.optLong("id"),
                name = item.optString("name"),
                phone = item.optString("phone"),
                nicknames = if (nicknames != null) {
                    (0 until nicknames.length()).map { nicknames.optString(it) }
                } else {
                    emptyList()
                },
            )
        }
    }.getOrDefault(emptyList())

    private fun numberedList(list: List<Contact>): String =
        list.mapIndexed { index, contact -> "${index + 1}. ${ContactLookup.describe(contact)}" }
            .joinToString(", ")

    // ---------------------------------------------------------------- Call flow

    private suspend fun beginCall(name: String): String {
        val ringer = runCatching {
            (appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager).ringerMode
        }.getOrDefault(AudioManager.RINGER_MODE_NORMAL)
        if (ringer == AudioManager.RINGER_MODE_SILENT) {
            logFlow("call refused reason=silent recipient=\"$name\"")
            return CALL_SILENT
        }
        val rules = runCatching {
            withContext(Dispatchers.IO) { behaviorRuleDao.enabled() }
        }.getOrDefault(emptyList())
        if (QuietWindow.isQuiet(rules)) {
            logFlow("call refused reason=quiet_window recipient=\"$name\"")
            return CALL_QUIET
        }
        return when (val result = ContactLookup.lookup(appContext, name)) {
            is ContactLookupResult.Found -> askCallConfirm(result.contact)
            is ContactLookupResult.Many -> {
                val answers = mapOf(
                    "candidates" to encodeCandidates(result.matches),
                    "query" to name,
                )
                savePending(KIND_SCRIPT, CALL_PICK_ID, answers)
                logFlow("state=AWAIT_RECIPIENT kind=call reason=multiple count=${result.matches.size}")
                "${numberedList(result.matches)}. எந்த நம்பர் பாஸ்?"
            }
            ContactLookupResult.None -> {
                savePending(KIND_SCRIPT, "call_prompt", emptyMap())
                logFlow("state=AWAIT_RECIPIENT kind=call reason=no_match recipient=\"$name\"")
                "Contacts-ல $name கிடைக்கல பாஸ். யாருக்கு கால் பண்ணணும்?"
            }
            ContactLookupResult.NoPermission -> {
                clearPending(KIND_SCRIPT)
                logFlow("call refused reason=no_contacts_permission recipient=\"$name\"")
                "Contacts permission இல்லாம யாருக்கு கால் பண்ணணும்னு தெரியல பாஸ். Permission Hub-ல Contacts-ஐ allow பண்ணுங்க."
            }
        }
    }

    private suspend fun askCallConfirm(contact: Contact): String {
        val answers = mapOf(
            "name" to contact.name,
            "phone" to contact.phone,
            "contact_id" to contact.id.toString(),
        )
        savePending(KIND_SCRIPT, CALL_CONFIRM_ID, answers)
        logFlow("state=AWAIT_CONFIRM kind=call contact_id=${contact.id} recipient=\"${contact.name}\"")
        return "${ContactLookup.describe(contact)} க்கு கால் பண்ணவா பாஸ்?"
    }

    private suspend fun handleCallPick(
        answers: MutableMap<String, String>,
        text: String,
        compact: String,
    ): String? {
        val candidates = decodeCandidates(answers["candidates"])
        val picked = ContactLookup.pick(text, candidates)
        if (picked != null) {
            logFlow("state=AWAIT_RECIPIENT picked contact_id=${picked.id}")
            return askCallConfirm(picked)
        }
        if (isNewCommand(text, compact)) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=call reason=new_command")
            return null
        }
        if (compact.toIntOrNull() != null) {
            scheduleTimeout(KIND_SCRIPT, TIMEOUT_MSG)
            return "${numberedList(candidates)}. எந்த நம்பர் பாஸ்?"
        }
        return beginCall(text.trim())
    }

    private suspend fun handleCallConfirm(
        answers: MutableMap<String, String>,
        text: String,
        compact: String,
    ): String? {
        val name = answers["name"].orEmpty()
        val phone = answers["phone"].orEmpty()
        val contactId = answers["contact_id"].orEmpty()
        val answer = ConfirmWords.classify(appContext, compact)
        if (answer == ConfirmWords.Answer.NO) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=call contact_id=$contactId recipient=\"$name\" reason=user")
            return render(defaultCancel()?.reply ?: CANCEL_MSG, answers)
        }
        if (answer == ConfirmWords.Answer.YES) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CONFIRMED kind=call contact_id=$contactId recipient=\"$name\"")
            return placeCall(name, phone, contactId)
        }
        if (isNewCommand(text, compact)) {
            clearPending(KIND_SCRIPT)
            logFlow("state=CANCELLED kind=call contact_id=$contactId recipient=\"$name\" reason=new_command")
            return null
        }
        scheduleTimeout(KIND_SCRIPT, TIMEOUT_MSG)
        logFlow("state=AWAIT_CONFIRM reason=retry kind=call contact_id=$contactId recipient=\"$name\"")
        return "ஆமா அல்லது வேண்டாம்-னு சொல்லுங்க பாஸ்."
    }

    private suspend fun placeCall(name: String, phone: String, contactId: String): String {
        var number = phone
        var label = name
        var id = contactId
        if (number.isBlank()) {
            when (val result = ContactLookup.lookup(appContext, name)) {
                is ContactLookupResult.Found -> {
                    number = result.contact.phone
                    label = result.contact.name
                    id = result.contact.id.toString()
                }
                else -> {
                    logFlow("state=CANCELLED kind=call contact_id=$contactId reason=no_number")
                    return "Contacts-ல $name-ஐ கண்டுபிடிக்க முடியல பாஸ்."
                }
            }
        }
        val hasCallPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPermission) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.fromParts("tel", number, null)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { appContext.startActivity(intent) }.isSuccess
        val mode = if (hasCallPermission) "ACTION_CALL" else "ACTION_DIAL"
        val result = if (opened) "placed" else "failed"
        logFlow("state=DONE kind=call contact_id=$id mode=$mode result=$result")
        return when {
            !opened -> "பாஸ், கால் திறக்க முடியல."
            hasCallPermission -> "சரி பாஸ், $label-க்கு கால் பண்றேன்."
            else -> "CALL_PHONE permission இல்ல பாஸ். டயலர் திறக்கிறேன், Call button-ஐ நீங்க அழுத்துங்க."
        }
    }

    private fun extractCallName(input: String): String? {
        val compact = normalize(input)
        if (compact.isEmpty()) return null
        val words = compact.split(" ")
            .filter { it.isNotBlank() && it !in CALL_STRIP_WORDS && it !in CALL_SUFFIXES }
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

    // ---------------------------------------------------------------- pending storage

    private suspend fun latestPending(kind: String): PendingActionEntity? =
        runCatching { withContext(Dispatchers.IO) { pendingActionDao.latestByKind(kind) } }.getOrNull()

    private suspend fun savePending(
        kind: String,
        state: String,
        answers: Map<String, String>,
        timeoutMessage: String? = null,
    ) {
        val payload = JSONObject().apply {
            put("answers", JSONObject().apply { answers.forEach { (key, value) -> put(key, value) } })
        }.toString()
        runCatching {
            withContext(Dispatchers.IO) {
                pendingActionDao.clearByKind(kind)
                pendingActionDao.insert(
                    PendingActionEntity(
                        kind = kind,
                        state = state,
                        payloadJson = payload,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        val waiting = state != WA_DONE && state != WA_CANCELLED
        if (waiting) {
            val message = timeoutMessage ?: if (kind == KIND_WHATSAPP) WA_TIMEOUT_MSG else TIMEOUT_MSG
            scheduleTimeout(kind, message)
        } else {
            cancelTimer()
        }
    }

    private suspend fun clearPending(kind: String) {
        cancelTimer()
        runCatching { withContext(Dispatchers.IO) { pendingActionDao.clearByKind(kind) } }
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

    private fun defaultFallback(): String {
        if (llmEngine.isLoaded) {
            return scripts.firstOrNull { it.category == "fallback" }?.reply
                ?: scripts.firstOrNull { it.id == "fallback" }?.reply
                ?: FALLBACK
        }
        return AI_NOT_LOADED_MSG
    }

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
        const val AI_NOT_LOADED_MSG =
            "AI மாடல் இன்னும் ஏத்தல பாஸ். Settings → Preset models-ல download பண்ணுங்க."
        private const val SCRIPTS_ASSET = "mimi_scripts_ta.json"
        private const val KIND_SCRIPT = "script"
        private const val KIND_WHATSAPP = "whatsapp"
        private const val ROUTE_TAG = "ROUTE"
        private const val FLOW_TAG = "FLOW"
        private const val REMINDER_TAG = "Reminder"
        private const val REMINDER_WHEN_ID = "reminder_when"
        private const val REMINDER_CONFIRM_ID = "reminder_confirm"
        private const val CALL_CONFIRM_ID = "call_confirm"
        private const val CALL_PICK_ID = "call_pick"
        private const val REMINDER_ASK_TIME = "எப்போ நினைவுபடுத்தணும் பாஸ்?"
        private const val REPEAT_NONE = "none"

        private const val WA_RECIPIENT = "AWAIT_RECIPIENT"
        private const val WA_MESSAGE = "AWAIT_MESSAGE"
        private const val WA_CONFIRM = "AWAIT_CONFIRM"
        private const val WA_DONE = "DONE"
        private const val WA_CANCELLED = "CANCELLED"

        private const val WA_ASK_RECIPIENT = "யாருக்கு மெசேஜ் பண்ணணும் பாஸ்?"
        private const val WA_ASK_MESSAGE = "என்ன மெசேஜ் பாஸ்?"
        private const val WA_CANCELLED_MSG = "சரி பாஸ், மெசேஜ் அனுப்பல. கேன்சல் பண்ணிட்டேன்."
        private const val WA_TIMEOUT_MSG = "நேரம் ஆயிடுச்சு பாஸ், மெசேஜ் கேன்சல்."
        private const val TIMEOUT_MSG = "நேரம் ஆயிடுச்சு பாஸ், கேன்சல் பண்ணிட்டேன்."
        private const val CANCEL_MSG = "சரி பாஸ், விட்டுடுறேன்."

        private const val CALL_SILENT =
            "இப்போ சைலண்ட் மோட்ல இருக்கு பாஸ். Ringtone on பண்ணிட்டு மறுபடி சொல்லுங்க."
        private const val CALL_QUIET =
            "இப்போ quiet time பாஸ். அதனால கால் பண்ண முடியாது."

        private const val CONFIRM_TIMEOUT_MS = 120_000L
        private const val SEND_TIMEOUT_MS = 30_000L

        private val WA_BARE_COMMANDS = setOf(
            "chat",
            "chat pannu",
            "chat panu",
            "whatsapp chat",
            "whatsapp message",
            "whatsapp message pannu",
            "message",
            "message pannu",
            "message panu",
            "message anuppu",
            "message anupu",
            "wa message",
            "சாட்",
            "மெசேஜ்",
            "மெசேஜ் பண்ணு",
            "மெசேஜ் அனுப்பு",
            "சாட்டை",
        )

        private val CALL_STRIP_WORDS = setOf(
            "கூப்பிடு", "கூப்பிடுங்க", "கூப்பிடணும்",
            "கால்", "பண்ணு", "பண்ணுங்க", "பண்ணணும்",
            "அழைப்பு", "அழை", "போன்", "தயவுசெய்து",
            "call", "pannu", "pannunga", "pannava", "pannanuma",
            "make", "phone", "a", "please",
            "க்கு", "வை", "ஐ", "உ", "ிடம்", "கிட்ட",
        )
        private val CALL_SUFFIXES = listOf("க்கு", "வை", "ஐ", "ை", "உ", "ிடம்", "கிட்ட")
    }
}
