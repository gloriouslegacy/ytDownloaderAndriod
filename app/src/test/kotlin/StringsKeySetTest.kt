package io.github.gloriouslegacy.ytdownloader

import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// T11.1: values/ 와 values-ko/ 의 문자열 키 집합이 같다(단위 테스트 작업 폴더 = app/)
class StringsKeySetTest {
    private fun keys(dir: String): Set<String> {
        val files =
            File("src/main/res/$dir").listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty()
        assertTrue(files.isNotEmpty(), "no strings*.xml in $dir")
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        return files
            .flatMap { file ->
                val root = builder.parse(file).documentElement
                listOf("string", "plurals", "string-array").flatMap { tag ->
                    val nodes = root.getElementsByTagName(tag)
                    (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("name") }
                }
            }.toSet()
    }

    @Test
    fun koAndEnHaveSameKeys() {
        val en = keys("values")
        val ko = keys("values-ko")
        assertEquals(emptySet(), en - ko, "missing in values-ko")
        assertEquals(emptySet(), ko - en, "missing in values")
    }
}
