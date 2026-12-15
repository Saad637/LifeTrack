package com.lifetrack.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Everything Android needs to allow for reminders to ring on time when the app is closed, with a
 * "Fix" screen for each. Phones from Xiaomi, Oppo, Vivo, Realme, Infinix, Tecno, Huawei, Samsung etc.
 * also have their own battery savers that kill closed apps, so we point the user to those as well.
 */
object ReminderHealth {

    enum class Kind { NOTIFICATIONS, CHANNELS, EXACT_ALARMS, FULL_SCREEN, BATTERY, AUTOSTART }

    data class Check(val kind: Kind, val ok: Boolean, val title: String, val detail: String, val required: Boolean = true)

    fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Names of LifeTrack's reminder categories that the user turned off in the phone's notification settings. */
    fun blockedChannels(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        val nm = context.getSystemService(NotificationManager::class.java)
        return listOf(NotificationHelper.CHANNEL_HABITS, NotificationHelper.CHANNEL_TASKS, NotificationHelper.CHANNEL_ALARM_RING, NotificationHelper.CHANNEL_DAILY)
            .mapNotNull { nm.getNotificationChannel(it) }
            .filter { it.importance == NotificationManager.IMPORTANCE_NONE }
            .map { it.name.toString() }
    }

    fun exactAllowed(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() else true

    fun fullScreenAllowed(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 34) context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() else true

    fun batteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** Manufacturers known for killing background apps unless "Autostart" / "No restrictions" is allowed. */
    fun aggressiveOem(): Boolean = Build.MANUFACTURER.lowercase() in setOf(
        "xiaomi", "redmi", "poco", "oppo", "realme", "oneplus", "vivo", "iqoo", "huawei", "honor",
        "infinix", "tecno", "itel", "transsion", "samsung", "meizu", "asus", "lenovo", "nokia", "motorola"
    )

    fun checks(context: Context): List<Check> = buildList {
        val notif = notificationsAllowed(context)
        add(Check(Kind.NOTIFICATIONS, notif, "Notifications", if (notif) "Allowed." else "Turned off for LifeTrack, so no reminder or alarm can appear. Tap Fix and switch notifications on."))
        val blocked = if (notif) blockedChannels(context) else emptyList()
        if (blocked.isNotEmpty())
            add(Check(Kind.CHANNELS, false, "Reminder categories", "These are switched off in the phone's notification settings: ${blocked.joinToString(", ")}. Tap Fix and switch them on."))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            add(Check(Kind.EXACT_ALARMS, exactAllowed(context), "Alarms & reminders", "Lets reminders ring at the exact minute instead of being delayed."))
        if (Build.VERSION.SDK_INT >= 34)
            add(Check(Kind.FULL_SCREEN, fullScreenAllowed(context), "Full-screen alarms", "Lets alarm-style reminders open over the lock screen like the Clock app."))
        add(Check(Kind.BATTERY, batteryUnrestricted(context), "Battery: unrestricted", "Stops Android from putting LifeTrack to sleep, so reminders fire when the app is closed."))
        if (aggressiveOem())
            add(Check(Kind.AUTOSTART, true, "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} battery saver",
                "Your phone stops closed apps unless you allow them. Tap Open, turn on Autostart (or “Allow background activity” / “No restrictions”) for LifeTrack, then open Recent apps and lock LifeTrack (padlock) so cleaning doesn't close it.", required = false))
    }

    /** True when something required is missing. */
    fun hasProblem(context: Context): Boolean = checks(context).any { it.required && !it.ok }

    @SuppressLint("BatteryLife")
    fun fixIntent(context: Context, kind: Kind): Intent {
        val pkg = Uri.parse("package:${context.packageName}")
        val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        return when (kind) {
            Kind.NOTIFICATIONS, Kind.CHANNELS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            Kind.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else appInfo
            Kind.FULL_SCREEN -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg) else appInfo
            Kind.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            Kind.AUTOSTART -> appInfo
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** The phone maker's own "autostart / background" manager, where one is known. Tried in order. */
    private fun oemAutostartIntents(): List<Intent> {
        fun c(pkg: String, cls: String) = Intent().setComponent(android.content.ComponentName(pkg, cls))
        return when (Build.MANUFACTURER.lowercase()) {
            "xiaomi", "redmi", "poco" -> listOf(c("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            "oppo", "realme", "oneplus" -> listOf(
                c("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                c("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                c("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")
            )
            "vivo", "iqoo" -> listOf(
                c("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                c("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
            )
            "huawei", "honor" -> listOf(
                c("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                c("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
            )
            "infinix", "tecno", "itel", "transsion" -> listOf(
                c("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
                c("com.transsion.phonemaster", "com.cyin.himgr.powermanager.views.activity.PowerManagerActivity")
            )
            "samsung" -> listOf(c("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"))
            "asus" -> listOf(c("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"))
            else -> emptyList()
        }.map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    /** Opens the fix screen, falling back to app info if the phone doesn't have that screen. */
    fun openFix(context: Context, kind: Kind) {
        if (kind == Kind.AUTOSTART) {
            for (i in oemAutostartIntents()) if (runCatching { context.startActivity(i) }.isSuccess) return
        }
        try {
            context.startActivity(fixIntent(context, kind))
        } catch (_: Exception) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
