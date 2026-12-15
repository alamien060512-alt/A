package app.kiln.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val folder: String = "",
    /** Comma-separated. */
    val tags: String = "",
    /** Null = use the default from settings. */
    val systemPrompt: String? = null,
    /** "local:<file name>" or "provider:<provider id>". Null = whatever is loaded. */
    val modelRef: String? = null,
    val activeLeafId: String? = null,
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(entity = ConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId"), Index("parentId")],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    /** Messages form a tree: edits and regenerations create siblings (branches). */
    val parentId: String?,
    val role: String,
    val content: String,
    val createdAt: Long,
    /** Local, Lan or Cloud; null for user/system messages. */
    val location: String? = null,
    val modelLabel: String? = null,
    val promptTokens: Long? = null,
    val generatedTokens: Long? = null,
    val tokensPerSecond: Double? = null,
    val finishReason: String? = null,
    val error: String? = null,
)

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** "lan" or "cloud": decides which processing mode allows it. */
    val location: String,
    val baseUrl: String,
    val model: String,
    val enabled: Boolean = true,
    val supportsImages: Boolean = false,
    val dailyRequestLimit: Int = 0,
    val dailyTokenLimit: Long = 0,
    val createdAt: Long,
)

@Entity(tableName = "usage", primaryKeys = ["day", "providerId"])
data class UsageEntity(
    /** yyyy-MM-dd, local time. */
    val day: String,
    /** "local" for on-device inference. */
    val providerId: String,
    val requests: Int,
    val promptTokens: Long,
    val completionTokens: Long,
    /** True when token counts were estimated rather than reported by the provider. */
    val estimated: Boolean,
)

@Entity(tableName = "benchmarks")
data class BenchmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val modelFile: String,
    val at: Long,
    val threads: Int,
    val ppTokens: Int,
    val tgTokens: Int,
    val ppTps: Double,
    val tgTps: Double,
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, updatedAt DESC")
    fun conversations(): Flow<List<ConversationEntity>>

    @Query("""SELECT * FROM conversations WHERE title LIKE '%' || :q || '%' OR tags LIKE '%' || :q || '%' OR folder LIKE '%' || :q || '%'
        OR id IN (SELECT conversationId FROM messages WHERE content LIKE '%' || :q || '%')
        ORDER BY pinned DESC, updatedAt DESC""")
    fun search(q: String): Flow<List<ConversationEntity>>

    /** A chat nobody has written in yet, so "New chat" can reuse it instead of piling up blanks. */
    @Query("SELECT * FROM conversations WHERE title = 'New chat' AND NOT EXISTS (SELECT 1 FROM messages WHERE messages.conversationId = conversations.id) ORDER BY updatedAt DESC LIMIT 1")
    suspend fun emptyConversation(): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun conversation(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): ConversationEntity?

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY createdAt")
    fun messages(id: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY createdAt")
    suspend fun getMessages(id: String): List<MessageEntity>

    @Upsert suspend fun upsert(c: ConversationEntity)
    @Upsert suspend fun upsert(m: MessageEntity)
    @Update suspend fun update(m: MessageEntity)

    @Query("UPDATE messages SET content = :content WHERE id = :id")
    suspend fun setContent(id: String, content: String)

    @Query("DELETE FROM conversations WHERE id = :id") suspend fun deleteConversation(id: String)
    @Query("DELETE FROM conversations") suspend fun deleteAll()

    @Transaction
    suspend fun importConversation(c: ConversationEntity, msgs: List<MessageEntity>) {
        upsert(c); msgs.forEach { upsert(it) }
    }
}

@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY createdAt") fun providers(): Flow<List<ProviderEntity>>
    @Query("SELECT * FROM providers WHERE id = :id") suspend fun get(id: String): ProviderEntity?
    @Upsert suspend fun upsert(p: ProviderEntity)
    @Query("DELETE FROM providers WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface UsageDao {
    @Query("SELECT * FROM usage ORDER BY day DESC") fun all(): Flow<List<UsageEntity>>
    @Query("SELECT * FROM usage WHERE day = :day AND providerId = :provider") suspend fun get(day: String, provider: String): UsageEntity?
    @Upsert suspend fun upsert(u: UsageEntity)
    @Query("SELECT * FROM benchmarks ORDER BY at DESC LIMIT 50") fun benchmarks(): Flow<List<BenchmarkEntity>>
    @Insert suspend fun insert(b: BenchmarkEntity)
}

@Database(
    entities = [ConversationEntity::class, MessageEntity::class, ProviderEntity::class, UsageEntity::class, BenchmarkEntity::class],
    version = 1, exportSchema = false,
)
abstract class KilnDb : RoomDatabase() {
    abstract fun chat(): ChatDao
    abstract fun providers(): ProviderDao
    abstract fun usage(): UsageDao

    companion object {
        fun open(context: Context, persistent: Boolean): KilnDb =
            (if (persistent) Room.databaseBuilder(context, KilnDb::class.java, "kiln.db")
            else Room.inMemoryDatabaseBuilder(context, KilnDb::class.java)).build()
    }
}
