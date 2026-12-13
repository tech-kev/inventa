package de.techkev.inventa.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
        CaptureSessionEntity::class,
    ],
    version = 4,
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
    abstract fun captureSessions(): CaptureSessionDao
}

/** v2: local capture sessions (crash-safe capture flow). */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `capture_sessions` (`id` TEXT NOT NULL, `locationId` TEXT NOT NULL, " +
                "`startedAt` INTEGER NOT NULL, `finishedAt` INTEGER, `currentItemId` TEXT, `itemIds` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
    }
}

/** v3: items can be taken out ("Entnehmen") with a reason. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `items` ADD COLUMN `checkedOutAt` INTEGER")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `checkedOutBy` TEXT")
        db.execSQL("ALTER TABLE `items` ADD COLUMN `checkoutReason` TEXT NOT NULL DEFAULT ''")
    }
}

/** v4: taken-out items leave their location and remember the previous one. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `items` ADD COLUMN `previousLocationId` TEXT")
        db.execSQL("UPDATE `items` SET `previousLocationId` = `locationId`, `locationId` = NULL WHERE `checkedOutAt` IS NOT NULL")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun db(@ApplicationContext context: Context): InventaDatabase =
        Room.databaseBuilder(context, InventaDatabase::class.java, "inventa.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()
}
