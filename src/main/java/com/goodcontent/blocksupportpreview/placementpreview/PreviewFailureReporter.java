package com.goodcontent.blocksupportpreview.placementpreview;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Bound diagnostics from repeatedly queried optional physics code. */
final class PreviewFailureReporter {
    private record Kind(Class<?> exception, Class<?> cause) {}
    private final Set<Kind> reported = new HashSet<>();
    private final Consumer<Throwable> sink;

    PreviewFailureReporter(Consumer<Throwable> sink) {
        this.sink = sink;
    }

    void report(Throwable failure) {
        var cause = failure.getCause();
        var kind = new Kind(failure.getClass(), cause == null ? null : cause.getClass());
        synchronized (reported) {
            if (reported.size() >= 16 || !reported.add(kind)) return;
        }
        try {
            sink.accept(failure);
        } catch (RuntimeException unavailable) {
            // Diagnostic failure must not change the neutral preview.
        }
    }
}
