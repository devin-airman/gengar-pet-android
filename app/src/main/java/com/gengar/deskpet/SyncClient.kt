package com.gengar.deskpet

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PetSnapshot(
    val name: String = "耿鬼",
    val skin: String = "gengar_3d",
    val level: Int = 1,
    val exp: Int = 0,
    val hunger: Int = 82,
    val mood: Int = 85,
    val energy: Int = 88,
    val equippedAura: String = "none",
    val megaActive: Boolean = false,
    val soundEnabled: Boolean = true,
    val autoReturnSec: Int = 75
)

data class PollResponse(
    val ok: Boolean,
    val location: String,
    val pet: PetSnapshot
)

data class StatDeltas(
    var moodDelta: Int = 0,
    var hungerDelta: Int = 0,
    var energyDelta: Int = 0,
    var expDelta: Int = 0,
    var petDelta: Int = 0,
    var feedDelta: Int = 0,
    var skillDelta: Int = 0
) {
    fun hasChanges(): Boolean =
        moodDelta != 0 || hungerDelta != 0 || energyDelta != 0 ||
            expDelta != 0 || petDelta != 0 || feedDelta != 0 || skillDelta != 0

    fun toJson(device: String): JSONObject = JSONObject().apply {
        put("device", device)
        put("mood_delta", moodDelta)
        put("hunger_delta", hungerDelta)
        put("energy_delta", energyDelta)
        put("exp_delta", expDelta)
        put("pet_delta", petDelta)
        put("feed_delta", feedDelta)
        put("skill_delta", skillDelta)
    }

    fun reset() {
        moodDelta = 0
        hungerDelta = 0
        energyDelta = 0
        expDelta = 0
        petDelta = 0
        feedDelta = 0
        skillDelta = 0
    }
}

object SyncClient {

    private fun getJson(urlStr: String, timeoutMs: Int = 2200): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
            }
            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                JSONObject(text)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun postJson(urlStr: String, payload: JSONObject, timeoutMs: Int = 2500): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                JSONObject(text)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun ping(host: String, port: Int): JSONObject? {
        return getJson("http://$host:$port/api/ping")
    }

    fun poll(host: String, port: Int, deviceName: String): PollResponse? {
        val enc = URLEncoder.encode(deviceName, "UTF-8")
        val json = getJson("http://$host:$port/api/poll?device=$enc") ?: return null
        if (!json.optBoolean("ok", false)) return null
        val p = json.optJSONObject("pet") ?: JSONObject()
        val snap = PetSnapshot(
            name = p.optString("name", "耿鬼"),
            skin = p.optString("skin", "gengar_3d"),
            level = p.optInt("level", 1),
            exp = p.optInt("exp", 0),
            hunger = p.optInt("hunger", 82),
            mood = p.optInt("mood", 85),
            energy = p.optInt("energy", 88),
            equippedAura = p.optString("equipped_aura", "none"),
            megaActive = p.optBoolean("mega_active", false),
            soundEnabled = p.optBoolean("sound_enabled", true),
            autoReturnSec = p.optInt("auto_return_sec", 75)
        )
        return PollResponse(
            ok = true,
            location = json.optString("location", "pc"),
            pet = snap
        )
    }

    fun postArrivedPhone(host: String, port: Int, deviceName: String): Boolean {
        val body = JSONObject().put("device", deviceName)
        return postJson("http://$host:$port/api/arrived_phone", body) != null
    }

    fun postReturnToPc(host: String, port: Int, deviceName: String, deltas: StatDeltas): Boolean {
        return postJson("http://$host:$port/api/return_to_pc", deltas.toJson(deviceName)) != null
    }

    fun postSyncStats(host: String, port: Int, deviceName: String, deltas: StatDeltas): Boolean {
        return postJson("http://$host:$port/api/sync_stats", deltas.toJson(deviceName)) != null
    }

    fun postSummonToPhone(host: String, port: Int, deviceName: String): Boolean {
        val body = JSONObject().put("device", deviceName)
        return postJson("http://$host:$port/api/summon_to_phone", body) != null
    }
}
