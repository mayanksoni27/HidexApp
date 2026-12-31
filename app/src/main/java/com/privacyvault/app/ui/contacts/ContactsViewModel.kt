package com.privacyvault.app.ui.contacts

import android.net.Uri
import android.provider.ContactsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privacyvault.app.di.AppContainer
import com.privacyvault.app.domain.PrivateContact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ContactsViewModel(private val c: AppContainer) : ViewModel() {

    val query = MutableStateFlow("")
    val onlyFavorites = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)

    /** 0 = grid cards, 1 = list */
    val viewMode: StateFlow<Int> = c.prefs.contactsView

    /** Lookup URI of a phonebook contact that was just imported; the UI asks whether to remove the original. */
    val pendingPhonebookDelete = MutableStateFlow<Uri?>(null)

    val contacts: StateFlow<List<PrivateContact>> = c.session.decoy
        .flatMapLatest { d -> c.repo.contacts(if (d) 1 else 0) }
        .combine(query) { list, q ->
            if (q.isBlank()) list else list.filter {
                it.name.contains(q.trim(), true) || it.phone.contains(q.trim()) || it.email.contains(q.trim(), true)
            }
        }
        .combine(onlyFavorites) { list, f -> if (f) list.filter { it.favorite } else list }
        .combine(MutableStateFlow(Unit)) { list, _ -> list.sortedBy { it.name.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setView(mode: Int) {
        c.prefs.setContactsView(mode)
    }

    fun save(id: Long, name: String, phone: String, email: String) {
        if (name.isBlank() || phone.isBlank()) return
        c.appScope.launch { c.repo.saveContact(id, c.session.space(), name.trim(), phone.trim(), email.trim()) }
    }

    fun toggleFavorite(contact: PrivateContact) {
        c.appScope.launch { c.repo.setContactFavorite(contact.id, !contact.favorite) }
    }

    fun trash(id: Long) {
        c.appScope.launch {
            c.repo.trashContact(id)
            message.value = "Moved to Bin"
        }
    }

    fun importFromPhonebook(uri: Uri) {
        c.appScope.launch {
            try {
                val r = c.context.contentResolver
                var contactId: String? = null
                var name = ""
                r.query(
                    uri,
                    arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                    null, null, null
                )?.use {
                    if (it.moveToFirst()) {
                        contactId = it.getString(0)
                        name = it.getString(1) ?: ""
                    }
                }
                val cid = contactId
                if (cid == null) {
                    message.value = "Could not read that contact"
                    return@launch
                }
                var phone = ""
                r.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID}=?",
                    arrayOf(cid), null
                )?.use { if (it.moveToFirst()) phone = it.getString(0) ?: "" }
                if (phone.isBlank()) {
                    message.value = "That contact has no phone number"
                    return@launch
                }
                var email = ""
                r.query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
                    "${ContactsContract.CommonDataKinds.Email.CONTACT_ID}=?",
                    arrayOf(cid), null
                )?.use { if (it.moveToFirst()) email = it.getString(0) ?: "" }
                c.repo.saveContact(0L, c.session.space(), name, phone, email)
                message.value = "Imported $name"
                pendingPhonebookDelete.value = uri
            } catch (e: Exception) {
                message.value = "Import failed"
            }
        }
    }

    fun deleteFromPhonebook(uri: Uri) {
        c.appScope.launch {
            message.value = try {
                c.context.contentResolver.delete(uri, null, null)
                "Removed from phonebook"
            } catch (e: Exception) {
                "Couldn't remove it from the phonebook"
            }
            pendingPhonebookDelete.value = null
        }
    }

    fun keepInPhonebook() {
        pendingPhonebookDelete.value = null
    }

    fun say(msg: String) {
        message.value = msg
    }

    fun clearMessage() {
        message.value = null
    }
}
