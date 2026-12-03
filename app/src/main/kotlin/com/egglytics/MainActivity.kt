package com.egglytics

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import com.egglytics.ui.EgglyticsApp
import com.egglytics.ui.egglyticsColors
import dagger.hilt.android.AndroidEntryPoint
import com.egglytics.data.repository.WriteConfirmations
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var confirmations: WriteConfirmations
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = egglyticsColors) { EgglyticsApp(confirmations) } }
    }
}
