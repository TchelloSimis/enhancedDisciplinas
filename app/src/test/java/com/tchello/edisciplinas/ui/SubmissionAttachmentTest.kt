package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.auth.PreviewType
import com.tchello.edisciplinas.auth.SITE
import com.tchello.edisciplinas.moodle.SubmissionFile
import org.junit.Assert.*
import org.junit.Test

class SubmissionAttachmentTest {
    private fun kind(url: String) = SubmissionFile("foto.jpg", url, null, null, "feedback_files", null).previewKind()
    private val root = "$SITE/webservice/pluginfile.php/44/"

    @Test fun opensOnlyAuthorizedAssignmentFilesByUrlNotLabel() {
        for (area in listOf("combined", "download")) {
            assertEquals(PreviewType.PDF, kind("${root}assignfeedback_editpdf/$area/31/Lista%201.pdf"))
        }
        for (extension in listOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "bmp")) {
            assertEquals(PreviewType.IMAGE,
                kind("$SITE/pluginfile.php/44/assignfeedback_file/feedback_files/31/foto.$extension?forcedownload=1"))
        }
        assertEquals(PreviewType.IMAGE, kind("${root}assignfeedback_comments/feedback_files/31/grafico.png"))
        assertEquals(PreviewType.TEXT, kind("${root}assignsubmission_file/submission_files/11/nota.txt"))
        for (url in listOf("", "https://example.org/file.png", "${root}mod_forum/attachment/12/mapa.png",
            "${root}assignfeedback_file/feedback_files/31/arquivo.docx", "${root}assignfeedback_file/feedback_files/31/f.png?token=x",
            "${root}assignfeedback_editpdf/combined/31/foto.jpg")) assertNull(kind(url))
    }

    @Test fun fileSizesAreReadableInPortuguese() {
        assertEquals("0 B", submissionSize(0))
        assertEquals("1023 B", submissionSize(1023))
        assertEquals("1,5 KiB", submissionSize(1536))
        assertEquals("16 MiB", submissionSize(16L * 1024 * 1024))
    }
}
