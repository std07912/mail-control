package kr.local.settlement

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.io.outputstream.SplitOutputStream
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.ZipParameters
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ArchiveMailUiDeviceTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Test fun importingEqualContentVolumesPreservesEachPosition() {
        val context=ui.activity
        val vm=ViewModelProvider(ui.activity)[MainViewModel::class.java]
        ui.waitUntil(15000){!vm.busy.value}
        ui.runOnIdle{vm.newWork()};ui.waitUntil(15000){!vm.busy.value}
        val dir=File(context.filesDir,"documents/duplicate-volumes-${UUID.randomUUID()}").apply{mkdirs()}
        val master=File(dir,"동일조각.zip")
        try {
            ZipOutputStream(SplitOutputStream(master,MB),Charsets.UTF_8).use { zip->
                zip.putNextEntry(ZipParameters().apply {
                    fileNameInZip="더미.pdf";compressionMethod=CompressionMethod.STORE;entrySize=4200000
                })
                val bytes=ByteArray(65536){42};var remaining=4200000
                while(remaining>0){val n=minOf(remaining,bytes.size);zip.write(bytes,0,n);remaining-=n}
                zip.closeEntry()
            }
            val files=dir.listFiles()!!.toList()
            assertTrue("Fixture must contain equal bytes at different volume names",files.groupBy{hash(it)}.any{it.value.size>1})
            val uris=files.map{FileProvider.getUriForFile(context,"${context.packageName}.files",it)}
            ui.runOnIdle{vm.import(uris)}
            ui.waitUntil(20000){!vm.busy.value&&vm.docs.value.size==files.size}
            assertEquals(files.map{it.name}.toSet(),vm.docs.value.map{it.name}.toSet())
            verifyArchiveEndRecords(validatedArchives(vm.docs.value))
            assertTrue(vm.docs.value.all{File(it.path).exists()})
        } finally {
            ui.runOnIdle{vm.newWork()};ui.waitUntil(15000){!vm.busy.value}
            dir.deleteRecursively()
        }
    }
    @Test fun partialVolumeOpensWarningAndMailReviewWithoutSending() {
        val context=ui.activity
        val vm=ViewModelProvider(ui.activity)[MainViewModel::class.java]
        val store=SecretStore(context);val previous=store.read()
        val source=File(context.filesDir,"documents/mail-ui-${UUID.randomUUID()}.z05").apply{parentFile!!.mkdirs()}
        ZipOutputStream(source.outputStream(),Charsets.UTF_8).use{zip->
            zip.putNextEntry(ZipParameters().apply{fileNameInZip="검증.pdf"});zip.write(byteArrayOf(1,2,3,4));zip.closeEntry()
        }
        val extraPdf=File(context.filesDir,"documents/unrelated-${UUID.randomUUID()}.pdf").apply{writeBytes(byteArrayOf(7,8,9))}
        val dao=(context.applicationContext as SettlementApp).db.mails()
        val before=runBlocking{dao.all().size}
        try {
            ui.waitUntil(15000){!vm.busy.value}
            ui.runOnIdle{vm.newWork()};ui.waitUntil(15000){!vm.busy.value}
            ui.runOnIdle{vm.saveAccount("dummy@naver.com","dummy-test-only")};ui.waitUntil(15000){!vm.busy.value}
            val uri=FileProvider.getUriForFile(context,"${context.packageName}.files",source)
            val extraUri=FileProvider.getUriForFile(context,"${context.packageName}.files",extraPdf)
            ui.runOnIdle{vm.import(listOf(uri,extraUri))};ui.waitUntil(15000){!vm.busy.value&&vm.docs.value.size==2}
            val extraCopy=vm.docs.value.single{it.name==extraPdf.name}.path
            ui.onNodeWithText("파일").performClick()
            ui.onNodeWithText("선택 압축파일 자동 메일 구성 · 10MB").performScrollTo().performClick()
            ui.onNodeWithText("수신자 이메일").performTextReplacement("receiver@example.com")
            ui.onNodeWithText("메일 목록 자동 구성").assertIsNotEnabled()
            ui.onAllNodes(isToggleable()).onLast().performClick()
            ui.onNodeWithText("메일 목록 자동 구성").performClick()
            ui.waitUntil(20000){!vm.busy.value&&vm.draft.value.isNotEmpty()}
            ui.onNodeWithText("메일 구성").assertIsDisplayed()
            ui.onNodeWithText("압축 조각 확인사항").assertIsDisplayed()
            assertTrue(vm.archiveWarnings.value.isNotEmpty())
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("전체 검토 후 발송 승인"))
            ui.onNodeWithText("전체 검토 후 발송 승인").assertIsDisplayed()
            assertEquals("receiver@example.com",vm.draft.value.single().recipient)
            assertTrue(vm.draft.value.all{parseDocs(it.attachments).sumOf{d->d.size}<=10*MB})
            assertEquals(before,runBlocking{dao.all().size})
            assertTrue(source.exists())
            assertTrue(extraPdf.exists() && File(extraCopy).exists())
            assertTrue(vm.draft.value.flatMap{parseDocs(it.attachments)}.none{it.name==extraPdf.name})
        } finally {
            ui.runOnIdle{vm.newWork()};ui.waitUntil(15000){!vm.busy.value}
            source.delete();extraPdf.delete()
            if(previous==null)store.clear() else store.save(previous.first,previous.second)
        }
    }
}
