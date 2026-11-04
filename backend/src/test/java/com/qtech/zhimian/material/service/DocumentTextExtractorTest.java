package com.qtech.zhimian.material.service;

import com.qtech.zhimian.common.exception.BusinessException;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentTextExtractorTest {

    private final DocumentTextExtractor extractor = new DocumentTextExtractor();

    @Test
    void extractsTextFromAnInMemoryPdf() throws Exception {
        String expected = "Candidate has Java and Spring Boot experience.";
        byte[] pdf = createPdf(expected);

        String text = extractor.extract(new MockMultipartFile("file", "resume.pdf", "application/pdf", pdf));

        assertTrue(text.contains(expected));
    }

    @Test
    void rejectsPdfWithoutExtractableText() throws Exception {
        byte[] pdf = createPdf(null);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> extractor.extract(new MockMultipartFile("file", "blank.pdf", "application/pdf", pdf)));

        assertEquals("PDF 未包含足够的可提取文本", exception.getMessage());
    }

    private byte[] createPdf(String text) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            if (text != null) {
                try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    stream.newLineAtOffset(72, 720);
                    stream.showText(text);
                    stream.endText();
                }
            }
            document.save(output);
            return output.toByteArray();
        }
    }
}
