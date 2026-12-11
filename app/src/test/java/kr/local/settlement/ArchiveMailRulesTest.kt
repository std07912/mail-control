package kr.local.settlement

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ArchiveMailRulesTest {
    private fun doc(name:String,size:Long=MB)=Doc(name,name,"/dummy/$name",size,"same-hash")
    @Test fun attachmentLimitIsExactAndSmallerFilesCanShareOneMail() {
        val policy=Policy(attachmentLimit=10*MB,fileLimit=10*MB,messageLimit=14*MB,extensions=setOf("zip","z01"))
        assertEquals(1,Grouping.pack(listOf(doc("자료.z01",9*MB),doc("자료.zip",MB)),policy,false).size)
        assertThrows(IllegalArgumentException::class.java){validatedArchives(listOf(doc("큰파일.zip",10*MB+1)))}
        assertEquals(2,Grouping.pack(listOf(doc("가.zip",6*MB),doc("나.zip",6*MB)),policy,false).size)
    }
    @Test fun selectionOrderAndEqualHashesPreserveAllChosenParts() {
        val ordered=validatedArchives(listOf(doc("정산.zip"),doc("정산.z02"),doc("정산.z01")))
        assertEquals(listOf("정산.zip","정산.z02","정산.z01"),ordered.map{it.name})
        assertEquals(3,ordered.size)
    }
    @Test fun duplicateNamesAndWrongTypesAreStillBlocked() {
        val bad=listOf(listOf(doc("가.zip"),doc("가.ZIP")),listOf(doc("문서.pdf")))
        bad.forEach { files->assertThrows(IllegalArgumentException::class.java){validatedArchives(files)} }
    }
    @Test fun gapsAndMissingMasterAreWarningsRatherThanMailBlocks() {
        val names=listOf("자료.z09","자료.z02","자료.zip","자료.z01","자료.z04","자료.z03","자료.z06","자료.z07","자료.z08")
        val selected=names.map { doc(it) }
        assertEquals(names,validatedArchives(selected).map { it.name })
        assertTrue(archiveSelectionWarnings(selected).any { it.contains("z05") })
        assertEquals(listOf("자료.z05"),validatedArchives(listOf(doc("자료.z05"))).map { it.name })
        assertTrue(archiveSelectionWarnings(listOf(doc("자료.z05"))).isNotEmpty())
        assertEquals(2,validatedArchives(listOf(doc("가.z00"),doc("가.zip"))).size)
    }
    @Test fun mimeLimitCanReducePartSizeWithoutExceedingAttachmentLimit() {
        assertEquals(10*MB,archivePartLimit(14*MB))
        val limited=archivePartLimit(10*MB)
        assertTrue(limited < 8*MB)
        assertTrue(estimatedMessage(listOf(doc("압축자료".repeat(40)+".z9999",limited))) <= 10*MB)
    }
    @Test fun zipFooterDetectsMissingLastVolumeEvenWhenNamesAreContiguous() {
        val master=File.createTempFile("archive-mail-", ".zip")
        try {
            val end=ByteArray(22);end[0]=0x50;end[1]=0x4b;end[2]=5;end[3]=6;end[4]=2
            master.writeBytes(end)
            val zip=doc("가.zip") .copy(path=master.path,size=22)
            assertThrows(IllegalArgumentException::class.java){verifyArchiveEndRecords(listOf(doc("가.z01"),zip))}
            verifyArchiveEndRecords(listOf(doc("가.z01"),doc("가.z02"),zip))
        } finally { master.delete() }
    }
}
