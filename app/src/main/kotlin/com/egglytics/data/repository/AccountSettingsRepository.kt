package com.egglytics.data.repository

import com.egglytics.BuildConfig
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

class AccountSettingsRepository @Inject constructor(
    private val confirmations: WriteConfirmations,
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
    private val receipts: SubmissionReceiptStore,
) {
    private val business get() = db.collection("businesses").document(BuildConfig.BUSINESS_ID)
    private val user get() = requireNotNull(auth.currentUser) { "Inicia sesión de nuevo." }
    private val members get() = business.collection("members")

    suspend fun name(value: String) {
        require(value.isNotBlank()) { "Ingresa tu nombre." }
        members.document(user.uid).update("name", value.trim())
            .confirmWith(confirmations, "Nombre actualizado.").await()
    }

    private suspend fun authenticate(password: String) {
        user.reauthenticate(EmailAuthProvider.getCredential(requireNotNull(user.email), password)).await()
    }

    suspend fun email(password: String, address: String) {
        authenticate(password)
        user.verifyBeforeUpdateEmail(address.trim())
            .confirmWith(confirmations, "Se envió un correo a ${address.trim()} para verificar el cambio.").await()
    }

    suspend fun password(current: String, replacement: String) {
        authenticate(current)
        user.updatePassword(replacement)
            .confirmWith(confirmations, "Contraseña actualizada.").await()
    }

    suspend fun checkDeletion(): String? {
        val uid = user.uid
        require(receipts.getReceipts(uid, BuildConfig.BUSINESS_ID).none {
            it.status == SubmissionSyncStatus.PENDING || it.status == SubmissionSyncStatus.UNCONFIRMED
        }) { "Confirma las capturas pendientes antes de eliminar tu cuenta." }
        val own = members.document(uid).get(Source.SERVER).await()
        if (own.getBoolean("deleting") == true || own.getString("role") != "admin") return null
        return members.whereEqualTo("role", "admin").get(Source.SERVER).await().documents
            .firstOrNull { it.id != uid && it.getBoolean("active") == true }?.id
            ?: error("Hay que asignar otra cuenta administradora activa antes de eliminar la tuya.")
    }

    suspend fun delete(password: String) {
        authenticate(password)
        val successor = checkDeletion()
        val own = members.document(user.uid)
        db.waitForPendingWrites().await()
        db.runTransaction { tx ->
            if (tx.get(own).getBoolean("deleting") != true) {
                if (successor != null) require(tx.get(members.document(successor)).getBoolean("active") == true)
                tx.update(own, mapOf("deleting" to true, "active" to false, "successor" to successor,
                    "name" to "Cuenta eliminada", "email" to ""))
            }
        }.await()
        user.delete()
            .confirmWith(confirmations, "Tu cuenta se eliminó.", accountDeleted = true).await()
    }

    suspend fun saveMethod(id: String?, input: String, active: Boolean) {
        val name = input.trim()
        require(name.length in 1..80) { "Ingresa un nombre de hasta 80 caracteres." }
        val methods = business.collection("paymentMethods")
        val others = methods.get(Source.SERVER).await().documents
        require(others.none { it.id != id && it.getBoolean("deleted") != true && it.getString("name")?.trim().equals(name, true) }) { "Ya existe ese medio de pago." }
        val key = id ?: java.util.UUID.nameUUIDFromBytes(name.lowercase(java.util.Locale.ROOT).toByteArray()).toString()
        val archived = others.firstOrNull { it.getBoolean("deleted") == true && it.getString("name")?.trim().equals(name, true) }
        val ref = if (id == null && archived != null) archived.reference else methods.document(key)
        db.runTransaction { tx ->
            val existing = tx.get(ref)
            val canSave = if (id == null) {
                !existing.exists() || (existing.getBoolean("deleted") == true && existing.getString("name").equals(name, true))
            } else existing.exists() && existing.getBoolean("deleted") != true
            require(canSave) { "El catálogo cambió. Vuelve a abrir el medio." }
            tx.set(ref, mapOf("name" to name, "active" to active))
        }.confirmWith(confirmations, "Medio de pago guardado: $name.").await()
    }

    suspend fun deleteMethod(id: String) {
        business.collection("paymentMethods").document(id)
            .update(mapOf("active" to false, "deleted" to true))
            .confirmWith(confirmations, "Medio de pago eliminado.").await()
    }

    suspend fun addExpenseCategory(input: String) {
        val name = input.trim()
        require(name.length in 1..80) { "Ingresa un nombre de hasta 80 caracteres." }
        val normalized = name.lowercase(java.util.Locale.ROOT)
        require(normalized !in setOf("concentrado", "salvado")) { "Registra las compras de alimento en Alimento." }
        val categories = business.collection("expenseCategories")
        val existing = categories.get(Source.SERVER).await().documents
        require(existing.none { it.getString("name")?.trim().equals(name, ignoreCase = true) }) {
            "Ya existe una categoría con ese nombre."
        }
        val key = java.util.UUID.nameUUIDFromBytes(normalized.toByteArray()).toString()
        val ref = categories.document(key)
        db.runTransaction { tx ->
            require(!tx.get(ref).exists()) { "Ya existe una categoría con ese nombre." }
            tx.set(ref, mapOf("name" to name, "active" to true))
        }.confirmWith(confirmations, "Categoría de gasto registrada: $name.").await()
    }
}
