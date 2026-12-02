package io.github.lillite.sevenzip

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import io.github.lillite.sevenzip.ui.App
import io.github.lillite.sevenzip.ui.SevenZipTheme

class MainActivity : AppCompatActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        model.refreshAccess()
        if (savedInstanceState == null) model.handleIntent(intent)
        setContent {
            SevenZipTheme {
                App(model)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refreshAccess()
    }
}
