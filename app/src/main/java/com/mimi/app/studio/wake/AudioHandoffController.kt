package com.mimi.app.studio.wake

/**
 * Small handoff flag between the wake word service and the voice input screen.
 * The wake service pauses its audio read while Mimi listens, then resumes.
 */
object AudioHandoffController {
    @Volatile
    var paused: Boolean = false
        private set

    @Volatile
    var active: Boolean = false
        private set

    fun pauseForVoice() {
        paused = true
    }

    fun resumeAfterVoice() {
        paused = false
    }

    fun markActive(value: Boolean) {
        active = value
        if (!value) paused = false
    }
}
