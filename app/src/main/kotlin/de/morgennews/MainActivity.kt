package de.morgennews

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.morgennews.core.Section
import de.morgennews.core.WidgetContent
import de.morgennews.morning.Morning
import de.morgennews.ui.MorgenNewsRoot
import de.morgennews.ui.MorgenNewsTheme
import de.morgennews.ui.NewsViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: NewsViewModel by viewModels {
        viewModelFactory { initializer { (application as MorgenNewsApp).run { NewsViewModel(repository, translator, settings, morning) } } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openRequested(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val settings = (application as MorgenNewsApp).settings
                combine(viewModel.edition.filterNotNull(), viewModel.lastUpdate.filterNotNull()) { shown, updated -> WidgetContent.of(shown.edition, updated) }
                    .distinctUntilChanged().collect(settings::setWidget)
            }
        }
        setContent { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openRequested(intent)
    }

    private fun openRequested(intent: Intent) {
        intent.getStringExtra(Morning.OPENS)?.let(Section::of)?.let(viewModel::open)
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshIfStale()
    }

    override fun onStop() {
        super.onStop()
        // Wer etwas umstellt und sofort zum Startbildschirm geht, soll es dort schon sehen.
        (application as MorgenNewsApp).run { scope.launch { morning.updateWidget() } }
    }
}
