package kr.local.settlement

const val ARCHIVE_MAIL_LIMIT = 10 * MB
fun isArchiveName(name: String): Boolean = name.endsWith(".zip",true) || Regex("(?i).*\\.z[0-9]{2,4}").matches(name)

/** Validate every volume is selected and preserve source names; never deduplicate volumes by hash. */
fun validatedArchives(files: List<Doc>): List<Doc> {
    require(files.isNotEmpty()) { "보낼 ZIP 또는 분할 압축 조각을 선택하세요." }
    require(files.all { isArchiveName(it.name) }) { "이 기능에는 ZIP·.z01 형식만 선택하세요." }
    require(files.all { it.size in 1..ARCHIVE_MAIL_LIMIT }) { "개별 조각이 10MB를 넘습니다. 원본 ZIP을 10MB 이하로 다시 분할하세요." }
    require(files.map { it.name.lowercase() }.toSet().size == files.size) { "이름이 같은 압축 조각이 있습니다." }
    val groups = files.groupBy { it.name.substringBeforeLast('.').lowercase() }
    val ordered = mutableListOf<Doc>()
    groups.values.forEach { archive ->
        val master = archive.singleOrNull { it.name.endsWith(".zip",true) }
        val volumes = archive.filterNot { it.name.endsWith(".zip",true) }.sortedBy {
            it.name.substringAfterLast('.').drop(1).toInt()
        }
        require(master != null) { "${archive.first().name}: 마지막 .zip 파일도 함께 선택하세요." }
        volumes.forEachIndexed { index, volume ->
            val expected = "z"+(index+1).toString().padStart(2,'0')
            require(volume.name.substringAfterLast('.').lowercase() == expected) { "${master.name}: 분할 조각 ${expected}가 누락되었거나 순번이 잘못되었습니다." }
        }
        ordered += volumes
        ordered += master
    }
    return ordered.map { it.copy(included=true) }
}

/** Leave room for base64 line wrapping and headers before compressing; MIME is measured again. */
fun archivePartLimit(messageLimit: Long): Long {
    val name = "압축자료".repeat(40)+".z9999"
    var low = 1L; var high = ARCHIVE_MAIL_LIMIT; var best = 0L
    while (low <= high) {
        val middle=low+(high-low)/2
        if (estimatedMessage(listOf(Doc("estimate",name,"",middle,""))) <= messageLimit) { best=middle;low=middle+1 }
        else high=middle-1
    }
    require(best >= MB) { "전체 메시지 한도가 너무 작습니다. 설정을 확인하세요." }
    return best
}

/** EOCD declares the last disk index: detect a missing final volume, not just gaps in names. */
fun verifyArchiveEndRecords(files: List<Doc>) {
    files.groupBy { it.name.substringBeforeLast('.').lowercase() }.values.forEach { archive ->
        val master=archive.single { it.name.endsWith(".zip",true) }
        val selectedVolumes=archive.size-1
        java.io.RandomAccessFile(master.path,"r").use { input ->
            val length=input.length()
            require(length >= 22) { "${master.name}: ZIP 끝 레코드가 없습니다." }
            val tail=ByteArray(minOf(length,65557L).toInt())
            input.seek(length-tail.size);input.readFully(tail)
            fun u16(index:Int)=(tail[index].toInt() and 255) or ((tail[index+1].toInt() and 255) shl 8)
            val end=(tail.size-22 downTo 0).firstOrNull { i ->
                tail[i]==0x50.toByte() && tail[i+1]==0x4b.toByte() && tail[i+2]==5.toByte() && tail[i+3]==6.toByte() && i+22+u16(i+20)==tail.size
            } ?: error("${master.name}: 손상되었거나 지원하지 않는 ZIP입니다.")
            val lastDisk=u16(end+4)
            require(lastDisk != 65535) { "ZIP64 다중 디스크는 이 자동 구성에서 지원하지 않습니다." }
            require(lastDisk == selectedVolumes) { "${master.name}: 필요한 분할 조각 ${lastDisk}개, 선택 ${selectedVolumes}개입니다. 모든 조각을 추가하세요." }
        }
    }
}
