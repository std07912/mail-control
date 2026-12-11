package kr.local.settlement

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.internet.MimeUtility

@RunWith(AndroidJUnit4::class)
class ArchiveMailDeviceTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private fun fixture(size:Int):Doc {
        val dir=File(context.filesDir,"documents/mail-test-${UUID.randomUUID()}").apply{mkdirs()}
        val zip=File(dir,"한글정산_${UUID.randomUUID()}.zip")
        ZipOutputStream(zip.outputStream(),Charsets.UTF_8).use { output->
            output.putNextEntry(ZipParameters().apply{fileNameInZip="하위/증빙자료.pdf"})
            val random=java.util.Random(99);val buffer=ByteArray(65536);var remaining=size
            while(remaining>0){random.nextBytes(buffer);val n=minOf(remaining,buffer.size);output.write(buffer,0,n);remaining-=n}
            output.closeEntry()
        }
        return Doc(UUID.randomUUID().toString(),zip.name,zip.path,zip.length(),hash(zip))
    }
    @Test fun zipToTenMbMailPlanPreservesEveryVolumeWithoutSending()=runBlocking {
        val store=SecretStore(context);val previous=store.read();store.save("dummy@naver.com","dummy-test-only")
        val source=fixture(21200000)
        val dao=(context.applicationContext as SettlementApp).db.mails();val countBefore=dao.all().size
        var first:PreparedArchiveMail?=null;var second:PreparedArchiveMail?=null
        try {
            val settings=Settings(recipient="receiver@example.com",messageMB="14")
            first=ArchiveMailPlanner(context).fromZip(source,settings,settings.recipient,"정산 압축자료","14","AUTO",true,true)
            val plan=first!!;val parts=plan.documents.filter{it.included}
            assertTrue(parts.size>=3)
            assertTrue(parts.all{it.size<=10*MB && File(it.path).isFile})
            assertFalse(plan.documents.first().included)
            assertEquals(source.sha256,hash(File(source.path)))
            val actual=mutableListOf<String>()
            plan.rows.forEach { row->
                val docs=parseDocs(row.attachments)
                assertTrue(docs.sumOf{it.size}<=10*MB)
                assertEquals(File(row.eml).length(),row.messageBytes)
                assertTrue(row.messageBytes<=14*MB)
                File(row.eml).inputStream().use { input->
                    val mime=MimeMessage(Mailer.session(),input)
                    val body=mime.content as MimeMultipart
                    assertTrue(body.getBodyPart(0).content.toString().contains("모든 조각"))
                    for(i in 1 until body.count){
                        val part=body.getBodyPart(i);val name=MimeUtility.decodeText(part.fileName)
                        actual+=name
                        var bytes=0L
                        part.inputStream.use{stream->val b=ByteArray(65536);while(true){val n=stream.read(b);if(n<0)break;bytes+=n}}
                        assertEquals(docs.single{it.name==name}.size,bytes)
                    }
                }
            }
            assertEquals(parts.map{it.name},actual)
            assertEquals(countBefore,dao.all().size) // Preparation must not insert/schedule a send.
            second=ArchiveMailPlanner(context).fromExisting(parts.reversed(),settings,settings.recipient,"이미 분할된 자료","14",true)
            assertEquals(parts.reversed().map{it.name},second!!.rows.flatMap{parseDocs(it.attachments)}.map{it.name})
            second!!.discard();second=null
            assertTrue(parts.all{File(it.path).exists()}) // Provided volumes are never deleted on discard.
            val missing=parts.filterNot{it.name.endsWith(".z02")}
            val partial=ArchiveMailPlanner(context).fromExisting(missing,settings,settings.recipient,"선택 조각","14",true)
            try {
                assertTrue(partial.warnings.isNotEmpty())
                assertEquals(missing.map { it.name },partial.rows.flatMap { parseDocs(it.attachments) }.map { it.name })
                assertTrue(partial.rows.all { parseDocs(it.attachments).sumOf { d->d.size } <= 10*MB })
            } finally { partial.discard() }
            val volumeOnly=ArchiveMailPlanner(context).fromExisting(listOf(parts[1]),settings,settings.recipient,"한 조각","14",true)
            try {
                assertTrue(volumeOnly.warnings.isNotEmpty())
                assertEquals(listOf(parts[1].name),volumeOnly.rows.flatMap { parseDocs(it.attachments) }.map { it.name })
                assertEquals(countBefore,dao.all().size)
            } finally { volumeOnly.discard() }
        } finally {
            second?.discard();first?.discard();File(source.path).delete()
            if(previous==null)store.clear() else store.save(previous.first,previous.second)
        }
    }
    @Test fun independentZipFilesShareMailAndCancellationLeavesNoSend()=runBlocking {
        val store=SecretStore(context);val previous=store.read();store.save("dummy@naver.com","dummy-test-only")
        val sources=listOf(fixture(400000),fixture(500000));var plan:PreparedArchiveMail?=null
        try {
            val settings=Settings(recipient="receiver@example.com")
            plan=ArchiveMailPlanner(context).fromExisting(sources,settings,settings.recipient,"작은 ZIP 묶음","14",true)
            assertEquals(1,plan!!.rows.size)
            assertEquals(2,parseDocs(plan!!.rows.single().attachments).size)
            val job=Job()
            try {
                withContext(job){ArchiveMailPlanner(context).fromZip(sources[0],settings,settings.recipient,"취소","14","AUTO",true,true){if(it.startsWith("압축 "))job.cancel()}}
                fail("Cancellation required")
            } catch(_:CancellationException){}
            assertTrue(sources.all{File(it.path).exists() && hash(File(it.path))==it.sha256})
        } finally {
            plan?.discard();sources.forEach{File(it.path).delete()}
            if(previous==null)store.clear() else store.save(previous.first,previous.second)
        }
    }
}
