package com.example.smsbatchsender.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 宛先リストを端末内の SharedPreferences に JSON で保存する。
 * 外部送信・クラウド保存は一切行わない。
 */
class RecipientStore(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(): MutableList<Recipient> {
        val list = mutableListOf<Recipient>()
        val raw = prefs.getString(KEY_RECIPIENTS, null) ?: return list
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                list.add(
                    Recipient(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                        name = obj.optString("name"),
                        phone = obj.optString("phone"),
                        amount = obj.optString("amount"),
                        memo = obj.optString("memo"),
                        selected = obj.optBoolean("selected", true)
                    )
                )
            }
        } catch (e: Exception) {
            // 壊れた保存データは空のリストとして扱う
        }
        return list
    }

    fun save(list: List<Recipient>) {
        val array = JSONArray()
        for (r in list) {
            val obj = JSONObject()
            obj.put("id", r.id)
            obj.put("name", r.name)
            obj.put("phone", r.phone)
            obj.put("amount", r.amount)
            obj.put("memo", r.memo)
            obj.put("selected", r.selected)
            array.put(obj)
        }
        prefs.edit().putString(KEY_RECIPIENTS, array.toString()).apply()
    }

    fun add(recipient: Recipient) {
        val list = load()
        list.add(recipient)
        save(list)
    }

    fun update(recipient: Recipient) {
        val list = load()
        val index = list.indexOfFirst { it.id == recipient.id }
        if (index >= 0) {
            list[index] = recipient
            save(list)
        }
    }

    fun remove(id: String) {
        val list = load()
        list.removeAll { it.id == id }
        save(list)
    }

    fun find(id: String): Recipient? = load().firstOrNull { it.id == id }

    companion object {
        const val PREF_NAME = "sms_batch_sender"
        private const val KEY_RECIPIENTS = "recipients_json"
    }
}
