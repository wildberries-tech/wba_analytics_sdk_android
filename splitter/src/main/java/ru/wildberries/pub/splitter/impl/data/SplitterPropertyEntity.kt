package ru.wildberries.pub.splitter.impl.data

import androidx.room.Entity

@Entity(
    tableName = "splitter_properties",
    primaryKeys = ["apiKey", "userId", "wbUserId", "abTestGroupType", "key"]
)
internal data class SplitterPropertyEntity(
    val apiKey: String,
    val userId: String,
    val wbUserId: String,
    val abTestGroupType: String,
    val key: String,
    val value: String,
)

@Entity(tableName = "splitter_fetch_metadata", primaryKeys = ["apiKey", "userId", "wbUserId"])
internal data class SplitterFetchMetadataEntity(
    val apiKey: String,
    val userId: String,
    val wbUserId: String,
    val fetchedAt: Long,
)
