package de.techkev.inventa.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import javax.inject.Singleton

class Converters {
    @TypeConverter
    fun fromList(value: List<String>): String = Json.encodeToString(value)

    @TypeConverter
    fun toList(value: String): List<String> = if (value.isBlank()) emptyList() else Json.decodeFromString(value)
}

@Database(
    entities = [
        LocationTypeEntity::class, LocationEntity::class, ItemEntity::class, PhotoEntity::class,
        SuggestionEntity::class, UserEntity::class, OutboxEntity::class, ItemSearchEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class InventaDatabase : RoomDatabase() {
    abstract fun types(): LocationTypeDao
    abstract fun locations(): LocationDao
    abstract fun items(): ItemDao
    abstract fun photos(): PhotoDao
    abstract fun suggestions(): SuggestionDao
    abstract fun users(): UserDao
    abstract fun outbox(): OutboxDao
    abstract fun search(): SearchDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun db(@ApplicationContext context: Context): InventaDatabase =
        Room.databaseBuilder(context, InventaDatabase::class.java, "inventa.db").build()
}
