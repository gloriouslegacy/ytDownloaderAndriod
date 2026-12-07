package io.github.gloriouslegacy.ytdownloader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.gloriouslegacy.ytdownloader.system.EXTRA_TAB
import io.github.gloriouslegacy.ytdownloader.system.TAB_HISTORY
import io.github.gloriouslegacy.ytdownloader.ui.AppNav
import io.github.gloriouslegacy.ytdownloader.ui.theme.YtDownloaderTheme

/** 단일 Activity(D7). 알림 탭의 EXTRA_TAB=history 를 onCreate·onNewIntent 에서 읽어 기록 탭으로 보낸다. */
class MainActivity : ComponentActivity() {
    private var historyRequests by mutableIntStateOf(0)

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 회전 등 재생성 때는 원래 Intent 를 다시 읽지 않는다(사용자가 고른 탭은 rememberSaveable 이 지킴).
        if (savedInstanceState == null) readTab(intent)
        setContent {
            YtDownloaderTheme {
                // uiautomator dump 에서 testTag 가 resource-id 로 보이게(D7). 키보드 자리는 입력칸이 있는 설정 화면만 safeDrawing 으로 비운다(F16)
                Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    AppNav(historyRequests)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readTab(intent)
    }

    private fun readTab(intent: Intent) {
        if (intent.getStringExtra(EXTRA_TAB) == TAB_HISTORY) historyRequests++
    }
}
