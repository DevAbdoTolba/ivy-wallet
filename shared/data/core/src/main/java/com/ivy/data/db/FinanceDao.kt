package com.ivy.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** One versioned JSON document per aggregate, with stable IDs independent of display names. */
@Serializable
@Entity(tableName = "finance", primaryKeys = ["kind", "id"])
data class FinanceRow(val kind: String, val id: String, val body: String)

@Dao
interface FinanceDao {
    @Query("SELECT * FROM finance WHERE kind = :kind AND id = :id")
    suspend fun get(kind: String, id: String): FinanceRow?

    @Query("SELECT * FROM finance WHERE kind = :kind")
    suspend fun list(kind: String): List<FinanceRow>

    @Query("SELECT * FROM finance")
    suspend fun all(): List<FinanceRow>

    @Query("SELECT * FROM finance")
    fun observe(): Flow<List<FinanceRow>>

    @Upsert
    suspend fun put(row: FinanceRow)

    @Upsert
    suspend fun restore(rows: List<FinanceRow>)

    @Query("DELETE FROM finance WHERE kind = :kind AND id = :id")
    suspend fun remove(kind: String, id: String)

    @Query("DELETE FROM finance")
    suspend fun clear()
}
