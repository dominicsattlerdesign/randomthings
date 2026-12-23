package de.morgennews

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.morgennews.core.Section
import de.morgennews.morning.Morning
import de.morgennews.ui.MorgenNewsRoot
import de.morgennews.ui.MorgenNewsTheme
import de.morgennews.ui.NewsViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: NewsViewModel by viewModels {
        viewModelFactory { initializer { (application as MorgenNewsApp).run { NewsViewModel(repository, translator, settings, morning) } } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openRequested(intent)
        setContent { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRequested(intent)
    }

    private fun openRequested(intent: Intent) {
        intent.getStringExtra(Morning.OPENS)?.let(Section::of)?.let(viewModel::open)
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshIfStale()
    }
}
