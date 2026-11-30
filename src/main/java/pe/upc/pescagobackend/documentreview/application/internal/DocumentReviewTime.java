package pe.upc.pescagobackend.documentreview.application.internal;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Expiry dates are Peruvian calendar dates. Render runs in UTC, so "today" must be computed in Lima,
 * otherwise a SOAT would show as expired five hours early.
 */
public final class DocumentReviewTime {

    public static final ZoneId ZONE = ZoneId.of("America/Lima");

    private DocumentReviewTime() {
    }

    public static Clock clock() {
        return Clock.system(ZONE);
    }
}
