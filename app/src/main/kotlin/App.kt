package io.github.gloriouslegacy.ytdownloader

import android.app.Application
import android.content.Context
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.platform.PlatformPorts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 프로세스당 1개(0001 D6 수동 DI). 엔진은 여기서 한 번 만들고 시작한다. */
class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.engine.start()
    }
}

/** 앱 스코프 하나에 엔진(뒤 발주의 ServiceController·Notifier 도 같은 스코프)을 묶는다. */
class AppContainer(
    context: Context,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val engine = Engine(PlatformPorts.create(context), PlatformPorts.paths(context), BuildConfig.VERSION_NAME, scope)
}
