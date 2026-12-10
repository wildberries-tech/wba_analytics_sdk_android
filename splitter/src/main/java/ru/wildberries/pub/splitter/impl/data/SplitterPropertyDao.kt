package ru.wildberries.pub.splitter.impl.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

internal data class SplitterIdentitySnapshot(
    val properties: List<SplitterPropertyEntity>,
    val fetchedAt: Long?,
)

@Dao
internal interface SplitterPropertyDao {

    @Query("SELECT * FROM splitter_properties WHERE apiKey = :apiKey AND userId = :userId AND wbUserId = :wbUserId")
    suspend fun getProperties(apiKey: String, userId: String, wbUserId: String): List<SplitterPropertyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProperties(properties: List<SplitterPropertyEntity>)

    @Query("DELETE FROM splitter_properties WHERE apiKey = :apiKey AND userId = :userId AND wbUserId = :wbUserId")
    suspend fun deleteProperties(apiKey: String, userId: String, wbUserId: String)

    @Query("SELECT * FROM splitter_fetch_metadata WHERE apiKey = :apiKey AND userId = :userId AND wbUserId = :wbUserId")
    suspend fun getFetchMetadata(apiKey: String, userId: String, wbUserId: String): SplitterFetchMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFetchMetadata(metadata: SplitterFetchMetadataEntity)

    @Query("DELETE FROM splitter_fetch_metadata WHERE apiKey = :apiKey AND userId = :userId AND wbUserId = :wbUserId")
    suspend fun deleteFetchMetadata(apiKey: String, userId: String, wbUserId: String)

    @Query("SELECT * FROM splitter_properties WHERE apiKey = :apiKey AND userId = :userId AND wbUserId = :wbUserId")
    fun observeProperties(apiKey: String, userId: String, wbUserId: String): Flow<List<SplitterPropertyEntity>>

    @Query(
        """
        SELECT * FROM splitter_fetch_metadata
        WHERE fetchedAt < :cutoff
            AND NOT (apiKey = :apiKey AND userId = :userId AND wbUserId = :wbUserId)
        """
    )
    suspend fun getStaleIdentities(cutoff: Long, apiKey: String, userId: String, wbUserId: String): List<SplitterFetchMetadataEntity>

    @Transaction
    suspend fun purgeStaleIdentities(
        cutoff: Long,
        activeApiKey: String,
        activeUserId: String,
        activeWbUserId: String,
    ) {
        getStaleIdentities(cutoff, activeApiKey, activeUserId, activeWbUserId).forEach { stale ->
            deleteProperties(stale.apiKey, stale.userId, stale.wbUserId)
            deleteFetchMetadata(stale.apiKey, stale.userId, stale.wbUserId)
        }
    }

    @Transaction
    suspend fun getSnapshot(apiKey: String, userId: String, wbUserId: String): SplitterIdentitySnapshot =
        SplitterIdentitySnapshot(
            properties = getProperties(apiKey, userId, wbUserId),
            fetchedAt = getFetchMetadata(apiKey, userId, wbUserId)?.fetchedAt,
        )

    @Transaction
    suspend fun replacePropertiesAndTouch(
        apiKey: String,
        userId: String,
        wbUserId: String,
        fetchedAt: Long,
        properties: List<SplitterPropertyEntity>,
    ) {
        deleteProperties(apiKey, userId, wbUserId)
        insertProperties(properties)
        upsertFetchMetadata(
            SplitterFetchMetadataEntity(
                apiKey = apiKey,
                userId = userId,
                wbUserId = wbUserId,
                fetchedAt = fetchedAt,
            )
        )
    }
}
