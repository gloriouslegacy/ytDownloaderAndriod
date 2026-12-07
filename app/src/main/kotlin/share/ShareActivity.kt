package io.github.gloriouslegacy.ytdownloader.share

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.MainActivity
import io.github.gloriouslegacy.ytdownloader.ui.resolve
import io.github.gloriouslegacy.ytdownloader.ui.theme.YtDownloaderTheme
import kotlinx.coroutines.launch

/** F4 ACTION_SEND text/plain 진입점. 반투명 창 위에 시트만 그린다. 회전해도 VM 이 공유 텍스트·고른 포맷을 지킨다. */
class ShareActivity : ComponentActivity() {
    private val vm: ShareViewModel by viewModels {
        viewModelFactory {
            initializer {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                ShareViewModel((application as App).container.engine, text)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 뒤 앱이 상태바 자리까지 비치게(F18). 옛 반투명 테마에는 이 플래그가 없어 시스템이 상태바를 검게 칠한다.
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { vm.effects.collect(::handle) } }
        setContent { YtDownloaderTheme { ShareRoute(vm, onCancel = ::finish, onOpenApp = ::openApp) } }
    }

    private fun handle(effect: ShareEffect) {
        when (effect) {
            // finish 뒤에도 보이게 앱 Context 로 띄운다
            is ShareEffect.Toast -> Toast.makeText(applicationContext, effect.text.resolve(resources), Toast.LENGTH_SHORT).show()
            ShareEffect.Finish -> finish()
        }
    }

    /** 도구 준비 실패 → 메인 화면에서 [재시도](F1). 공유 태스크와 따로 앱 태스크로 연다. */
    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
