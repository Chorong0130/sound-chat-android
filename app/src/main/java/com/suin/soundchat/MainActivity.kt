package com.suin.soundchat

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.suin.soundchat.core.SoundChatController
import com.suin.soundchat.ui.SoundChatScreen
import com.suin.soundchat.ui.SoundChatTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(
                Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.dark(
                Color.TRANSPARENT
            )
        )

        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        setContent {
            val controller = remember {
                SoundChatController(applicationContext)
            }

            DisposableEffect(controller) {
                onDispose {
                    controller.release()
                }
            }

            SoundChatTheme {
                SoundChatScreen(controller)
            }
        }
    }
}
