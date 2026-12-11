package kr.local.settlement

import android.content.Context
import java.io.File

/** Local preparation only: never inserts history or schedules SMTP. */
data class PreparedArchiveMail(
    val documents: List<Doc>, val rows: List<MailRow>, val settings: Settings,
    private val generated: List<Doc> = emptyList(), val warnings: List<String> = emptyList()
) {
    fun discard() {
        rows.forEach { File(it.eml).delete() }
        generated.forEach { File(it.path).delete() }
    }
}

class ArchiveMailPlanner(private val context: Context) {
    private fun profile(settings: Settings, recipient: String, title: String, messageMB: String): Settings {
        Mailer.address(recipient.trim())
        require(title.isNotBlank() && title.length <= 150 && '\r' !in title && '\n' !in title) { "메일 제목을 확인하세요." }
        val mb = messageMB.toLongOrNull() ?: error("전체 메시지 한도를 MB 정수로 입력하세요.")
        require(mb in 2..500) { "인코딩 후 메시지 한도는 2~500MB입니다." }
        require(SecretStore(context).read() != null) { "설정에서 네이버 계정을 먼저 저장하세요." }
        settings.seconds()
        return settings.copy(recipient=recipient.trim(),title=title,attachMB="10",fileMB="10",messageMB=messageMB)
    }
    private suspend fun prepare(files: List<Doc>, settings: Settings, generatedArchive: Boolean = false): Triple<List<MailRow>,Settings,List<String>> {
        val ordered = validatedArchives(files)
        val warnings=archiveSelectionWarnings(ordered)
        require(!generatedArchive || warnings.isEmpty()) { "생성한 압축파일 확인 실패: "+warnings.joinToString(" / ") }
        val extensions = (settings.policy().extensions + ordered.map { it.name.substringAfterLast('.').lowercase() }).sorted().joinToString(",")
        val next = settings.copy(approved=extensions)
        val rows = Mailer.prepare(context,ordered,next.policy(),false,next.recipient,next.title,next.job,next.seconds(),
            archiveNotice=if(warnings.isEmpty()) "" else "압축 조각 일부만 선택되었을 수 있습니다. 모든 조각을 받았는지 확인해 주세요.")
        // A final invariant on the exact MIME plan, before exposing an approval button.
        try {
            require(rows.all { parseDocs(it.attachments).sumOf { d -> d.size } <= ARCHIVE_MAIL_LIMIT }) { "첨부 합계 10MB 초과" }
            return Triple(rows,next,warnings)
        } catch(e: Exception) { rows.forEach { File(it.eml).delete() };throw e }
    }
    suspend fun fromExisting(files: List<Doc>, settings: Settings, recipient: String, title: String,
                             messageMB: String, approved: Boolean): PreparedArchiveMail {
        require(approved) { "ZIP 및 분할 형식의 수신기관 승인을 확인하세요." }
        val next = profile(settings,recipient,title,messageMB)
        val (rows,finalSettings,warnings) = prepare(files,next)
        return PreparedArchiveMail(validatedArchives(files),rows,finalSettings,warnings=warnings)
    }
    suspend fun fromZip(source: Doc, settings: Settings, recipient: String, title: String,
                        messageMB: String, encoding: String, splitArchive: Boolean, approved: Boolean,
                        progress: (String)->Unit = {}): PreparedArchiveMail {
        require(approved) { "ZIP 및 분할 형식의 수신기관 승인을 확인하세요." }
        val next = profile(settings,recipient,title,messageMB)
        require(File(source.path).isFile && hash(File(source.path)) == source.sha256) { "원본 ZIP 변경 또는 누락" }
        val limit = archivePartLimit(next.policy().messageLimit)
        progress("ZIP 분할 준비 · 첨부 합계 10MB · 조각 최대 ${limit} bytes")
        val parts = ArchivePacker(context).repack(source,limit,splitArchive,settings.policy(),encoding,progress)
        try {
            progress("압축 ${parts.size}개 완료 · 메일 구성 및 실제 MIME 크기 검사")
            val (rows,finalSettings,warnings) = prepare(parts,next,generatedArchive=true)
            return PreparedArchiveMail(listOf(source.copy(included=false,note="자동 메일 구성 원본 보존"))+parts,
                rows,finalSettings,parts,warnings)
        } catch (e: Exception) { parts.forEach { File(it.path).delete() };throw e }
    }
}
