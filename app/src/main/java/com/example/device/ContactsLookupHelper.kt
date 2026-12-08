package com.example.device

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ContactMatch(
    val displayName: String,
    val phoneNumber: String
)

sealed interface ContactLookupResult {
    data class Found(val match: ContactMatch) : ContactLookupResult
    data object PermissionRequired : ContactLookupResult
    data class NotFound(val query: String) : ContactLookupResult
}

object ContactsLookupHelper {

    fun lookupPhoneByName(context: Context, nameQuery: String): ContactLookupResult {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            return ContactLookupResult.PermissionRequired
        }

        val cleanQuery = nameQuery.trim()
        if (cleanQuery.isBlank()) {
            return ContactLookupResult.NotFound(nameQuery)
        }

        return try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val selectionArgs = arrayOf("%$cleanQuery%")
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else cleanQuery
                    val phone = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (phone.isNotBlank()) {
                        return ContactLookupResult.Found(ContactMatch(displayName, phone))
                    }
                }
            }
            ContactLookupResult.NotFound(cleanQuery)
        } catch (_: SecurityException) {
            ContactLookupResult.PermissionRequired
        } catch (_: Exception) {
            ContactLookupResult.NotFound(cleanQuery)
        }
    }
}
