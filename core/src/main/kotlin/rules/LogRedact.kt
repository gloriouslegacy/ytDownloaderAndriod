package io.github.gloriouslegacy.ytdownloader.rules

/** F14 로그 가림. 빌드 종류와 무관하게 적용한다. */
object LogRedact {
    /** 마지막 조각의 파일 이름을 `***` 로 가리고 폴더와 확장자(마지막 점 뒤)만 남긴다. 파일 이름이 없으면(빈 값·끝 `/`) 그대로. */
    fun path(value: String): String {
        val folder = value.substring(0, value.lastIndexOf('/') + 1)
        val name = value.substring(folder.length)
        if (name.isEmpty()) return value
        val dot = name.lastIndexOf('.')
        return folder + "***" + if (dot < 0) "" else name.substring(dot)
    }
}
