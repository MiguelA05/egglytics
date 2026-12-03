package com.egglytics.data.repository

import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class WriteConfirmation(
    val id: Long,
    val uid: String?,
    val message: String,
    val accountDeleted: Boolean,
)

@Singleton
class WriteConfirmations @Inject constructor() {
    private val queue = MutableStateFlow(emptyList<WriteConfirmation>())
    val pending = queue.asStateFlow()
    private var uid: String? = null
    private var generation = 0L
    private var nextId = 0L

    @Synchronized
    fun bind(user: String?) {
        if (uid == user) return
        uid = user
        generation++
        queue.value = queue.value.filter { user == null && it.accountDeleted }
    }

    @Synchronized
    fun afterSuccess(message: String, accountDeleted: Boolean = false): () -> Unit {
        val owner = uid ?: return {}
        val started = generation
        return {
            synchronized(this) {
                val sameSession = started == generation
                val justSignedOut = accountDeleted && uid == null && generation == started + 1
                if (sameSession || justSignedOut) {
                    queue.value += WriteConfirmation(++nextId, owner, message, accountDeleted)
                }
            }
        }
    }

    @Synchronized
    fun acknowledge(id: Long) {
        queue.value = queue.value.filterNot { it.id == id }
    }
}

internal fun <T> Task<T>.confirmWith(
    confirmations: WriteConfirmations, message: String, accountDeleted: Boolean = false,
): Task<T> {
    val completed = confirmations.afterSuccess(message, accountDeleted)
    return addOnSuccessListener { completed() }
}
