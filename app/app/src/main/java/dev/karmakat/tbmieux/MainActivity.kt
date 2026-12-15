package dev.karmakat.tbmieux

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.karmakat.tbmieux.ui.home.HomeScreen
import dev.karmakat.tbmieux.ui.home.HomeViewModel
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TBMieuxTheme {
                val container = (application as TbmieuxApplication).container
                val viewModel: HomeViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { HomeViewModel(container.referentielRepository) }
                    },
                )
                HomeScreen(viewModel)
            }
        }
    }
}
