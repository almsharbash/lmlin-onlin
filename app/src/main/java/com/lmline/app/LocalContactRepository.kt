package com.lmline.app

import kotlinx.coroutines.flow.Flow
import java.util.UUID

interface LocalContactRepository {
    fun observeContacts(): Flow<List<LocalContactEntity>>
    suspend fun createContact(displayName: String, phoneNumber: String? = null, note: String? = null): String
    suspend fun updateContact(contactId: String, displayName: String, phoneNumber: String? = null, note: String? = null)
    suspend fun deleteContact(contactId: String)
}

class RoomLocalContactRepository(
    private val dao: LocalContactDao,
    private val scopeProvider: LocalDataScopeProvider = DeviceLocalDataScopeProvider
) : LocalContactRepository {
    private val scopeId: String get() = scopeProvider.currentScopeId().also { require(it.isNotBlank()) }

    override fun observeContacts(): Flow<List<LocalContactEntity>> = dao.observeAll(scopeId)

    override suspend fun createContact(displayName: String, phoneNumber: String?, note: String?): String {
        val name = displayName.trim()
        val phone = phoneNumber?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedNote = note?.trim()?.takeIf { it.isNotEmpty() }
        require(name.isNotEmpty()) { "Contact name must not be blank" }
        require(name.length <= 60) { "Contact name is too long" }
        require(phone == null || phone.length <= 30) { "Phone number is too long" }
        require(normalizedNote == null || normalizedNote.length <= 200) { "Contact note is too long" }
        val id = "contact_${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        check(dao.insert(LocalContactEntity(id, name, phone, normalizedNote, now, now, scopeId)) != -1L)
        return id
    }

    override suspend fun updateContact(contactId: String, displayName: String, phoneNumber: String?, note: String?) {
        require(contactId.isNotBlank()) { "Contact ID must not be blank" }
        val name = displayName.trim()
        val phone = phoneNumber?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedNote = note?.trim()?.takeIf { it.isNotEmpty() }
        require(name.isNotEmpty()) { "Contact name must not be blank" }
        require(name.length <= 60) { "Contact name is too long" }
        require(phone == null || phone.length <= 30) { "Phone number is too long" }
        require(normalizedNote == null || normalizedNote.length <= 200) { "Contact note is too long" }
        check(dao.update(contactId, name, phone, normalizedNote, System.currentTimeMillis(), scopeId) == 1) {
            "Contact does not exist"
        }
    }

    override suspend fun deleteContact(contactId: String) {
        require(contactId.isNotBlank()) { "Contact ID must not be blank" }
        check(dao.delete(contactId, scopeId) == 1) { "Contact does not exist" }
    }
}
