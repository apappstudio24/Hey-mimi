package com.mimi.app.studio.reply

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class RuleReplyEngine : ReplyEngine {
    override suspend fun reply(input: String): String {
        val text = input.trim()
        if (text.isEmpty()) return FALLBACK

        val compact = text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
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

        val asksTime = compact.hasAnyWord("time") ||
            text.containsAny("நேரம்", "மணி")
        if (asksTime) {
            val now = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
            return "இப்போ நேரம் $now பாஸ்."
        }

        val asksDate = compact.hasAnyWord("date", "today") ||
            text.containsAny("தேதி", "இன்று", "இன்னைக்கு")
        if (asksDate) {
            val today = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))
            return "இன்று தேதி $today பாஸ்."
        }

        val asksIdentity = compact.hasAnyWord(
            "who are you",
            "who r u",
            "what is your name",
            "your name",
        ) || text.containsAny("நீ யார்", "உன்னை யார்", "உன் பெயர்", "உங்க பெயர்")
        if (asksIdentity) {
            return "நான் மிமி, உங்க offline AI assistant பாஸ்."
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

        return FALLBACK
    }

    private fun String.hasAnyWord(vararg words: String): Boolean {
        return words.any { word ->
            Regex("(?:^|\\s)${Regex.escape(word)}(?:\\s|$)").containsMatchIn(this)
        }
    }

    private fun String.containsAny(vararg parts: String): Boolean {
        return parts.any { contains(it) }
    }

    companion object {
        const val FALLBACK = "இதுக்கு இப்போ பதில் தெரியல பாஸ், Stage 2-ல கத்துக்குவேன்."
    }
}
