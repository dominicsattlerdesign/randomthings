package de.morgennews

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.morgennews.ui.MorgenNewsRoot
import de.morgennews.ui.MorgenNewsTheme
import de.morgennews.ui.NewsViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: NewsViewModel by viewModels {
        viewModelFactory { initializer { (application as MorgenNewsApp).run { NewsViewModel(repository, translator, settings) } } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshIfStale()
    }
}
