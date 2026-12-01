package io.github.gloriouslegacy.ytdownloader

import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import java.io.FileOutputStream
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
        runIo(logger, fields(name, "read")) { String(Files.readAllBytes(dir.resolve(name)), Charsets.UTF_8) }

    override suspend fun write(
        name: String,
        text: String,
    ): IoResult<Unit> =
        runIo(logger, fields(name, "write")) {
            val tmp = Files.createTempFile(dir, "$name.", ".tmp")
            try {
                FileOutputStream(tmp.toFile()).use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                Files.move(tmp, dir.resolve(name), ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(tmp)
            }
        }

    /** name → `<name>.bak`(기존 .bak 은 덮어씀). name 이 없으면 Err(NotFound). */
    override suspend fun backup(name: String): IoResult<Unit> =
        runIo(logger, fields(name, "backup")) {
            val src = dir.resolve(name)
            if (Files.notExists(src)) throw NoSuchFileException(src.toString())
            Files.move(src, dir.resolve("$name.bak"), REPLACE_EXISTING, ATOMIC_MOVE)
        }

    private fun fields(
        name: String,
        action: String,
    ): Map<String, Any?> = mapOf("op" to "store", "name" to name, "action" to action)
}
