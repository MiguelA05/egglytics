package com.egglytics.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WriteConfirmationsTest {
    private val confirmations = WriteConfirmations().apply { bind("operator") }

    @Test fun identicalWritesAreAcknowledgedIndividuallyInConfirmationOrder() {
        val first = confirmations.afterSuccess("Venta registrada")
        val second = confirmations.afterSuccess("Venta registrada")
        assertTrue(confirmations.pending.value.isEmpty())
        second()
        first()
        val events = confirmations.pending.value
        assertEquals(2, events.size)
        confirmations.bind("operator")
        confirmations.acknowledge(events.first().id)
        confirmations.acknowledge(events.first().id)
        assertEquals(listOf(events.last()), confirmations.pending.value)
    }

    @Test fun lateCallbacksCannotCrossSessionsEvenWithTheSameAccount() {
        val late = confirmations.afterSuccess("Cobro registrado")
        confirmations.afterSuccess("Entrega registrada")()
        confirmations.bind(null)
        confirmations.bind("operator")
        late()
        assertTrue(confirmations.pending.value.isEmpty())
    }

    @Test fun accountDeletionCanBeConfirmedOnTheLoginScreen() {
        val deleted = confirmations.afterSuccess("Cuenta eliminada", accountDeleted = true)
        confirmations.bind(null)
        deleted()
        assertEquals("Cuenta eliminada", confirmations.pending.value.single().message)
        confirmations.bind("another")
        assertTrue(confirmations.pending.value.isEmpty())
    }
}
