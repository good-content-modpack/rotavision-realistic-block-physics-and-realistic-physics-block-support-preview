package com.goodcontent.blocksupportpreview.placementpreview;

import java.util.Map;
import java.util.WeakHashMap;

/** Admission before the server executor; at most one queued evaluation per live connection. */
final class PreviewRequestBudget<K> {
    private static final int BURST = 2;
    private final Map<K, Entry> sessions = new WeakHashMap<>();

    synchronized boolean tryAcquire(K connection, long nowMillis) {
        var entry = sessions.computeIfAbsent(connection, ignored -> new Entry(nowMillis));
        if (entry.pending) return false;
        long intervals = (nowMillis - entry.refilledAt) / PlacementPreviewCache.MIN_REQUEST_INTERVAL_MILLIS;
        if (intervals > 0) {
            entry.tokens = Math.min(BURST, entry.tokens + (int) Math.min(BURST, intervals));
            entry.refilledAt += intervals * PlacementPreviewCache.MIN_REQUEST_INTERVAL_MILLIS;
        }
        if (entry.tokens == 0) return false;
        entry.tokens--;
        entry.pending = true;
        return true;
    }

    synchronized void finish(K connection) {
        var entry = sessions.get(connection);
        if (entry != null) entry.pending = false;
    }

    private static final class Entry {
        int tokens = BURST;
        long refilledAt;
        boolean pending;
        Entry(long nowMillis) { this.refilledAt = nowMillis; }
    }
}
