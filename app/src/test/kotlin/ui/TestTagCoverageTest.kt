package io.github.gloriouslegacy.ytdownloader.ui

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * prototype 화면 4개의 요소 id 가 app 소스에 testTag 문자열로 있는지(app/CLAUDE.md 규칙, 단위 테스트 작업 폴더 = app/).
 * 시스템 알림·토스트·목업 제어는 Compose 요소가 아니라 뺀다.
 */
class TestTagCoverageTest {
    private val screens = listOf("main", "history", "settings", "share-sheet")

    /** notif-* 시스템 알림, toast-* Toast·Snackbar(문구 키로 검사), mock-*·mk-* 목업 제어 패널. */
    private val excludedPrefixes = listOf("notif-", "toast-", "mock-", "mk-")

    private val excludedIds =
        mapOf(
            "btn-notif-stop" to "시스템 진행 알림의 [중지] 액션(Notifier 가 그림)",
            "phone" to "목업 휴대폰 프레임",
            "sheet-layer" to "목업 시트 감싸개(ShareActivity 창이 대신함)",
            "share-scrim" to "ModalBottomSheet 가 그리는 scrim",
            "history-url" to "기록 행에서 URL 줄을 뺐다(F19, 사용자 답 2026-12-07)",
        )

    /** 코드가 조립하는 태그: id → 그 태그를 만드는 소스 조각(리터럴이 없으니 조각으로 찾는다). */
    private val generated =
        mapOf(
            "set-max-n-error" to "\"\$tag-error\"",
            "set-subs-lang-error" to "\"\$tag-error\"",
        ) + listOf("best", "1080", "720", "480", "mp3", "audio", "flac").associate { "share-format-$it" to "\"share-\$it\"" }

    private fun ids(): Set<String> =
        screens
            .flatMap { name ->
                val html = File("../prototype/$name.html")
                assertTrue(html.isFile, "missing ${html.path}")
                ID.findAll(html.readText()).map { it.groupValues[1] }.toList()
            }.toSet()

    @Test
    fun everyPrototypeIdIsTestTag() {
        val source =
            File("src/main/kotlin")
                .walk()
                .filter { it.extension == "kt" }
                .joinToString("\n") { it.readText() }
        val checked = ids().filterNot { id -> id in excludedIds || excludedPrefixes.any(id::startsWith) }
        val missing = checked.filterNot { id -> "\"$id\"" in source || generated[id]?.let(source::contains) == true }
        assertTrue(checked.size > 100, "too few ids parsed: ${checked.size}")
        assertEquals(emptyList(), missing.sorted(), "prototype ids without testTag (checked ${checked.size})")
    }

    private companion object {
        val ID = Regex("""\bid="([^"]+)"""")
    }
}
