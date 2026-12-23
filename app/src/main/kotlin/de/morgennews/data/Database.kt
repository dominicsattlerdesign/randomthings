package de.morgennews.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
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
    /** Deutsche Fassung; nur bei fremdsprachigen Meldungen und erst nach dem Übersetzen gefüllt. */
    val titleDe: String? = null,
    val teaserDe: String? = null,
    @ColumnInfo(defaultValue = "0") val translationTries: Int = 0,
    @ColumnInfo(defaultValue = "0") val isOpinion: Boolean = false,
    /** Art und Lesezeit eines Beitrags in „Tiefgang“, soweit der Feed sie hergibt. */
    val kind: String? = null,
    val minutes: Int? = null,
    /** Wann die Meldung zum ersten Mal zu sehen war. */
    val seenAt: Long? = null,
    /** Wann der Nutzer sie zuletzt gemerkt hat. */
    val savedAt: Long? = null,
) {
    val isTranslated: Boolean get() = language != "de" && titleDe != null
    val shownTitle: String get() = titleDe ?: title
    val shownTeaser: String? get() = if (isTranslated) teaserDe else teaser
}

@Entity(tableName = "article_section", primaryKeys = ["articleId", "section"], indices = [Index("section")])
data class ArticleSection(val articleId: String, val section: String)

data class ArticleWithSections(
    @Embedded val article: Article,
    @Relation(parentColumn = "id", entityColumn = "articleId") val sections: List<ArticleSection>,
)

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

/** Mit „Das ist keine Good News“ entfernt. Bleibt erhalten, wenn die Meldung selbst gelöscht ist, denn der Filter lernt daraus. */
@Entity(tableName = "good_rejection")
data class GoodRejection(@PrimaryKey val articleId: String, val title: String, val teaser: String?, val source: String, val language: String, val rejectedAt: Long)

/** „Mehr davon“ oder „Weniger davon“. Bleibt auch erhalten, wenn die Meldung selbst gelöscht ist. */
@Entity(tableName = "vote")
data class StoryVote(@PrimaryKey val articleId: String, val title: String, val source: String, val section: String, val more: Boolean, val votedAt: Long)

/** Eine Stimme aus „Tiefgang“, der der Nutzer folgt oder die er stummgeschaltet hat (siehe [de.morgennews.core.Voice]). */
@Entity(tableName = "voice")
data class VoiceChoice(@PrimaryKey val id: String, val muted: Boolean)

/** Vom Nutzer hinzugefügte Quelle. */
@Entity(tableName = "own_source")
data class OwnSource(@PrimaryKey val url: String, val name: String, val language: String, val lean: String, val section: String, val isVideo: Boolean)

/** Der ganze Text eines geöffneten Artikels. Verschwindet zusammen mit der Meldung. */
@Entity(tableName = "article_text")
data class StoredText(
    @PrimaryKey val articleId: String,
    /** Absätze, siehe [de.morgennews.core.ArticleText.encode] */
    val text: String,
    val language: String,
    val partial: Boolean,
    val fetchedAt: Long,
    /** Deutsche Fassung mit denselben Absätzen, erst nach vollständiger Übersetzung gefüllt. */
    val german: String? = null,
)

/** Zuletzt geladener Stand von etwas, das keine Meldung ist: Wetter, NBA-Ergebnisse und Tabelle. */
@Entity(tableName = "snapshot")
data class Snapshot(@PrimaryKey val key: String, val text: String, val fetchedAt: Long)

@Dao
abstract class NewsDao {
    @Query("SELECT * FROM article WHERE link = :link LIMIT 1")
    abstract suspend fun byLink(link: String): Article?

    @Query("SELECT * FROM article_text WHERE articleId = :id")
    abstract suspend fun text(id: String): StoredText?

    @Upsert
    abstract suspend fun put(text: StoredText)

    @Query("SELECT * FROM snapshot WHERE `key` = :key")
    abstract fun snapshot(key: String): Flow<Snapshot?>

    @Upsert
    abstract suspend fun put(snapshot: Snapshot)

