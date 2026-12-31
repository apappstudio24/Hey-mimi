package com.mimi.app.studio.permissions

enum class PermissionState {
    GRANTED,
    MISSING,
    NOT_APPLICABLE,
}

data class PermissionStatus(
    val id: PermissionId,
    val name: String,
    val reason: String,
    val state: PermissionState,
)

enum class PermissionId {
    MICROPHONE,
    NOTIFICATIONS,
    CONTACTS,
    PHONE_CALLS,
    LOCATION,
    OVERLAY,
    ACCESSIBILITY,
    NOTIFICATION_ACCESS,
    USAGE_ACCESS,
    EXACT_ALARM,
    BATTERY_OPTIMIZATION,
    ASSISTANT_ROLE,
    AUTOSTART,
}
