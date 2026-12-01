package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ReceiverDao {
    @Query("SELECT * FROM receivers ORDER BY lastConnectedAt DESC, id DESC")
    fun observeAll(): Flow<List<ReceiverEntity>>

    @Query("SELECT * FROM receivers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ReceiverEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReceiverEntity): Long

    @Update
    suspend fun update(entity: ReceiverEntity)

    @Delete
    suspend fun delete(entity: ReceiverEntity)
}

@Dao
interface TransponderDao {
    @Query("SELECT * FROM transponders WHERE satelliteId = :satelliteId ORDER BY frequencyMhz ASC")
    fun observeBySatellite(satelliteId: String): Flow<List<TransponderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransponderEntity): Long

    @Delete
    suspend fun delete(entity: TransponderEntity)
}

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels WHERE receiverId = :receiverId ORDER BY number ASC")
    fun observeByReceiver(receiverId: Long): Flow<List<ChannelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE compositeKey = :compositeKey")
    suspend fun setFavorite(compositeKey: String, isFavorite: Boolean)

    @Query("DELETE FROM channels WHERE receiverId = :receiverId")
    suspend fun clearForReceiver(receiverId: Long)
}

@Database(
    entities = [ReceiverEntity::class, TransponderEntity::class, ChannelEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun receiverDao(): ReceiverDao
    abstract fun transponderDao(): TransponderDao
    abstract fun channelDao(): ChannelDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "satlink_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