    @Query("DELETE FROM snapshot WHERE `key` = :key")
    abstract suspend fun dropSnapshot(key: String)

    @Query("DELETE FROM article_text WHERE articleId NOT IN (SELECT id FROM article)")
    abstract suspend fun deleteUnusedTexts()

    /** Alles, was angezeigt werden darf: Deutsches und Übersetztes. */
    @Transaction
    @Query("SELECT * FROM article WHERE (language = 'de' OR titleDe IS NOT NULL) AND id IN (SELECT articleId FROM article_section)")
    abstract fun readable(): Flow<List<ArticleWithSections>>

    /** Was noch übersetzt werden muss, die neuesten Meldungen jeder Quelle zuerst. */
    @Query(
        "SELECT * FROM article WHERE language != 'de' AND titleDe IS NULL AND translationTries < :maxTries " +
            "ORDER BY published DESC LIMIT :limit",
    )
    abstract suspend fun untranslated(maxTries: Int, limit: Int): List<Article>

    @Query("SELECT COUNT(*) FROM article WHERE language != 'de' AND titleDe IS NULL AND translationTries < :maxTries")
    abstract fun untranslatedCount(maxTries: Int): Flow<Int>

    @Query("SELECT section FROM article_section WHERE articleId = :id")
    abstract suspend fun sectionsOf(id: String): List<String>

    /** Nur speichern, wenn sich das Original in der Zwischenzeit nicht geändert hat. */
    @Query("UPDATE article SET titleDe = :titleDe, teaserDe = :teaserDe WHERE id = :id AND title = :title AND teaser IS :teaser")
    abstract suspend fun setTranslation(id: String, title: String, teaser: String?, titleDe: String, teaserDe: String?)

    @Query("UPDATE article SET translationTries = translationTries + 1 WHERE id = :id")
    abstract suspend fun countFailedTranslation(id: String)

    @Query("UPDATE article SET language = :language WHERE id = :id")
    abstract suspend fun setLanguage(id: String, language: String)

    @Query("SELECT * FROM article WHERE saved = 1 ORDER BY COALESCE(savedAt, published) DESC")
    abstract fun saved(): Flow<List<Article>>

    @Transaction
    @Query("SELECT * FROM article WHERE saved = 1")
    abstract fun savedWithSections(): Flow<List<ArticleWithSections>>

    @Query("UPDATE article SET saved = 1, savedAt = :at WHERE id = :id")
    abstract suspend fun save(id: String, at: Long)

    @Query("UPDATE article SET saved = 0 WHERE id = :id")
    abstract suspend fun unsave(id: String)

    @Query("UPDATE article SET seenAt = :now WHERE id IN (:ids) AND seenAt IS NULL")
    abstract suspend fun setSeen(ids: Collection<String>, now: Long)

    @Query("SELECT * FROM good_rejection ORDER BY rejectedAt DESC")
    abstract fun rejections(): Flow<List<GoodRejection>>

    @Upsert
    abstract suspend fun put(rejection: GoodRejection)

    @Query("DELETE FROM good_rejection WHERE articleId = :id")
    abstract suspend fun dropRejection(id: String)

    @Query("SELECT * FROM vote ORDER BY votedAt")
    abstract fun votes(): Flow<List<StoryVote>>

    @Upsert
    abstract suspend fun put(vote: StoryVote)

    @Query("DELETE FROM vote WHERE articleId = :id")
    abstract suspend fun dropVote(id: String)

    @Query("DELETE FROM vote")
    abstract suspend fun dropVotes()

    @Query("SELECT * FROM voice ORDER BY id")
    abstract fun voices(): Flow<List<VoiceChoice>>

    @Upsert
    abstract suspend fun put(voice: VoiceChoice)

    @Query("DELETE FROM voice WHERE id = :id")
    abstract suspend fun dropVoice(id: String)

    @Query("SELECT * FROM own_source ORDER BY name")
    abstract fun ownSources(): Flow<List<OwnSource>>

    @Upsert
    abstract suspend fun put(source: OwnSource)

    @Query("DELETE FROM own_source WHERE url = :url")
    protected abstract suspend fun dropOwnSource(url: String)

