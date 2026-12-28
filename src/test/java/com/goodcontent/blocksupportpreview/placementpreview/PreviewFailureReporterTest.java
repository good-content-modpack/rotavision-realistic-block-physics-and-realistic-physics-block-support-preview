package com.goodcontent.blocksupportpreview.placementpreview;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PreviewFailureReporterTest {
    @Test void includesOriginalCauseButDoesNotFloodOnRetries() {
        var seen = new ArrayList<Throwable>();
        var reporter = new PreviewFailureReporter(seen::add);
        var first = new IllegalStateException("read-only", new UnsupportedOperationException());
        var distinct = new IllegalStateException("other", new IllegalArgumentException());
        reporter.report(first);
        for (int i = 0; i < 500; i++) reporter.report(new IllegalStateException(new UnsupportedOperationException()));
        reporter.report(distinct);
        assertEquals(List.of(first, distinct), seen);
    }

    @Test void unavailableDiagnosticSinkDoesNotBreakPreviewFallback() {
        var reporter = new PreviewFailureReporter(failure -> { throw new IllegalStateException("sink down"); });
        assertDoesNotThrow(() -> reporter.report(new LinkageError("optional provider")));
    }
}
