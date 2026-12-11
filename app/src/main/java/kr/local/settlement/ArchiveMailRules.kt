package kr.local.settlement

const val ARCHIVE_MAIL_LIMIT = 10 * MB
fun isArchiveName(name: String): Boolean = name.endsWith(".zip",true) || Regex("(?i).*\\.z[0-9]{2,4}").matches(name)

/** Validate transport constraints only. Selection order and missing volumes never block mail. */
fun validatedArchives(files: List<Doc>): List<Doc> {
    require(files.isNotEmpty()) { "보낼 ZIP 또는 분할 압축 조각을 선택하세요." }
    require(files.all { isArchiveName(it.name) }) { "이 기능에는 ZIP·.z01 형식만 선택하세요." }
    require(files.all { it.size in 1..ARCHIVE_MAIL_LIMIT }) { "개별 조각이 10MB를 넘습니다. 원본 ZIP을 10MB 이하로 다시 분할하세요." }
    require(files.map { it.name.lowercase() }.toSet().size == files.size) { "이름이 같은 압축 조각이 있습니다." }
    return files.map { it.copy(included=true) }
}

/** Advisory reconstruction checks. Do not rename, reorder, remove, or block selected files. */
fun archiveSelectionWarnings(files: List<Doc>): List<String> {
    val warnings=mutableListOf<String>()
    files.groupBy { it.name.substringBeforeLast('.').lowercase() }.values.forEach { archive ->
        val master=archive.firstOrNull { it.name.endsWith(".zip",true) }
        val volumes=archive.filter { isArchiveName(it.name) && !it.name.endsWith(".zip",true) }
        val label=master?.name ?: archive.first().name.substringBeforeLast('.')
        val numbers=volumes.mapNotNull { it.name.substringAfterLast('.').drop(1).toIntOrNull() }.toSet()
        val missing=(1..(numbers.maxOrNull() ?: 0)).filter { it !in numbers }
        if (missing.isNotEmpty()) {
            val names=missing.take(6).joinToString(", ") { "z"+it.toString().padStart(2,'0') }
            warnings += label+": 선택 목록에 "+names+(if(missing.size>6) " 외 "+(missing.size-6)+"개" else "")+"가 없습니다. 이미 전달한 조각인지 확인하세요."
        }
        if (0 in numbers) warnings += label+": 0번 조각이 선택되어 있습니다. 원래 파일명을 확인하세요."
        if (master==null) warnings += label+": 마지막 .zip은 선택하지 않았습니다. 선택한 조각만 발송할 수 있습니다."
        else {
            runCatching { verifyArchiveEndRecords(archive) }.exceptionOrNull()?.let {
                warnings += (it.message ?: (label+": ZIP 구성 확인 불가"))+". 확인용 안내이며 전송은 가능합니다."
            }
        }
    }
    return warnings.distinct()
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
