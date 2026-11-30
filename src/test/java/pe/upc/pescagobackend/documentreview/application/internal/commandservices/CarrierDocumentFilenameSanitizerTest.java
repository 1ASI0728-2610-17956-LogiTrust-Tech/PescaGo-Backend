package pe.upc.pescagobackend.documentreview.application.internal.commandservices;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CarrierDocumentFilenameSanitizerTest {

    @Test
    void keepsOnlyTheBaseNameAndRemovesDangerousCharacters() {
        assertThat(CarrierDocumentCommandService.sanitizeFilename("C:\\Users\\ana\\SOAT 2026.pdf", "application/pdf"))
                .isEqualTo("SOAT 2026.pdf");
        assertThat(CarrierDocumentCommandService.sanitizeFilename("../../etc/passwd", "application/pdf"))
                .isEqualTo("passwd");
        assertThat(CarrierDocumentCommandService.sanitizeFilename("a\"b<c>.png", "image/png"))
                .isEqualTo("a_b_c_.png");
    }

    @Test
    void fallsBackWhenNameIsMissing() {
        assertThat(CarrierDocumentCommandService.sanitizeFilename(null, "image/jpeg")).isEqualTo("documento.jpg");
        assertThat(CarrierDocumentCommandService.sanitizeFilename("  ", "application/pdf")).isEqualTo("documento.pdf");
        assertThat(CarrierDocumentCommandService.sanitizeFilename("carpeta/", "image/png")).isEqualTo("documento.png");
    }

    @Test
    void truncatesVeryLongNamesKeepingTheExtension() {
        var longName = "x".repeat(400) + ".pdf";

        var sanitized = CarrierDocumentCommandService.sanitizeFilename(longName, "application/pdf");

        assertThat(sanitized).hasSize(255).endsWith(".pdf");
    }
}
