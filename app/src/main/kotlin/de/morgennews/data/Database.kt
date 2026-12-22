package de.morgennews.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "article", indices = [Index("published")])
data class Article(
    /** Adresse ohne Anker und Zählparameter, damit dieselbe Meldung nur einmal gespeichert wird. */
    @PrimaryKey val id: String,
    val link: String,
    val title: String,
    val teaser: String?,
    val imageUrl: String?,
    val imageCredit: String?,
    val author: String?,
    val sourceName: String,
    val sourceUrl: String,
    val language: String,
    val videoId: String?,
    /** Millisekunden; ohne Datum im Feed der Zeitpunkt des ersten Abrufs. */
    val published: Long,
    val saved: Boolean = false,
)

@Entity(tableName = "article_section", primaryKeys = ["articleId", "section"], indices = [Index("section")])
data class ArticleSection(val articleId: String, val section: String)

@Entity(tableName = "feed_state")
data class FeedState(
    @PrimaryKey val url: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastAttempt: Long = 0,
    val lastSuccess: Long? = null,
    val itemCount: Int = 0,
    val error: String? = null,
)

@Dao
abstract class NewsDao {
    @Query(
        "SELECT a.* FROM article a JOIN article_section s ON s.articleId = a.id " +
            "WHERE s.section = :section AND a.published > :since ORDER BY a.published DESC LIMIT :limit",
    )
    abstract fun section(section: String, since: Long, limit: Int): Flow<List<Article>>

    @Query("SELECT * FROM article WHERE saved = 1 ORDER BY published DESC")
    abstract fun saved(): Flow<List<Article>>

    @Query("UPDATE article SET saved = :saved WHERE id = :id")
    abstract suspend fun setSaved(id: String, saved: Boolean)

    @Query("SELECT * FROM feed_state")
    abstract fun feedStates(): Flow<List<FeedState>>

    @Query("SELECT * FROM feed_state WHERE url = :url")
    abstract suspend fun feedState(url: String): FeedState?

    @Upsert
    abstract suspend fun put(state: FeedState)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertNew(articles: List<Article>)

    @Query(
        "UPDATE article SET title = :title, teaser = :teaser, imageUrl = COALESCE(:imageUrl, imageUrl) " +
            "WHERE id = :id AND sourceUrl = :sourceUrl",
    )
    abstract suspend fun refreshText(id: String, sourceUrl: String, title: String, teaser: String?, imageUrl: String?)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertSections(sections: List<ArticleSection>)

    /** Neue Meldungen einfügen, bekannte auffrischen. Gemerkt-Zeichen und Zeitpunkt bleiben erhalten. */
    @Transaction
    open suspend fun store(articles: List<Article>, sections: List<ArticleSection>) {
        insertNew(articles)
        for (a in articles) refreshText(a.id, a.sourceUrl, a.title, a.teaser, a.imageUrl)
        insertSections(sections)
    }

    @Query("DELETE FROM article_section WHERE section = :section AND articleId IN (SELECT id FROM article WHERE published < :before)")
    abstract suspend fun dropOldFromSection(section: String, before: Long)

    @Query("DELETE FROM article WHERE saved = 0 AND id NOT IN (SELECT articleId FROM article_section)")
    abstract suspend fun deleteUnused()
}

@Database(entities = [Article::class, ArticleSection::class, FeedState::class], version = 1)
abstract class NewsDatabase : RoomDatabase() {
    abstract fun dao(): NewsDao

    companion object {
        fun open(context: Context): NewsDatabase =
            Room.databaseBuilder(context, NewsDatabase::class.java, "news.db").build()
    }
}
