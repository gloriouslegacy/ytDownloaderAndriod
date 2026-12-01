package io.github.gloriouslegacy.ytdownloader.fakes

import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.MediaSaver
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.port.WorkDir

/** TextStore 가짜: 메모리 맵. writeFailure 가 있으면 write 가 그 오류를 낸다(F8·F9 쓰기 실패). */
class FakeTextStore(
    val files: MutableMap<String, String> = mutableMapOf(),
) : TextStore {
    var writeFailure: IoError? = null
    val writes = mutableListOf<Pair<String, String>>()

    override suspend fun read(name: String): IoResult<String> = files[name]?.let { IoResult.Ok(it) } ?: IoResult.Err(IoError.NotFound, name)

    override suspend fun write(
        name: String,
        text: String,
    ): IoResult<Unit> {
        writeFailure?.let { return IoResult.Err(it, name) }
        writes += name to text
        files[name] = text
        return IoResult.Ok(Unit)
    }

    override suspend fun backup(name: String): IoResult<Unit> {
        val text = files.remove(name) ?: return IoResult.Err(IoError.NotFound, name)
        files["$name.bak"] = text
        return IoResult.Ok(Unit)
    }
}

/** WorkDir 가짜: 항목별 완성 파일·부분 파일 이름의 메모리 트리. 삭제 호출은 기록·journal 에 남긴다. */
class FakeWorkDir(
    private val root: String = "/work",
    private val journal: MutableList<String> = mutableListOf(),
) : WorkDir {
    private class Entry(
        val outputs: MutableList<String> = mutableListOf(),
        val partials: MutableList<String> = mutableListOf(),
    )

    private val tree = mutableMapOf<ItemId, Entry>()
    val deleted = mutableListOf<ItemId>()
    val clearedPartials = mutableListOf<ItemId>()
    var deleteAllCount = 0
        private set

    fun dirOf(id: ItemId) = "$root/${id.value}"

    /** 테스트가 yt-dlp 가 만든 파일을 흉내 낸다. 반환값은 절대 경로. */
    fun addOutput(
        id: ItemId,
        name: String,
    ): String = "${dirOf(id)}/$name".also { entry(id).outputs += it }

    fun addPartial(
        id: ItemId,
        name: String,
    ): String = "${dirOf(id)}/$name".also { entry(id).partials += it }

    fun partials(id: ItemId): List<String> = tree[id]?.partials.orEmpty()

    override suspend fun itemDir(id: ItemId): IoResult<String> {
        entry(id)
        return IoResult.Ok(dirOf(id))
    }

    override suspend fun clearPartials(id: ItemId): IoResult<Unit> {
        clearedPartials += id
        journal += "workdir.clearPartials ${id.value}"
        tree[id]?.partials?.clear()
        return IoResult.Ok(Unit)
    }

    override suspend fun delete(id: ItemId): IoResult<Unit> {
        deleted += id
        journal += "workdir.delete ${id.value}"
        tree.remove(id)
        return IoResult.Ok(Unit)
    }

    override suspend fun deleteAll(): IoResult<Unit> {
        deleteAllCount++
        journal += "workdir.deleteAll"
        tree.clear()
        return IoResult.Ok(Unit)
    }

    override suspend fun outputs(id: ItemId): IoResult<List<String>> = IoResult.Ok(tree[id]?.outputs?.toList().orEmpty())

    private fun entry(id: ItemId) = tree.getOrPut(id) { Entry() }
}

/** MediaSaver 가짜: 미리 채운 (rel,name) 집합, save 실패 주입, isAlive 표(D7). */
class FakeMediaSaver(
    val existing: MutableSet<Pair<String, String>> = mutableSetOf(),
) : MediaSaver {
    data class Saved(
        val file: String,
        val rel: String,
        val name: String,
        val mime: String,
        val uri: String,
    )

    var saveFailure: IoError? = null
    val saved = mutableListOf<Saved>()
    val alive = mutableMapOf<String, Boolean>()

    override suspend fun exists(
        rel: String,
        name: String,
    ): IoResult<Boolean> = IoResult.Ok(rel to name in existing)

    /** 저장한 파일은 그 uri, 미리 채운 파일은 `content://fake/existing/<name>`, 없으면 null. */
    override suspend fun find(
        rel: String,
        name: String,
    ): IoResult<String?> {
        if (rel to name !in existing) return IoResult.Ok(null)
        return IoResult.Ok(saved.lastOrNull { it.rel == rel && it.name == name }?.uri ?: "content://fake/existing/$name")
    }

    override suspend fun save(
        file: String,
        rel: String,
        name: String,
        mime: String,
    ): IoResult<String> {
        saveFailure?.let { return IoResult.Err(it, name) }
        val uri = "content://fake/${saved.size + 1}"
        saved += Saved(file, rel, name, mime, uri)
        existing += rel to name
        alive[uri] = true
        return IoResult.Ok(uri)
    }

    override suspend fun isAlive(uri: String): IoResult<Boolean> = IoResult.Ok(alive[uri] ?: false)
}
