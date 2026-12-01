package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * TextStore(F8·F9·D2): dir(filesDir) 아래 UTF-8 텍스트 파일.
 * 쓰기는 같은 폴더 임시 파일 → fsync → ATOMIC_MOVE 라 실패해도 기존 파일이 반쯤 바뀌지 않는다.
 */
internal class FileTextStore(
    dir: String,
    private val logger: Logger,
) : TextStore {
    private val dir: Path = Paths.get(dir)

    override suspend fun read(name: String): IoResult<String> =
        runIo(logger, fields(name, "read")) { String(Files.readAllBytes(pathOf(name)), Charsets.UTF_8) }

    override suspend fun write(
        name: String,
        text: String,
    ): IoResult<Unit> =
        runIo(logger, fields(name, "write")) {
            val target = pathOf(name)
            val tmp = Files.createTempFile(dir, "$name.", ".tmp")
            try {
                FileOutputStream(tmp.toFile()).use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                // rename 뒤 부모 폴더 fsync 는 하지 않는다(설정·기록 수준에서 허용: 전원 차단 시 직전 내용으로 돌아갈 수 있음).
                Files.move(tmp, target, ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(tmp)
            }
        }

    /** name → `<name>.bak`(기존 .bak 은 덮어씀). name 이 없으면 Err(NotFound). */
    override suspend fun backup(name: String): IoResult<Unit> =
        runIo(logger, fields(name, "backup")) {
            val src = pathOf(name)
            if (Files.notExists(src)) throw NoSuchFileException(src.toString())
            Files.move(src, dir.resolve("$name.bak"), REPLACE_EXISTING, ATOMIC_MOVE)
        }

    /** dir 바로 아래 파일 이름만 받는다(경로 구분자·NUL·`.`·`..` 거부). 위반이면 IOException → runIo 가 Err(Io). */
    private fun pathOf(name: String): Path {
        val valid =
            name.isNotEmpty() &&
                name.none { it == '/' || it == '\\' || it == '\u0000' } &&
                name != "." &&
                name != ".." &&
                Paths.get(name).fileName.toString() == name
        if (!valid) throw IOException("invalid store name")
        return dir.resolve(name)
    }

    private fun fields(
        name: String,
        action: String,
    ): Map<String, Any?> = mapOf("op" to "store", "name" to name, "action" to action)
}
