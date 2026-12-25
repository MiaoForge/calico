package com.calicoledger.core.database.repository

import androidx.room.withTransaction
import com.calicoledger.core.database.CalicoDatabase

interface TransactionRunner {
    suspend fun <R> runInTransaction(block: suspend () -> R): R
}

class RoomTransactionRunner(
    private val database: CalicoDatabase,
) : TransactionRunner {
    override suspend fun <R> runInTransaction(block: suspend () -> R): R =
        database.withTransaction(block)
}
