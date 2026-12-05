package io.github.gloriouslegacy.ytdownloader

import android.app.Application
import android.content.Context
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.platform.PlatformPorts
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.service.AndroidServiceStarter
import io.github.gloriouslegacy.ytdownloader.service.Notifier
import io.github.gloriouslegacy.ytdownloader.service.ServiceController
import io.github.gloriouslegacy.ytdownloader.system.Opener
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
        // 알림 구독을 엔진 시작보다 먼저(SharedFlow 는 지난 값을 다시 주지 않는다)
        container.notifier.start(container.scope)
        container.serviceController.start(container.scope)
        container.engine.start()
    }
}

/** 앱 스코프 하나에 엔진(뒤 발주의 ServiceController·Notifier 도 같은 스코프)을 묶는다. */
class AppContainer(
    context: Context,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ports = PlatformPorts.create(context, if (BuildConfig.DEBUG) LogLevel.Debug else LogLevel.Info)

    /** 화면(ViewModel·Composable)이 엔진 밖 실패를 남기는 로거. */
    val logger: Logger get() = ports.logger
    val engine = Engine(ports, PlatformPorts.paths(context), BuildConfig.VERSION_NAME, scope)

    /** 화면·알림이 함께 쓰는 Intent 실행기(system/Opener). */
    val opener = Opener(ports.logger)

    /** F10·D8: 앱 스코프에서 알림 전달·서비스 시작/종료(App.onCreate 가 start). */
    val notifier = Notifier(context, engine, opener, ports.logger)
    val serviceController = ServiceController(engine.serviceNeeded, AndroidServiceStarter(context), ports.logger)
}
