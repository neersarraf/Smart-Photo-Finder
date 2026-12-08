package com.example.data.contacts

import android.content.Context
import android.provider.ContactsContract
import com.example.data.permissions.PermissionManager
import com.example.domain.model.DeviceContact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ContactsService(private val context: Context) {

    suspend fun loadDeviceContacts(query: String = ""): List<DeviceContact> = withContext(Dispatchers.IO) {
        if (!PermissionManager.snapshot(context).hasContacts) return@withContext emptyList()
        val results = mutableListOf<DeviceContact>()
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI
        )
        val selection = if (query.isBlank()) {
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} IS NOT NULL"
        } else {
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} LIKE ?"
        }
        val selectionArgs = if (query.isBlank()) null else arrayOf("%${query.trim()}%")
        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                val photoIdx = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.PHOTO_THUMBNAIL_URI)
                while (cursor.moveToNext() && results.size < 300) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    if (name.isNotEmpty()) {
                        results.add(
                            DeviceContact(
                                id = cursor.getString(idIdx),
                                name = name,
                                photoUri = cursor.getString(photoIdx)
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) {
        }
        results
    }
}