    @Query("DELETE FROM article_section WHERE articleId IN (SELECT id FROM article WHERE sourceUrl = :url)")
    protected abstract suspend fun dropSectionsOf(url: String)

    @Query("DELETE FROM feed_state WHERE url = :url")
    protected abstract suspend fun dropFeedState(url: String)

    /** Entfernt eine eigene Quelle samt ihren Meldungen. Gemerktes bleibt. */
    @Transaction
    open suspend fun removeOwnSource(url: String) {
        dropOwnSource(url)
        dropSectionsOf(url)
        dropFeedState(url)
        deleteUnused()
    }

    @Query("SELECT * FROM feed_state")
    abstract fun feedStates(): Flow<List<FeedState>>

    @Query("SELECT * FROM feed_state WHERE url = :url")
    abstract suspend fun feedState(url: String): FeedState?

    @Upsert
    abstract suspend fun put(state: FeedState)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertNew(articles: List<Article>)

    @Query(
        "UPDATE article SET " +
            // Geänderter Text wird neu übersetzt. SQLite rechnet hier überall mit den alten Werten.
            "titleDe = CASE WHEN title = :title AND teaser IS :teaser THEN titleDe END, " +
            "teaserDe = CASE WHEN title = :title AND teaser IS :teaser THEN teaserDe END, " +
            "translationTries = CASE WHEN title = :title AND teaser IS :teaser THEN translationTries ELSE 0 END, " +
            "title = :title, teaser = :teaser, imageUrl = COALESCE(:imageUrl, imageUrl), isOpinion = :isOpinion, kind = :kind, minutes = :minutes, author = COALESCE(:author, author), language = CASE WHEN language = 'de' THEN :language ELSE language END " +
            "WHERE id = :id AND sourceUrl = :sourceUrl",
    )
    abstract suspend fun refreshText(id: String, sourceUrl: String, title: String, teaser: String?, imageUrl: String?, isOpinion: Boolean, language: String, kind: String?, minutes: Int?, author: String?)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertSections(sections: List<ArticleSection>)

    /** Eine Meldung, die auch eine ausgeschaltete Quelle geliefert hat, gehört ab jetzt der anderen. */
    @Query("UPDATE article SET sourceUrl = :url, sourceName = :name WHERE id = :id AND sourceUrl IN (:from)")
    abstract suspend fun adopt(id: String, url: String, name: String, from: Collection<String>)

    /** Neue Meldungen einfügen, bekannte auffrischen. Gemerkt-Zeichen und Zeitpunkt bleiben erhalten. */
    @Transaction
    open suspend fun store(articles: List<Article>, sections: List<ArticleSection>) {
        insertNew(articles)
        for (a in articles) refreshText(a.id, a.sourceUrl, a.title, a.teaser, a.imageUrl, a.isOpinion, a.language, a.kind, a.minutes, a.author)
        insertSections(sections)
    }

    @Query("DELETE FROM article_section WHERE section = :section AND articleId IN (SELECT id FROM article WHERE published < :before)")
    abstract suspend fun dropOldFromSection(section: String, before: Long)

    @Query("DELETE FROM article WHERE saved = 0 AND id NOT IN (SELECT articleId FROM article_section)")
    abstract suspend fun deleteUnused()
}

@Database(
    entities = [Article::class, ArticleSection::class, FeedState::class, GoodRejection::class, VoiceChoice::class, OwnSource::class, StoryVote::class, StoredText::class, Snapshot::class],
    version = 6,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4, spec = NewsDatabase.ReloadFeeds::class), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6)],
)
abstract class NewsDatabase : RoomDatabase() {
    abstract fun dao(): NewsDao

    /** Alle Feeds einmal ganz laden, damit auch vorhandene Beiträge Art und Lesezeit bekommen. */
    class ReloadFeeds : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) = db.execSQL("UPDATE feed_state SET etag = NULL, lastModified = NULL")
    }

    companion object {
        fun open(context: Context): NewsDatabase =
            Room.databaseBuilder(context, NewsDatabase::class.java, "news.db").build()
    }
}
