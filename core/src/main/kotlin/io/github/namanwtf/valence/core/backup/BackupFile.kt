package io.github.namanwtf.valence.core.backup

import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.encodeHomeDoc
import io.github.namanwtf.valence.core.loadHomeDoc
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.InputStream
import java.util.UUID

/**
 * The settings a backup carries, as plain values so the format does not depend on the app's own types. A null is a setting
 * the file does not have: restoring keeps the phone's current value for it. [iconPack] is a package name, or "" for none.
 * [iconShape] is the name of a shape ("SYSTEM", "CIRCLE", ...); one this version does not know is ignored.
 */
@Serializable
data class BackupSettings(
    val themeMode: String? = null,
    val appFont: String? = null,
    val accentColor: Int? = null,
    val iconShape: String? = null,
    val themedIcons: Boolean? = null,
    val showLabels: Boolean? = null,
    val dockLabels: Boolean? = null,
    val drawerLabels: Boolean? = null,
    val labelSizePercent: Int? = null,
    val twoLineLabels: Boolean? = null,
    val iconSizePercent: Int? = null,
    val iconPack: String? = null,
    val hiddenApps: List<String>? = null,
    /** Kept for older versions, which know only on (notifications) or off; [swipeDown] wins when known. */
    val swipeDownForNotifications: Boolean? = null,
    /** "NOTIFICATIONS", "QUICK_SETTINGS", "SEARCH" or "NOTHING"; one this version does not know is ignored. */
    val swipeDown: String? = null,
    val searchAtBottom: Boolean? = null,
    val searchBar: Boolean? = null,
    val searchStyle: String? = null,
    val hideStatusBar: Boolean? = null,
    val dockBackground: Boolean? = null,
    val dockOpacity: Int? = null,
    val dockPredictions: Boolean? = null,
    val nowPage: Boolean? = null,
    val suggestions: Boolean? = null,
    val memorySearch: Boolean? = null,
    /** "AZ", "MOST_USED" or "NEWEST"; one this version does not know is ignored. */
    val drawerSort: String? = null,
    /** Fixed drawer columns, or 0 / out of range for "by screen width". */
    val drawerColumns: Int? = null,
    /** The drawer background's opacity, 0..100; 100 is the solid surface. */
    val drawerOpacity: Int? = null,
    val lockLayout: Boolean? = null,
    val wallpaperScroll: Boolean? = null,
    val infiniteScroll: Boolean? = null,
    val addNewApps: Boolean? = null,
    val dotCount: Boolean? = null,
    val dotColor: Boolean? = null,
    val notifPreviews: Boolean? = null,
    val folderColumns: Int? = null,
    val folderOpacity: Int? = null,
    val folderTint: String? = null,
    val folderPreview: String? = null,
    val appNames: Map<String, String>? = null,
    /** App key to `pack/drawable`, the icons chosen for single apps; checked by the app as it is restored. */
    val iconChoices: Map<String, String>? = null,
    /** Gesture keys ("doubleTap", "swipeUp", ...) to actions ([io.github.namanwtf.valence.core.GestureAction.encode]). */
    val gestures: Map<String, String>? = null,
)

/** A backup as read: the home layout (already repaired) and the settings, and the day it was made when the file says. */
data class Backup(val home: HomeDoc, val settings: BackupSettings, val created: String? = null)

/** What reading a backup file gave: the backup, or why nothing can be restored from it. */
sealed interface BackupRead {
    data class Ok(val backup: Backup) : BackupRead

    /** Larger than [BackupFile.MAX_BYTES]: no real backup is, so it is not read at all. */
    data object TooLarge : BackupRead

    /** Not a Valence backup, or one damaged past repair. */
    data object NotABackup : BackupRead

    /** Made by a newer version of Valence, in a format this one does not know. */
    data class NewerVersion(val version: Int) : BackupRead
}

/**
 * Valence's backup file: one JSON object, written and read only when the person asks (there is no automatic or cloud backup).
 *
 * ```
 * {"v": 1, "kind": "valence-backup", "created": "2026-12-12", "home": { ...the home document... }, "settings": { ... }}
 * ```
 *
 * `home` is the home document exactly as Valence saves it ([encodeHomeDoc]) and is read back with [loadHomeDoc], which repairs
 * it. Unknown fields are ignored, at every level, so a file from a later 1.x can still be read. A file whose `v` is above
 * [VERSION] is refused rather than half read.
 */
object BackupFile {
    const val VERSION = 1
    const val KIND = "valence-backup"

