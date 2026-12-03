package com.egglytics.data.repository

import com.egglytics.BuildConfig
import com.egglytics.domain.model.OperationalDate
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import java.time.LocalDate
import javax.inject.Inject

data class Coop(val id: String, val name: String, val hens: Long, val active: Boolean)
data class EggOpening(val date: LocalDate, val quantity: Long)
data class CoopCollection(val coop: Coop, val collected: Long, val discarded: Long)

class EggStockRepository @Inject constructor(
    db: FirebaseFirestore,
    private val receipts: SubmissionReceiptStore,
    private val confirmations: WriteConfirmations,
) {
    private val business = db.collection("businesses").document(BuildConfig.BUSINESS_ID)
    private val coops = business.collection("coops")
    private val opening = business.collection("eggStock").document("opening")
    private val firestore = db

    fun observeCoops() = callbackFlow {
        val listener = coops.orderBy("name").addSnapshotListener { snapshot, error ->
            if (error != null) close(error)
            else snapshot?.let { trySend(it.documents.map { d ->
                Coop(d.id, d.getString("name").orEmpty(), d.getLong("hens") ?: 0, d.getBoolean("active") == true)
            }) }
        }
        awaitClose { listener.remove() }
    }

    fun observeOpening() = callbackFlow<EggOpening?> {
        val listener = opening.addSnapshotListener { doc, error ->
            if (error != null) close(error)
            else if (doc?.exists() == true) trySend(EggOpening(OperationalDate.parse(doc.getString("date")!!), doc.getLong("quantity")!!))
            else trySend(null)
        }
        awaitClose { listener.remove() }
    }

    fun saveCoop(id: String?, name: String, hens: Long, active: Boolean) =
        (id?.let { coops.document(it) } ?: coops.document()).set(mapOf("name" to name.trim(), "hens" to hens, "active" to active))
            .confirmWith(confirmations, "Galpón ${name.trim()} guardado.")

    fun deleteCoop(id: String) = coops.document(id).delete()
            .confirmWith(confirmations, "Galpón borrado.")

    fun open(date: String, quantity: Long, uid: String) =
        opening.set(mapOf("date" to date, "quantity" to quantity, "createdBy" to uid, "createdAt" to FieldValue.serverTimestamp()))
            .confirmWith(confirmations, "Apertura de huevos registrada: $quantity huevos.")

    fun record(rows: List<CoopCollection>, date: String, uid: String, note: String): com.google.android.gms.tasks.Task<Void> {
        require(rows.isNotEmpty() && rows.all { it.discarded in 0..it.collected })
        val batch = firestore.batch()
        val now = Timestamp.now()
        val ids = mutableListOf<String>()
        rows.forEach { row ->
            val doc = business.collection("harvests").document()
            ids.add(doc.id)
            receipts.upsert(SubmissionReceipt(doc.id, uid, BuildConfig.BUSINESS_ID, SubmissionKind.HARVEST, doc.id,
                fechaOperativa = OperationalDate.parse(date), summaryText = "${row.coop.name}: ${row.collected} recolectados, ${row.discarded} descartados",
                createdAtEpochMs = now.toDate().time))
            batch.set(doc, mapOf("coopId" to row.coop.id, "coopName" to row.coop.name,
                "collected" to row.collected, "discarded" to row.discarded, "fechaOperativa" to date,
                "createdAt" to now, "syncedAt" to FieldValue.serverTimestamp(), "createdBy" to uid, "note" to note))
        }
        return batch.commit()
            .confirmWith(confirmations, "Ronda de recolección registrada para el $date.")
            .addOnCompleteListener { task ->
                val status = if (task.isSuccessful) SubmissionSyncStatus.CONFIRMED else SubmissionSyncStatus.REJECTED
                ids.forEach { id ->
                    receipts.updateStatus(uid, BuildConfig.BUSINESS_ID, id, status, task.exception?.localizedMessage)
                }
            }
    }
}
