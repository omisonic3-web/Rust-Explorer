package com.example.filexplorer.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "library") data class LibraryEntity(@PrimaryKey val path: String, val starred: Boolean, val pinned: Boolean)
@Entity(tableName = "recents") data class RecentEntity(@PrimaryKey val path: String, val openedAt: Long)
@Entity(tableName = "trash") data class TrashEntity(
    @PrimaryKey val id: String, val name: String, val originalPath: String, val trashPath: String,
    val sizeBytes: Long, val isDirectory: Boolean, val deletedAt: Long,
)
@Entity(tableName = "folder_prefs") data class FolderPrefsEntity(
    @PrimaryKey val path: String, val sortField: String, val ascending: Boolean, val foldersFirst: Boolean, val viewMode: String,
)

@Entity(tableName = "remote_accounts") data class RemoteAccountEntity(
    @PrimaryKey val id: String, val name: String, val url: String, val username: String, val passwordCipher: String, val allowInsecure: Boolean,
    @ColumnInfo(defaultValue = "WEBDAV") val protocol: String = "WEBDAV",
    @ColumnInfo(defaultValue = "") val share: String = "",
    @ColumnInfo(defaultValue = "") val domain: String = "",
)

@Dao interface RemoteAccountDao {
    @Query("SELECT * FROM remote_accounts ORDER BY name") fun all(): Flow<List<RemoteAccountEntity>>
    @Query("SELECT * FROM remote_accounts WHERE id = :id") suspend fun get(id: String): RemoteAccountEntity?
    @Upsert suspend fun upsert(e: RemoteAccountEntity)
    @Query("DELETE FROM remote_accounts WHERE id = :id") suspend fun delete(id: String)
}

@Dao interface LibraryDao {
    @Query("SELECT * FROM library WHERE starred = 1") fun starred(): Flow<List<LibraryEntity>>
    @Query("SELECT * FROM library WHERE pinned = 1") fun pinned(): Flow<List<LibraryEntity>>
    @Query("SELECT * FROM library WHERE path = :path") suspend fun get(path: String): LibraryEntity?
    @Upsert suspend fun upsert(e: LibraryEntity)
    @Query("DELETE FROM library WHERE starred = 0 AND pinned = 0") suspend fun prune()
}
@Dao interface RecentDao {
    @Query("SELECT * FROM recents ORDER BY openedAt DESC LIMIT :limit") fun recent(limit: Int): Flow<List<RecentEntity>>
    @Upsert suspend fun upsert(e: RecentEntity)
    @Query("DELETE FROM recents WHERE path NOT IN (SELECT path FROM recents ORDER BY openedAt DESC LIMIT 200)") suspend fun trim()
}
@Dao interface TrashDao {
    @Query("SELECT * FROM trash ORDER BY deletedAt DESC") fun all(): Flow<List<TrashEntity>>
    @Query("SELECT * FROM trash WHERE deletedAt < :before") suspend fun olderThan(before: Long): List<TrashEntity>
    @Insert suspend fun insert(e: TrashEntity)
    @Query("DELETE FROM trash WHERE id = :id") suspend fun delete(id: String)
}
@Dao interface FolderPrefsDao {
    @Query("SELECT * FROM folder_prefs WHERE path = :path") fun observe(path: String): Flow<FolderPrefsEntity?>
    @Upsert suspend fun upsert(e: FolderPrefsEntity)
}

@Database(entities = [LibraryEntity::class, RecentEntity::class, TrashEntity::class, FolderPrefsEntity::class, RemoteAccountEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun recents(): RecentDao
    abstract fun trash(): TrashDao
    abstract fun folderPrefs(): FolderPrefsDao
    abstract fun remote(): RemoteAccountDao
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_accounts` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `username` TEXT NOT NULL, `passwordCipher` TEXT NOT NULL, `allowInsecure` INTEGER NOT NULL, PRIMARY KEY(`id`))")
    }
}

val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `remote_accounts` ADD COLUMN `protocol` TEXT NOT NULL DEFAULT 'WEBDAV'")
        db.execSQL("ALTER TABLE `remote_accounts` ADD COLUMN `share` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `remote_accounts` ADD COLUMN `domain` TEXT NOT NULL DEFAULT ''")
    }
}