    /** The largest file read: a home layout is tens of kilobytes, so anything this large is not a backup. */
    const val MAX_BYTES = 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(home: HomeDoc, settings: BackupSettings, created: String?): String {
        val obj = buildJsonObject {
            put("v", VERSION)
            put("kind", KIND)
            if (created != null) put("created", created)
            put("home", json.parseToJsonElement(encodeHomeDoc(home)))
            put("settings", json.encodeToJsonElement(BackupSettings.serializer(), settings))
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    /**
     * Reads [stream] up to [MAX_BYTES] and decodes it; a longer stream is [BackupRead.TooLarge] and is not read further.
     * Blocking: call it off the main thread.
     */
    fun read(stream: InputStream, newId: () -> String = { UUID.randomUUID().toString() }): BackupRead {
        val bytes = readCapped(stream, MAX_BYTES) ?: return BackupRead.TooLarge
        return decode(bytes, newId)
    }

    fun decode(bytes: ByteArray, newId: () -> String = { UUID.randomUUID().toString() }): BackupRead {
        if (bytes.size > MAX_BYTES) return BackupRead.TooLarge
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("﻿")
        } catch (e: CharacterCodingException) {
            return BackupRead.NotABackup
        }
        val obj = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: IllegalArgumentException) { // SerializationException is one
            null
        } ?: return BackupRead.NotABackup
        val v = (obj["v"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return BackupRead.NotABackup
        if (v > VERSION) return BackupRead.NewerVersion(v)
        if (v < 1) return BackupRead.NotABackup
        val kind = (obj["kind"] as? JsonPrimitive)?.contentOrNull
        if (kind != null && kind != KIND) return BackupRead.NotABackup
        val home = obj["home"] as? JsonObject ?: return BackupRead.NotABackup
        val doc = loadHomeDoc(home.toString(), newId) ?: return BackupRead.NotABackup
        val settings = readSettings(obj["settings"])
        val created = (obj["created"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(40)
        return BackupRead.Ok(Backup(doc, settings, created))
    }

    /** Settings field by field, so one value of the wrong type costs only itself. */
    private fun readSettings(e: JsonElement?): BackupSettings {
        val o = e as? JsonObject ?: return BackupSettings()
        fun <T> field(name: String, read: (JsonElement) -> T?): T? = o[name]?.let { runCatching { read(it) }.getOrNull() }
        fun bool(name: String) = field(name) { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.booleanOrNull }
        fun string(name: String) = field(name) { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        return BackupSettings(
            themeMode = string("themeMode"),
            appFont = string("appFont"),
            accentColor = field("accentColor") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            iconShape = string("iconShape"),
            themedIcons = bool("themedIcons"),
            showLabels = bool("showLabels"),
            dockLabels = bool("dockLabels"),
            drawerLabels = bool("drawerLabels"),
            labelSizePercent = field("labelSizePercent") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            twoLineLabels = bool("twoLineLabels"),
            iconSizePercent = field("iconSizePercent") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            iconPack = string("iconPack"),
            hiddenApps = field("hiddenApps") { el ->
                (el as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            },
            swipeDownForNotifications = bool("swipeDownForNotifications"),
            swipeDown = string("swipeDown"),
            searchAtBottom = bool("searchAtBottom"),
            searchBar = bool("searchBar"),
            searchStyle = string("searchStyle"),
            hideStatusBar = bool("hideStatusBar"),
            dockBackground = bool("dockBackground"),
            dockOpacity = field("dockOpacity") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            dockPredictions = bool("dockPredictions"),
            nowPage = bool("nowPage"),
            suggestions = bool("suggestions"),
            memorySearch = bool("memorySearch"),
            drawerSort = string("drawerSort"),
            drawerColumns = field("drawerColumns") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            drawerOpacity = field("drawerOpacity") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            lockLayout = bool("lockLayout"),
            wallpaperScroll = bool("wallpaperScroll"),
            infiniteScroll = bool("infiniteScroll"),
            addNewApps = bool("addNewApps"),
            dotCount = bool("dotCount"),
            dotColor = bool("dotColor"),
            notifPreviews = bool("notifPreviews"),
            folderColumns = field("folderColumns") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            folderOpacity = field("folderOpacity") { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull },
            folderTint = string("folderTint"),
            folderPreview = string("folderPreview"),
            appNames = field("appNames") { el -> stringMap(el) },
            iconChoices = field("iconChoices") { el -> stringMap(el) },
            gestures = field("gestures") { el -> stringMap(el) },
        )
    }

    // a JSON object of strings; entries of any other type are left out
    private fun stringMap(el: kotlinx.serialization.json.JsonElement): Map<String, String>? =
        (el as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { k to it } }?.toMap()

    /** All of [stream] when it holds at most [cap] bytes, else null (having read only [cap] + 1 bytes). */
    fun readCapped(stream: InputStream, cap: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val want = minOf(buf.size, cap + 1 - total)
            if (want <= 0) return null
            val n = stream.read(buf, 0, want)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
