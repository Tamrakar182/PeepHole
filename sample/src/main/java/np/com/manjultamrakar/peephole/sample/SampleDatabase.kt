package np.com.manjultamrakar.peephole.sample

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "users")
data class User(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val email: String?,
    /** JSON, to try the IDE's JSON viewer and copy actions. */
    val settings: String,
    val score: Double,
    @ColumnInfo(defaultValue = "1") val active: Boolean,
    val avatar: ByteArray?,
)

@Entity(
    tableName = "posts",
    foreignKeys = [ForeignKey(User::class, ["id"], ["user_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("user_id")],
)
data class Post(
    @PrimaryKey val slug: String,
    @ColumnInfo(name = "user_id") val userId: Long,
    val title: String,
    val tags: String,
)

@Dao
interface UserDao {
    @Query("SELECT * FROM users ORDER BY id")
    fun observeAll(): Flow<List<User>>

    @Query("SELECT COUNT(*) FROM users")
    suspend fun count(): Int

    @Insert
    suspend fun insert(user: User): Long

    @Insert
    suspend fun insert(post: Post)
}

@Database(entities = [User::class, Post::class], version = 1, exportSchema = false)
abstract class SampleDatabase : RoomDatabase() {
    abstract fun users(): UserDao

    companion object {
        fun create(context: Context): SampleDatabase =
            Room.databaseBuilder(context, SampleDatabase::class.java, "sample.db").build()

        fun randomUser(i: Int = (100..999).random()) = User(
            name = listOf("Asha", "Bikram", "Chen", "Dina", "Emil")[i % 5] + " $i",
            email = if (i % 4 == 3) null else "user$i@example.com",
            settings = """{"theme":"${if (i % 2 == 0) "dark" else "light"}","fontScale":1.0,"notifications":{"email":true,"push":${i % 3 == 0}},"pinned":[$i,${i + 1}]}""",
            score = i * 1.25,
            active = i % 3 != 0,
            avatar = if (i % 2 == 0) ByteArray(24) { (it * i).toByte() } else null,
        )

        suspend fun seed(context: Context, db: SampleDatabase) {
            if (db.users().count() == 0) {
                repeat(150) { i ->
                    val id = db.users().insert(randomUser(i))
                    if (i < 40) db.users().insert(Post("post-$i", id, "Post number $i", """["tag$i","sample"]"""))
                }
            }
            // A database without Room: the IDE finds it by itself.
            context.openOrCreateDatabase("plain.db", Context.MODE_PRIVATE, null).use { plain: SQLiteDatabase ->
                plain.execSQL("CREATE TABLE IF NOT EXISTS kv (key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID")
                plain.execSQL("INSERT OR IGNORE INTO kv VALUES ('config', '{\"retries\":3}'), ('greeting', 'hello')")
            }
        }
    }
}
