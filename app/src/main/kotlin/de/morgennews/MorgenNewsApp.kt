package de.morgennews

import android.app.Application
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository

class MorgenNewsApp : Application() {
    val repository: NewsRepository by lazy { NewsRepository(NewsDatabase.open(this).dao(), FeedClient()) }
}
