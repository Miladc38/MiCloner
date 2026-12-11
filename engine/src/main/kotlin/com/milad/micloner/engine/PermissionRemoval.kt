package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.AndroidManifestBlock

/**
 * v1.4.0 permission remover.
 *
 * What removal does at runtime (research in research/12 §permissions):
 *  - runtime ("dangerous") permission removed from the manifest → `checkSelfPermission` = DENIED and `requestPermissions`
 *    returns DENIED without a dialog. Apps already handle this path (user said "Deny"), so it is the safe case.
 *  - INTERNET removed → sockets fail with EACCES: the clone is offline (most apps show "no connection").
 *  - some *normal* permissions guard APIs that THROW SecurityException when missing (startForeground, WakeLock.acquire,
 *    ConnectivityManager.getActiveNetwork…, Vibrator, biometrics, NFC) → the app may crash. Marked MAY_CRASH.
 * uses-feature: the platform does not check features at install time (only Google Play filters on them), so relaxing them
 * is cosmetic for side-loading, but it keeps the manifest consistent and lets Play-style installers accept the clone.
 */
object PermissionCatalog {
    enum class Group { CAMERA, LOCATION, MICROPHONE, CONTACTS, SMS, PHONE, MEDIA, CALENDAR, SENSORS, NEARBY, NOTIFICATIONS, NETWORK, OVERLAY, ACCOUNTS, BACKGROUND, OTHER }
    enum class Risk { DENIED, OFFLINE, MAY_CRASH, LOW }

