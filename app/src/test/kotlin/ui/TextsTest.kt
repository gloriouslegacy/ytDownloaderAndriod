package io.github.gloriouslegacy.ytdownloader.ui

import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateFailure
import io.github.gloriouslegacy.ytdownloader.engine.UpdateFailure
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// F11: core 의 사용자에게 보이는 코드 전부가 values/strings.xml 의 키로 이어지고 포맷 인자 수가 맞다(작업 폴더 = app/)
class TextsTest {
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }

    private val en: Map<String, String> by lazy {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val nodes = builder.parse(File("src/main/res/values/strings.xml")).documentElement.getElementsByTagName("string")
        (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
    }

    private fun assertMapped(
        code: Any,
        text: TextRes,
    ) {
        val name = assertNotNull(names[text.id], "$code: id is not an R.string")
        val value = assertNotNull(en[name], "$code: $name missing in values/strings.xml")
        val placeholders = Regex("""%(\d+)\$""").findAll(value).map { it.groupValues[1] }.toSet()
        assertEquals(placeholders.size, text.args.size, "$code: $name argument count")
    }

    private fun assertMapped(
        code: Any,
        id: Int,
    ) = assertMapped(code, TextRes(id))

    /** sealed 하위형 표본이 빠지지 않았는지(새 하위형이 생기면 실패). */
    private fun assertAllSubtypes(
        type: Class<*>,
        samples: List<Any>,
    ) {
        val subtypes = type.declaredClasses.filter { type.isAssignableFrom(it) }.toSet()
        assertEquals(subtypes, samples.map { it.javaClass }.toSet())
    }

    @Test
    fun everyCodeHasString() {
        val reasons =
            listOf(
                FailureReason.Unavailable("Video unavailable"),
                FailureReason.LoginRequired,
                FailureReason.NoSpace,
                FailureReason.Postprocess,
                FailureReason.ToolMissing,
                FailureReason.SaveFailed,
                FailureReason.SystemLimit,
                FailureReason.Partial(failed = 2, total = 5),
                FailureReason.Raw("boom"),
            )
        assertAllSubtypes(FailureReason::class.java, reasons)
        reasons.forEach { assertMapped(it, Texts.reason(it)) }

        val location = Location("Movies/ytDownloader/a.mp4", null)
        val specs =
            listOf(
                NotificationSpec.Progress("t", 42.0, 1),
                NotificationSpec.Progress("t", null, 0),
                NotificationSpec.Done("t", location),
                NotificationSpec.Failed("t"),
                NotificationSpec.Drained(done = 1, failed = 2),
            )
        assertAllSubtypes(NotificationSpec::class.java, specs)
        specs.forEach { assertMapped(it, Texts.notification(it)) }

        IntakeWarning.entries.forEach { assertMapped(it, Texts.warning(it, 3)) }
        ToolFailure.entries.forEach { assertMapped(it, Texts.toolFailure(it)) }
        UpdateFailure.entries.forEach { assertMapped(it, Texts.updateFailure(it)) }
        AppUpdateFailure.entries.forEach { assertMapped(it, Texts.appUpdateFailure(it)) }
        Format.entries.forEach { assertMapped(it, Texts.format(it)) }
        Stage.entries.forEach { assertMapped(it, Texts.stage(it)) }
        SettingsError.entries.forEach { assertMapped(it, Texts.settingsError(it)) }
        listOf(true, false).forEach { assertMapped("newVersion banner=$it", Texts.newVersion("v1.2.0", it)) }
    }

    @Test
    fun argumentsFollowSpecWording() {
        assertEquals(listOf<Any>(5, 2), Texts.reason(FailureReason.Partial(failed = 2, total = 5)).args)
        assertEquals(listOf<Any>("t", 42), Texts.notification(NotificationSpec.Progress("t", 42.9, 0)).args)
        assertEquals(listOf<Any>("1.2.0"), Texts.newVersion("v1.2.0", banner = true).args)
    }
}
