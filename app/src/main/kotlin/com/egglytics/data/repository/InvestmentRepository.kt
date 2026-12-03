package com.egglytics.data.repository

import com.egglytics.BuildConfig
import com.egglytics.domain.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.tasks.await

data class NotebookMonth(val month: YearMonth, val version: Long, val reviewed: Boolean, val totals: NotebookTotals)
data class InvestmentCatalog(val lots: List<InvestmentLot>, val links: List<LotLink>, val sources: List<InvestmentSource>)

class InvestmentRepository @Inject constructor(
    db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val confirmations: WriteConfirmations,
) {
    private val business = db.collection("businesses").document(BuildConfig.BUSINESS_ID)
    private val firestore = db
    private val months = business.collection("notebookMonths")
    private val rows = business.collection("notebookRows")
    private val lots = business.collection("investmentLots")
    private val links = business.collection("investmentLinks")
    private val personal = business.collection("investmentExternal")
    private val uid get() = requireNotNull(auth.currentUser).uid
    private fun audit() = mapOf("updatedBy" to uid, "updatedAt" to FieldValue.serverTimestamp())
    private fun num(d: DocumentSnapshot, field: String) = requireNotNull(d.getLong(field))
    private fun str(d: DocumentSnapshot, field: String) = requireNotNull(d.getString(field))

    suspend fun months(): List<NotebookMonth> = months.get(Source.SERVER).await().documents.map { d ->
        NotebookMonth(YearMonth.parse(d.id), num(d, "version"), d.getBoolean("reviewed") == true,
            NotebookTotals(num(d,"buckets"),num(d,"collected"),num(d,"businessPaid"),num(d,"personalPaid"),num(d,"unknownPaid")))
    }

    private fun entry(d: DocumentSnapshot) = NotebookEntry(d.id, YearMonth.parse(str(d,"month")),
        d.getBoolean("sale") == true, str(d,"label"), num(d,"amount"), num(d,"buckets"),
        Funding.valueOf(str(d,"funding")), str(d,"reference"), str(d,"voidReason"))

    suspend fun entries(month: YearMonth) = rows.whereEqualTo("month", month.toString())
        .get(Source.SERVER).await().documents.map(::entry).sortedBy { it.label }

    private fun header(version: Long, reviewed: Boolean, totals: NotebookTotals) = audit() + mapOf(
        "version" to version, "reviewed" to reviewed, "buckets" to totals.buckets,
        "collected" to totals.collected, "businessPaid" to totals.businessPaid,
        "personalPaid" to totals.personalPaid, "unknownPaid" to totals.unknownPaid)

    private fun checkVersion(tx: Transaction, month: YearMonth, expected: Long): DocumentSnapshot {
        val snapshot = tx.get(months.document(month.toString()))
        require((snapshot.getLong("version") ?: 0L) == expected) { "Otra persona modificó el mes. Actualiza y revisa sus registros." }
        return snapshot
    }

    suspend fun saveRow(row: NotebookEntry, version: Long, existingRows: List<NotebookEntry>) {
        val ref = rows.document(row.id)
        val totals = NotebookTotals.from(existingRows.filterNot { it.id == row.id } + row)
        firestore.runTransaction { tx ->
            val prior = tx.get(ref)
            if (prior.exists() && entry(prior) == row) return@runTransaction
            val month = checkVersion(tx, row.month, version)
            require(month.getBoolean("reviewed") != true) { "Reabre el mes antes de corregirlo." }
            require(!prior.exists() || (entry(prior).voidReason.isEmpty() && row.voidReason.isNotBlank()))
            if (prior.exists()) tx.update(ref, audit() + mapOf("voidReason" to row.voidReason))
            else tx.set(ref, audit() + mapOf("month" to row.month.toString(), "sale" to row.sale,
                "label" to row.label, "amount" to row.amount, "buckets" to row.buckets,
                "funding" to row.funding.name, "reference" to row.reference, "voidReason" to "",
                "createdBy" to uid, "createdAt" to FieldValue.serverTimestamp()))
            tx.set(month.reference, header(version + 1, false, totals))
        }.confirmWith(confirmations, if (row.voidReason.isNotBlank()) "Registro del cuaderno anulado." else "Registro guardado en el cuaderno de ${row.month}.").await()
    }

    suspend fun review(month: YearMonth, version: Long, reviewed: Boolean, reason: String, totals: NotebookTotals) {
        require(reason.isNotBlank())
        firestore.runTransaction { tx ->
            val current = checkVersion(tx, month, version)
            require((current.getBoolean("reviewed") == true) != reviewed)
            tx.set(current.reference, header(version + 1, reviewed, totals))
            tx.set(current.reference.collection("reviews").document((version + 1).toString()),
                audit() + mapOf("reviewed" to reviewed, "reason" to reason))
        }.confirmWith(confirmations, if (reviewed) "Mes $month revisado y confirmado." else "Mes $month reabierto.").await()
    }

    suspend fun catalog(): InvestmentCatalog {
        suspend fun docs(collection: String) = business.collection(collection).get(Source.SERVER).await().documents
        val reversed = docs("reversals").map { str(it,"targetCollection") + "_" + str(it,"targetId") }.toSet()
        val investments = docs("investmentLots").map { InvestmentLot(it.id, str(it,"name"), YearMonth.parse(str(it,"month")), str(it,"coop")) }
        val assignments = docs("investmentLinks").filter { it.getBoolean("active") == true }
            .map { LotLink(it.id, str(it,"lotId"), str(it,"concept")) }
        val sources = mutableListOf<InvestmentSource>()
        for (row in rows.whereEqualTo("sale",false).get(Source.SERVER).await().documents.map(::entry)) {
            if (row.voidReason.isEmpty()) sources += InvestmentSource("notebookRows_" + row.id,row.month,row.label,row.amount,row.funding)
        }
        for (collection in listOf("expenses","feedPurchases","investmentExternal")) {
            for (d in docs(collection)) {
                val key = collection + "_" + d.id
                if (key in reversed || !d.getString("voidReason").isNullOrEmpty()) continue
                val label = when (collection) {
                    "feedPurchases" -> "Alimento · " + d.getString("ingredient").orEmpty()
                    "expenses" -> d.getString("description") ?: str(d,"categoryId")
                    else -> str(d,"concept")
                }
                sources += InvestmentSource(key,YearMonth.from(LocalDate.parse(str(d,"fechaOperativa"))),label,
                    num(d, if (collection == "feedPurchases") "totalCost" else "amount"),
                    if (collection == "investmentExternal") Funding.valueOf(str(d,"funding")) else Funding.BUSINESS,
                    LocalDate.parse(str(d,"fechaOperativa")))
            }
        }
        return InvestmentCatalog(investments.sortedBy { it.month }, assignments, sources.sortedByDescending { it.month })
    }

    suspend fun createLot(id: String, name: String, month: YearMonth, coop: String) {
        require(name.isNotBlank())
        val ref = lots.document(id)
        firestore.runTransaction { tx ->
            val prior = tx.get(ref)
            if (prior.exists()) {
                require(prior.getString("name") == name.trim() && prior.getString("month") == month.toString() &&
                    prior.getString("coop") == coop.trim()) { "Este lote ya se confirmó con otros datos. Actualiza el catálogo." }
            } else tx.set(ref, audit() + mapOf("name" to name.trim(), "month" to month.toString(), "coop" to coop.trim()))
        }.confirmWith(confirmations, "Lote ${name.trim()} registrado.").await()
    }

    private fun linkData(lot: String, collection: String, id: String, concept: String) =
        audit() + mapOf("lotId" to lot,"source" to collection,"sourceId" to id,"concept" to concept,"active" to true,"reason" to "")

    suspend fun assign(lot: String, source: InvestmentSource, concept: String) {
        val collection = source.key.substringBefore('_')
        val id = source.key.substringAfter('_')
        val ref = links.document(source.key)
        firestore.runTransaction { tx ->
            val prev = tx.get(ref)
            if (prev.getBoolean("active") == true) {
                require(prev.getString("lotId") == lot) { "Esta partida ya pertenece a otro lote." }
            } else tx.set(ref,linkData(lot, collection, id, concept))
        }.confirmWith(confirmations, "Pago vinculado a la inversión.").await()
    }

    suspend fun unlink(link: LotLink, reason: String) {
        require(reason.isNotBlank())
        val ref = links.document(link.key)
        firestore.runTransaction { tx ->
            val prev = tx.get(ref)
            require(prev.getString("lotId") == link.lotId)
            tx.update(ref,audit() + mapOf("active" to false,"reason" to reason))
            tx.set(ref.collection("changes").document(), audit() + mapOf("lotId" to link.lotId,"reason" to reason))
        }.confirmWith(confirmations, "Asignación retirada. El pago se conserva en su origen.").await()
    }

    suspend fun disburse(id: String, lot: String, date: LocalDate, amount: Long, concept: String, funding: Funding, method: String) {
        require(amount in 1..999_999_999_999L && concept.isNotBlank())
        val fromCash = funding == Funding.BUSINESS
        val collection = if (fromCash) "expenses" else "investmentExternal"
        val ref = business.collection(collection).document(id)
        firestore.runTransaction { tx ->
            val prior = tx.get(ref)
            val otherCollection = if (fromCash) personal else business.collection("expenses")
            require(!tx.get(otherCollection.document(id)).exists()) { "Este desembolso ya fue confirmado con otro origen." }
            if (prior.exists()) {
                val oldLink = tx.get(links.document(collection + "_" + id))
                require(prior.getLong("amount") == amount && prior.getString("fechaOperativa") == date.toString() &&
                    oldLink.getString("lotId") == lot && oldLink.getString("concept") == concept &&
                    (if (fromCash) prior.getString("methodId") == method else prior.getString("funding") == funding.name)) {
                    "El pago ya fue confirmado con otros datos. Actualiza y revisa su partida."
                }
                return@runTransaction
            }
            val data = if (fromCash) mapOf("categoryId" to Expense.INVESTMENT_CATEGORY, "methodId" to method,
                "description" to concept, "syncedAt" to FieldValue.serverTimestamp())
            else mapOf("concept" to concept, "funding" to funding.name, "voidReason" to "")
            tx.set(ref, data + mapOf("fechaOperativa" to date.toString(), "amount" to amount,
                "createdAt" to FieldValue.serverTimestamp(), "createdBy" to uid))
            tx.set(links.document(collection + "_" + id),linkData(lot,collection,id,concept))
        }.confirmWith(confirmations, "Desembolso de inversión registrado por $amount COP.").await()
    }

    suspend fun voidExternal(source: InvestmentSource, reason: String) {
        require(reason.isNotBlank() && source.key.startsWith("investmentExternal_"))
        val ref = personal.document(source.key.substringAfter('_'))
        firestore.runTransaction { tx ->
            val current = tx.get(ref)
            if (current.getString("voidReason") != reason) {
                require(current.getString("voidReason").isNullOrEmpty()) { "Otra persona ya anuló este pago." }
                tx.update(ref, audit() + mapOf("voidReason" to reason))
            }
        }.confirmWith(confirmations, "Desembolso externo anulado.").await()
    }
}

const val SHARED_INVESTMENT = "__shared__"
