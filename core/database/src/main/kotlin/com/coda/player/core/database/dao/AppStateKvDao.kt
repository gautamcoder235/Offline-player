package com.coda.player.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.coda.player.core.database.entity.AppStateKvEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AppStateKvDao {

    @Query("SELECT value FROM app_state_kv WHERE `key` = :key LIMIT 1")
    suspend fun getValue(key: String): String?

    @Query("SELECT value FROM app_state_kv WHERE `key` = :key LIMIT 1")
    fun observeValue(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertValue(entry: AppStateKvEntity)

    @Query("DELETE FROM app_state_kv WHERE `key` = :key")
    suspend fun deleteKey(key: String)
}
