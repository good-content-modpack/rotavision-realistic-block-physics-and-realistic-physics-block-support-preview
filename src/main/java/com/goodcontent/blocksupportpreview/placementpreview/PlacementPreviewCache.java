package com.goodcontent.blocksupportpreview.placementpreview;

import com.goodcontent.blocksupportpreview.ModMain;
import com.goodcontent.blocksupportpreview.diagnostics.PlaytestLog;
import java.util.Objects;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;

public final class PlacementPreviewCache<K> {
    public static final long MIN_REQUEST_INTERVAL_MILLIS = 250L;
    public static final long REFRESH_INTERVAL_MILLIS = 500L;
    public static final long RESULT_EXPIRY_MILLIS = 750L;
    static final long REPLY_TIMEOUT_MILLIS = RESULT_EXPIRY_MILLIS;

    private final PlaytestLog diagnostics;
    public PlacementPreviewCache() { this(ModMain.PLAYTEST); }
    PlacementPreviewCache(PlaytestLog diagnostics) { this.diagnostics = diagnostics; }

    private K currentKey;
    private BlockPos currentTarget;
    private int currentStateId = -1;
    private int currentSequence = -1;
    private int nextSequence;
    private boolean awaitingReply;
    private long lastObservedAt = Long.MIN_VALUE;
    private long lastRequestAt = Long.MIN_VALUE;
    private long resultReceivedAt = Long.MIN_VALUE;
    private SupportPreviewVerdict verdict = SupportPreviewVerdict.UNKNOWN;

    public void observe(
            final K key,
            final BlockPos target,
            final int stateId,
            final long nowMillis,
            final IntConsumer requestSender
    ) {
        if (!Objects.equals(currentKey, key) || elapsed(nowMillis, lastObservedAt) > RESULT_EXPIRY_MILLIS) {
            invalidateTarget();
            currentKey = key;
            currentTarget = target.immutable();
            currentStateId = stateId;
        }
        lastObservedAt = nowMillis;
        final long requestAge = elapsed(nowMillis, lastRequestAt);
        if (awaitingReply && requestAge <= REPLY_TIMEOUT_MILLIS) return;
        if ((currentTarget != null && (currentSequence == -1 || requestAge >= REFRESH_INTERVAL_MILLIS))
                && requestAge >= MIN_REQUEST_INTERVAL_MILLIS) {
            currentSequence = nextSequence++;
            lastRequestAt = nowMillis;
            awaitingReply = true;
            try {
                requestSender.accept(currentSequence);
            } catch (RuntimeException | Error sendFailed) {
                awaitingReply = false;
                throw sendFailed;
            }
            if (diagnostics.enabled("request")) {
                diagnostics.event("request", "preview.requested", "client", "submitted", "sender_returned",
                        () -> PlaytestLog.fields("sequence", currentSequence));
            }
        }
    }

    public boolean accept(final SupportPreviewResponse response, final long nowMillis) {
        if (!awaitingReply || elapsed(nowMillis, lastRequestAt) > REPLY_TIMEOUT_MILLIS
                || response.sequence() != currentSequence
                || currentTarget == null
                || !currentTarget.equals(response.targetPos())
                || currentStateId != response.blockStateId()) {
            responseOutcome(response, "rejected", "stale_or_mismatched");
            return false;
        }
        awaitingReply = false;
        verdict = response.verdict();
        resultReceivedAt = nowMillis;
        responseOutcome(response, "accepted", "cache_updated");
        return true;
    }

    public SupportPreviewVerdict verdict(final long nowMillis) {
        if (elapsed(nowMillis, lastObservedAt) > RESULT_EXPIRY_MILLIS
                || elapsed(nowMillis, resultReceivedAt) > RESULT_EXPIRY_MILLIS) {
            return SupportPreviewVerdict.UNKNOWN;
        }
        return verdict;
    }

    /** A disconnected client must not retain an advisory result or pending target. Sequence never rewinds. */
    public void clear() {
        invalidateTarget();
        lastRequestAt = Long.MIN_VALUE;
    }

    /** Drop advisory identity without resetting this connection's send budget. */
    void invalidateTarget() {
        currentKey = null;
        currentTarget = null;
        currentStateId = -1;
        currentSequence = -1;
        awaitingReply = false;
        lastObservedAt = resultReceivedAt = Long.MIN_VALUE;
        verdict = SupportPreviewVerdict.UNKNOWN;
    }

    private void responseOutcome(SupportPreviewResponse response, String result, String reason) {
        if (diagnostics.enabled("response")) {
            diagnostics.event("response", "preview.response", "client", result, reason,
                    () -> PlaytestLog.fields("sequence", response.sequence(), "verdict", response.verdict()));
        }
    }

    private static long elapsed(final long now, final long before) {
        return before == Long.MIN_VALUE ? Long.MAX_VALUE : Math.max(0L, now - before);
    }
}
