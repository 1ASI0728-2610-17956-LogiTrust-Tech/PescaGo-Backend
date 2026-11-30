package pe.upc.pescagobackend.documentreview;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.documentreview.application.internal.files.DocumentContentTypeDetector;
import pe.upc.pescagobackend.documentreview.domain.exceptions.UnsupportedDocumentContentException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentContentTypeDetectorTest {

    @Test
    void detectsPdfJpegAndPng() {
        assertThat(DocumentContentTypeDetector.detect("%PDF-1.4 ...".getBytes())).isEqualTo("application/pdf");
        assertThat(DocumentContentTypeDetector.detect(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0})).isEqualTo("image/jpeg");
        assertThat(DocumentContentTypeDetector.detect(DocumentTestSupport.PNG_BYTES)).isEqualTo("image/png");
    }

    @Test
    void rejectsEverythingElse() {
        assertThatThrownBy(() -> DocumentContentTypeDetector.detect(DocumentTestSupport.EXE_BYTES))
                .isInstanceOf(UnsupportedDocumentContentException.class);
        assertThatThrownBy(() -> DocumentContentTypeDetector.detect("<html>".getBytes()))
                .isInstanceOf(UnsupportedDocumentContentException.class);
        assertThatThrownBy(() -> DocumentContentTypeDetector.detect(new byte[]{0x25}))
                .isInstanceOf(UnsupportedDocumentContentException.class);
        assertThatThrownBy(() -> DocumentContentTypeDetector.detect(null))
                .isInstanceOf(UnsupportedDocumentContentException.class);
    }
}
