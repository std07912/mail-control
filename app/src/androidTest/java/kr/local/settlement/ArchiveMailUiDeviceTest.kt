package kr.local.settlement

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.lingala.zip4j.io.outputstream.ZipOutputStream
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
    @Test fun selectedZipOpensMailReviewAndNeverSendsBeforeApproval() {
        val context=ui.activity
        val vm=ViewModelProvider(ui.activity)[MainViewModel::class.java]
        val store=SecretStore(context);val previous=store.read()
        val source=File(context.filesDir,"documents/mail-ui-${UUID.randomUUID()}.zip").apply{parentFile!!.mkdirs()}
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
            ui.onNodeWithText("전체 검토 후 발송 승인").performScrollTo().assertIsDisplayed()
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
