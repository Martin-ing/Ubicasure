package com.example.ubicasure.api

import android.content.Context
import com.example.ubicasure.models.LocalEmergencyContact
import com.example.ubicasure.models.normalizeContactNumber
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class LocalEmergencyContactsStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("ubicasure_emergency_contacts", Context.MODE_PRIVATE)

    fun read(): List<LocalEmergencyContact> {
        val values = JSONArray(preferences.getString("contacts", "[]") ?: "[]")
        val contacts = List(values.length()) { index ->
            val item = values.getJSONObject(index)
            val id = item.getString("id")
            val name = item.getString("name").trim()
            val number = normalizeContactNumber(item.getString("number"))
            require(id.isNotBlank() && name.isNotBlank() && name.length <= 100 && number != null)
            LocalEmergencyContact(id, name, requireNotNull(number))
        }
        require(contacts.map { it.id }.distinct().size == contacts.size)
        return contacts
    }

    fun write(contacts: List<LocalEmergencyContact>) {
        val values = JSONArray()
        contacts.forEach { contact ->
            values.put(JSONObject().apply {
                put("id", contact.id)
                put("name", contact.name)
                put("number", contact.number)
            })
        }
        if (!preferences.edit().putString("contacts", values.toString()).commit()) {
            throw IOException("No se pudieron guardar los contactos.")
        }
    }
}