    private const val A = "android.permission."
    private val GROUPS: Map<String, Group> = buildMap {
        fun g(group: Group, vararg names: String) = names.forEach { put(if ('.' in it) it else A + it, group) }
        g(Group.CAMERA, "CAMERA")
        g(Group.LOCATION, "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "ACCESS_MEDIA_LOCATION", "ACCESS_LOCATION_EXTRA_COMMANDS")
        g(Group.MICROPHONE, "RECORD_AUDIO", "MODIFY_AUDIO_SETTINGS")
        g(Group.CONTACTS, "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS")
        g(Group.SMS, "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH")
        g(Group.PHONE, "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "READ_CALL_LOG", "WRITE_CALL_LOG",
            "PROCESS_OUTGOING_CALLS", "ADD_VOICEMAIL", "USE_SIP", "MANAGE_OWN_CALLS", "com.android.voicemail.permission.ADD_VOICEMAIL")
        g(Group.MEDIA, "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO",
            "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED", "MANAGE_MEDIA")
        g(Group.CALENDAR, "READ_CALENDAR", "WRITE_CALENDAR")
        g(Group.SENSORS, "BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "ACTIVITY_RECOGNITION", "HIGH_SAMPLING_RATE_SENSORS", "USE_BIOMETRIC", "USE_FINGERPRINT")
        g(Group.NEARBY, "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES",
            "UWB_RANGING", "NFC", "NFC_TRANSACTION_EVENT", "CHANGE_WIFI_MULTICAST_STATE")
        g(Group.NOTIFICATIONS, "POST_NOTIFICATIONS", "ACCESS_NOTIFICATION_POLICY", "VIBRATE", "USE_FULL_SCREEN_INTENT")
        g(Group.NETWORK, "INTERNET", "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_WIFI_STATE", "CHANGE_NETWORK_STATE")
        g(Group.OVERLAY, "SYSTEM_ALERT_WINDOW")
        g(Group.ACCOUNTS, "MANAGE_ACCOUNTS", "AUTHENTICATE_ACCOUNTS", "USE_CREDENTIALS", "READ_SYNC_SETTINGS", "WRITE_SYNC_SETTINGS", "READ_SYNC_STATS")
        g(Group.BACKGROUND, "RECEIVE_BOOT_COMPLETED", "WAKE_LOCK", "FOREGROUND_SERVICE", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "RUN_USER_INITIATED_JOBS", "REQUEST_INSTALL_PACKAGES", "QUERY_ALL_PACKAGES",
            "PACKAGE_USAGE_STATS", "REORDER_TASKS", "KILL_BACKGROUND_PROCESSES", "SET_WALLPAPER", "EXPAND_STATUS_BAR",
            "com.google.android.gms.permission.AD_ID", "com.google.android.c2dm.permission.RECEIVE", "com.android.vending.BILLING",
            "com.android.vending.CHECK_LICENSE")
    }

    /** Runtime ("dangerous") permissions: removing them makes the app see "denied". */
    private val RUNTIME = setOf(
        "CAMERA", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "ACCESS_MEDIA_LOCATION", "RECORD_AUDIO",
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS", "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH",
        "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS",
        "ADD_VOICEMAIL", "USE_SIP", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
        "READ_MEDIA_VISUAL_USER_SELECTED", "READ_CALENDAR", "WRITE_CALENDAR", "BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "ACTIVITY_RECOGNITION",
        "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "UWB_RANGING", "POST_NOTIFICATIONS",
    ).map { A + it }.toSet()

    /** Normal permissions whose APIs throw SecurityException when the permission is missing. */
    private val THROWS = setOf(
        "FOREGROUND_SERVICE", "WAKE_LOCK", "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_WIFI_STATE", "CHANGE_NETWORK_STATE",
        "VIBRATE", "USE_BIOMETRIC", "USE_FINGERPRINT", "NFC", "BLUETOOTH", "BLUETOOTH_ADMIN", "USE_FULL_SCREEN_INTENT",
        "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "MANAGE_OWN_CALLS", "MODIFY_AUDIO_SETTINGS", "SET_WALLPAPER", "KILL_BACKGROUND_PROCESSES",
    ).map { A + it }.toSet()

    fun group(p: String): Group = GROUPS[p] ?: when {
        p.startsWith(A + "FOREGROUND_SERVICE_") -> Group.BACKGROUND
        else -> Group.OTHER
    }

    fun isRuntime(p: String) = p in RUNTIME

    fun risk(p: String): Risk = when {
        p == A + "INTERNET" -> Risk.OFFLINE
        p in RUNTIME -> Risk.DENIED
        p in THROWS || p.startsWith(A + "FOREGROUND_SERVICE_") -> Risk.MAY_CRASH
        else -> Risk.LOW
    }

    /** uses-feature names a permission implies (Play's implicit-feature table, developer.android.com/guide/topics/manifest/uses-feature-element). */
    fun features(p: String): Set<String> = when (p.removePrefix(A)) {
        "CAMERA" -> setOf("android.hardware.camera", "android.hardware.camera.autofocus", "android.hardware.camera.any",
            "android.hardware.camera.front", "android.hardware.camera.flash")
        "ACCESS_FINE_LOCATION" -> setOf("android.hardware.location", "android.hardware.location.gps")
        "ACCESS_COARSE_LOCATION" -> setOf("android.hardware.location", "android.hardware.location.network")
        "ACCESS_BACKGROUND_LOCATION" -> setOf("android.hardware.location")
        "RECORD_AUDIO" -> setOf("android.hardware.microphone")
        "CALL_PHONE", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "ANSWER_PHONE_CALLS", "PROCESS_OUTGOING_CALLS", "READ_CALL_LOG",
        "WRITE_CALL_LOG", "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH" -> setOf("android.hardware.telephony")
        "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE" -> setOf("android.hardware.bluetooth", "android.hardware.bluetooth_le")
        "NFC", "NFC_TRANSACTION_EVENT" -> setOf("android.hardware.nfc")
        "ACCESS_WIFI_STATE", "CHANGE_WIFI_STATE", "CHANGE_WIFI_MULTICAST_STATE", "NEARBY_WIFI_DEVICES" -> setOf("android.hardware.wifi")
        "USE_SIP" -> setOf("android.software.sip", "android.software.sip.voip")
        "BODY_SENSORS", "BODY_SENSORS_BACKGROUND" -> setOf("android.hardware.sensor.heartrate")
        "USE_BIOMETRIC", "USE_FINGERPRINT" -> setOf("android.hardware.fingerprint")
        "UWB_RANGING" -> setOf("android.hardware.uwb")
        else -> emptySet()
    }
}

object PermissionRemoval {
    const val ID_REQUIRED = 0x0101028e

    /** Removes [remove] from uses-permission / uses-permission-sdk-23 and sets required=false on features only they implied. */
    fun apply(manifest: AndroidManifestBlock, remove: Set<String>, report: PatchReport) {
        val root = manifest.manifestElement ?: return
        if (remove.isEmpty()) return
        val all = root.listElements("uses-permission") + root.listElements("uses-permission-sdk-23")
        val victims = all.filter { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString in remove }
        val kept = all.mapNotNull { it.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString }.filter { it !in remove }
        victims.forEach { it.removeSelf(); report.permissionsRemoved++ }
        val stillNeeded = kept.flatMap { PermissionCatalog.features(it) }.toSet()
        val relax = remove.flatMap { PermissionCatalog.features(it) }.toSet() - stillNeeded
        for (f in root.listElements("uses-feature")) {
            val name = f.searchAttributeByResourceId(ManifestPatcher.ID_NAME)?.valueAsString ?: continue
            if (name !in relax) continue
            val req = f.searchAttributeByResourceId(ID_REQUIRED)
            if (req != null && !req.valueAsBoolean) continue
            f.getOrCreateAndroidAttribute("required", ID_REQUIRED).setValueAsBoolean(false)
            report.featuresRelaxed++
        }
    }
}
