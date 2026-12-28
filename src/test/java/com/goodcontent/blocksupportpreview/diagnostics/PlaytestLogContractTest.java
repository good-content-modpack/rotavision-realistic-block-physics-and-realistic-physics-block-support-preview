package com.goodcontent.blocksupportpreview.diagnostics;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** The same pure contract runs in each owning repository and can run via main without Minecraft. */
public final class PlaytestLogContractTest {
    private static final class Capture implements PlaytestLog.Sink {
        boolean debug = true, trace;
        final List<String> messages = new ArrayList<>();
        public boolean enabled(String category, String level) { return level.equals("INFO") || (level.equals("TRACE") ? trace : debug); }
        public void write(String category, String level, String message) { messages.add(level + " " + message); }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    @Test public void disabledIsLazyAndStatusIsExplicit() {
        Capture sink = new Capture(); sink.debug = false;
        PlaytestLog log = new PlaytestLog("test_mod", sink, () -> 0L, new Properties());
        log.debug("action", "try", PlaytestLog.Context.server("minecraft:overworld", 4), "rejected", "ordinary", () -> { throw new AssertionError("disabled supplier"); });
        check(sink.messages.isEmpty(), "disabled detail emitted");
        log.status("common");
        check(sink.messages.size() == 1 && sink.messages.get(0).contains("mode=normal"), "missing disabled status");
    }
    @Test public void globalBudgetSummariesAndTeardownDoNotRearmAllowance() {
        Capture sink = new Capture(); AtomicLong now = new AtomicLong();
        PlaytestLog log = new PlaytestLog("test_mod", sink, now::get, new Properties());
        for (int i = 0; i < 100; i++) log.event("action", "attempt", "server", "rejected", "not_ready", () -> " input=one");
        check(sink.messages.size() == 20, "burst is not twenty");
        log.reset("server");
        int afterReset = sink.messages.size();
        log.event("action", "attempt", "server", "rejected", "not_ready", () -> { throw new AssertionError("reset bypassed bucket"); });
        check(sink.messages.size() == afterReset, "reset replenished budget");
        now.set(30_000_000_000L); log.summary("server");
        check(sink.messages.stream().anyMatch(s -> s.contains("attempted=100") && s.contains("emitted=20") && s.contains("suppressed=80")), "summary lost totals");
        log.event("other", "later", "server", "accepted", "committed", () -> "");
        check(sink.messages.get(sink.messages.size() - 1).contains("event=later"), "time failed to refill");
    }
    @Test public void boundedCardinalityEscapingAndLength() {
        Capture sink = new Capture(); AtomicLong now = new AtomicLong();
        PlaytestLog log = new PlaytestLog("test_mod", sink, now::get, new Properties());
        for (int i = 0; i < 400; i++) log.event("action", "attempt", "server", "rejected", "reason_" + i, () -> "");
        check(log.aggregationKeys() == 256, "unbounded aggregation keys");
        now.set(30_000_000_000L); log.summary("server");
        check(log.aggregationKeys() == 0, "expired keys retained");
        check(sink.messages.stream().anyMatch(s -> s.contains("overflow=144")), "overflow missing");
        log.event("action", "escaped", "server", "accepted", "test", () -> PlaytestLog.fields("value", "a\nb\r\t\"\\"));
        String escaped = sink.messages.get(sink.messages.size() - 1);
        check(!escaped.contains("\n") && !escaped.contains("\r") && !escaped.contains("\t"), "multiline record");
        now.addAndGet(1_000_000_000L);
        log.event("action", "bounded", "server", "accepted", "test", () -> " value=" + "x".repeat(10000));
        String bounded = sink.messages.get(sink.messages.size() - 1);
        check(bounded.substring(bounded.indexOf("BC_PLAYTEST")).length() <= 2048, "record too long");
        check(bounded.contains("truncated=true"), "truncation not reported");
        log.event("action", "quoted", "server", "observed", "test", () ->
            PlaytestLog.fields("kept", "a \"b\" \\ 🐈", "dropped", "a \"\\🐈".repeat(900)));
        String quoted = sink.messages.get(sink.messages.size() - 1);
        check(quoted.endsWith(PlaytestLog.fields("kept", "a \"b\" \\ 🐈", "truncated", true)),
            "oversized quoted field must be dropped whole, with a separately parseable marker");
    }
    @Test public void reasonTuplesPreserveDelimitersAndLossyIdentifiers() {
        Capture sink = new Capture();
        PlaytestLog log = new PlaytestLog("test_mod", sink, () -> 0L, new Properties());
        log.event("a.b", "c", "server", "observed", "d", () -> "");
        log.event("a", "b.c", "server", "observed", "d", () -> "");
        String longPrefix = "x".repeat(90);
        log.event(longPrefix + "a".repeat(20), "c", "server", "observed", "d", () -> "");
        for (int i = 0; i < 2; i++) log.event(longPrefix + "a".repeat(19) + "b", "c", "server", "observed", "d", () -> "");
        log.event("a?", "c", "server", "observed", "d", () -> "");
        log.event("a_", "c", "server", "observed", "d", () -> "");
        check(log.aggregationKeys() == 6, "summary merged different tuples");
        log.reset("server");
        String summary = sink.messages.get(sink.messages.size() - 1);
        check(summary.contains("category.0=a.b event.0=c reason.0=d count.0=1")
            && summary.contains("category.1=a event.1=b.c reason.1=d count.1=1")
            && summary.contains("count.2=1") && summary.contains("count.3=2")
            && summary.contains("count.4=1") && summary.contains("count.5=1"), "distinct summary rows not serialized");
    }
    @Test public void matchingTraceWinsTheRefillAgainstOtherDebugRequests() {
        Capture sink = new Capture(); AtomicLong now = new AtomicLong();
        Properties props = new Properties();
        props.setProperty("bc.playtest.trace.test_mod.dimension", "minecraft:overworld");
        props.setProperty("bc.playtest.trace.test_mod.pos", "1,2,3");
        PlaytestLog log = new PlaytestLog("test_mod", sink, now::get, props);
        var focus = new PlaytestLog.Context("server", "minecraft:overworld", 4, "", "1,2,3");
        for (int i = 0; i < 20; i++) log.event("support", "other", "server", "observed", "test", () -> "");
        sink.trace = true;
        log.trace("support", "empty", focus, "observed", "test", () -> { throw new AssertionError("empty bucket"); });
        now.set(60_000_000_000L); // attempts without a token must not start the trace lease
        for (int i = 0; i < 20; i++) log.event("support", "other", "server", "observed", "test", () -> "");
        for (int i = 0; i < 4; i++) {
            log.event("support", "other", "server", "observed", "test", () -> { throw new AssertionError("reserved token spent by debug"); });
            log.trace("support", "focused", focus, "observed", "test", () -> "");
            now.addAndGet(500_000_000L);
        }
        check(sink.messages.stream().filter(s -> s.startsWith("TRACE ") && s.contains("event=focused")).count() == 4,
            "requests drained the focused TRACE allotment");
    }
    @Test public void traceRequiresValidMatchingFocusAndExpiresWithoutRearming() {
        Capture sink = new Capture(); sink.trace = true;
        AtomicLong now = new AtomicLong();
        PlaytestLog.Context context = new PlaytestLog.Context("server", "minecraft:overworld", 4, "00000000-0000-0000-0000-000000000001", "1,2,3");
        PlaytestLog absent = new PlaytestLog("test_mod", sink, now::get, new Properties());
        absent.trace("detail", "one", context, "observed", "focus", () -> { throw new AssertionError("absent focus evaluated"); });
        absent.trace("detail", "two", context, "observed", "focus", () -> "");
        check(sink.messages.size() == 1 && sink.messages.get(0).contains("focus_required"), "missing focus notice floods");
        Properties props = new Properties(); props.setProperty("bc.playtest.trace.test_mod.dimension", "minecraft:overworld");
        props.setProperty("bc.playtest.trace.test_mod.subject", context.subject());
        PlaytestLog focused = new PlaytestLog("test_mod", sink, now::get, props);
        int before = sink.messages.size();
        focused.trace("detail", "wrong", PlaytestLog.Context.server("minecraft:the_nether", 4), "observed", "focus", () -> { throw new AssertionError("wrong focus evaluated"); });
        check(sink.messages.size() == before, "wrong trace focus accepted");
        focused.trace("detail", "match", context, "observed", "focus", () -> "");
        check(sink.messages.get(sink.messages.size() - 1).startsWith("TRACE "), "focused trace absent");
        now.set(60_000_000_000L);
        focused.trace("detail", "expired", context, "observed", "focus", () -> { throw new AssertionError("expired trace evaluated"); });
        focused.reset("server"); int after = sink.messages.size();
        focused.trace("detail", "still_expired", context, "observed", "focus", () -> { throw new AssertionError("trace rearmed"); });
        check(sink.messages.size() == after, "reset rearmed trace");
        props.setProperty("bc.playtest.trace.test_mod.pos", "1,2,3");
        PlaytestLog ambiguous = new PlaytestLog("test_mod", sink, now::get, props);
        check(!ambiguous.traceEnabled("detail"), "ambiguous trace focus accepted");
        props.remove("bc.playtest.trace.test_mod.subject");
        props.setProperty("bc.playtest.trace.test_mod.pos", "9999999999,0,0");
        check(!new PlaytestLog("test_mod", sink, now::get, props).traceEnabled("detail"), "overflowing block coordinate accepted");
    }
    @Test public void sourceIdentityIsBoundedAndRejectsOtherModsOrMalformedMetadata() {
        PlaytestLog log = new PlaytestLog("test_mod", new Capture(), () -> 0L, new Properties());
        String head = "a".repeat(40);
        String valid = "schema=bc.custom_mod_source.v1\nrepository=test-mod\nmod_id=test_mod\ncommit=" + head + "\n";
        java.util.function.Function<String, String> parse = text -> log.sourceIdentity(new java.io.ByteArrayInputStream(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        check(parse.apply(valid).equals(head), "valid own source HEAD unavailable");
        check(parse.apply(valid.replace("mod_id=test_mod", "mod_id=other_mod")).equals("UNKNOWN"), "another mod source HEAD accepted");
        check(parse.apply(valid.replace(head, "not-a-commit")).equals("UNKNOWN"), "malformed source HEAD accepted");
        check(parse.apply(valid.replace("v1", "v2")).equals("UNKNOWN"), "unknown metadata schema accepted");
        check(parse.apply(valid + "x".repeat(16385)).equals("UNKNOWN"), "unbounded metadata accepted");
        check(parse.apply("schema=\\uZZZZ").equals("UNKNOWN"), "malformed properties raised into gameplay");
    }
    @Test public void concurrentProducersShareOneBudget() throws Exception {
        Capture sink = new Capture(); PlaytestLog log = new PlaytestLog("test_mod", sink, () -> 0L, new Properties());
        List<Runnable> workers = new ArrayList<>();
        for (int i = 0; i < 8; i++) workers.add(() -> {
            for (int j = 0; j < 100; j++) log.event("action", "concurrent", "server", "observed", "test", () -> "");
        });
        runWorkers(workers);
        check(sink.messages.size() == 20, "concurrent producers bypassed global bucket");
        log.reset("server");
        check(sink.messages.stream().anyMatch(s -> s.contains("attempted=800") && s.contains("suppressed=780")), "concurrent accounting lost");
    }
    @Test public void logicalSidesRetainSeparateAccountingAndOneBudget() throws Exception {
        Capture sink = new Capture(); AtomicLong now = new AtomicLong();
        PlaytestLog log = new PlaytestLog("test_mod", sink, now::get, new Properties());
        runWorkers(List.of(() -> {
            for (int i = 0; i < 50; i++) log.event("action", "client_only", "client", "observed", "test", () -> "");
        }, () -> {
            for (int i = 0; i < 40; i++) log.event("action", "server_only", "server", "observed", "test", () -> "");
        }));
        check(sink.messages.size() == 20, "sides bypassed shared emission budget");
        log.reset("client");
        check(log.aggregationKeys() == 1, "client teardown discarded server reasons");
        String clientSummary = sink.messages.get(20);
        check(clientSummary.contains("side=client") && clientSummary.contains("attempted=50")
                && !clientSummary.contains("server_only"), "client summary misattributes server reasons");
        now.set(30_000_000_000L); log.summary("server");
        String serverSummary = sink.messages.get(21);
        check(serverSummary.contains("side=server") && serverSummary.contains("attempted=40")
                && !serverSummary.contains("client_only"), "server summary missing or misattributed");
    }
    @Test public void failingSummarySinkDoesNotRetryTheSameWindow() {
        AtomicLong now = new AtomicLong(), attempts = new AtomicLong(); Capture capture = new Capture();
        PlaytestLog.Sink sink = new PlaytestLog.Sink() {
            public boolean enabled(String category, String level) { return true; }
            public void write(String category, String level, String message) {
                if (category.equals("summary") && attempts.incrementAndGet() == 1) throw new IllegalStateException("sink down");
                capture.write(category, level, message);
            }
        };
        PlaytestLog log = new PlaytestLog("test_mod", sink, now::get, new Properties());
        log.event("action", "old", "server", "observed", "test", () -> "");
        now.set(30_000_000_000L); log.summary("server");
        check(log.aggregationKeys() == 0, "failed window did not retire");
        log.event("action", "new", "server", "observed", "test", () -> "");
        for (int i = 0; i < 100; i++) log.summary("server");
        check(attempts.get() == 1, "failed window retried per tick");
        now.set(60_000_000_000L); log.summary("server");
        String recovered = capture.messages.get(2);
        check(attempts.get() == 2 && recovered.contains("attempted=1") && recovered.contains("category.0=action event.0=new reason.0=test count.0=1")
                && !recovered.contains("event.0=old"), "recovered window must contain only new events");
    }
    private static void runWorkers(List<Runnable> workers) throws Exception {
        var pool = Executors.newFixedThreadPool(workers.size(), task -> {
            var worker = new Thread(task, "playtest-log-unit");
            worker.setDaemon(true);
            return worker;
        });
        try {
            for (var outcome : pool.invokeAll(workers.stream().map(Executors::callable).toList(), 5, TimeUnit.SECONDS)) outcome.get();
        } finally {
            pool.shutdownNow();
        }
    }
    @Test public void workerFailureIsVisibleEvenAfterProducingItsExpectedCount() throws Exception {
        var failure = new AssertionError("intentional worker failure after completing its work");
        var counted = new AtomicLong();
        try {
            runWorkers(List.of(() -> { counted.incrementAndGet(); throw failure; }));
            throw new AssertionError("worker exception escaped the test harness unnoticed");
        } catch (ExecutionException expected) {
            check(counted.get() == 1 && expected.getCause() == failure, "the correct count must not hide a worker failure");
        }
    }
    public static void main(String[] args) throws Exception {
        PlaytestLogContractTest tests = new PlaytestLogContractTest();
        tests.disabledIsLazyAndStatusIsExplicit(); tests.globalBudgetSummariesAndTeardownDoNotRearmAllowance();
        tests.boundedCardinalityEscapingAndLength(); tests.traceRequiresValidMatchingFocusAndExpiresWithoutRearming();
        tests.concurrentProducersShareOneBudget(); tests.sourceIdentityIsBoundedAndRejectsOtherModsOrMalformedMetadata();
        tests.logicalSidesRetainSeparateAccountingAndOneBudget(); tests.failingSummarySinkDoesNotRetryTheSameWindow();
        tests.workerFailureIsVisibleEvenAfterProducingItsExpectedCount();
        tests.reasonTuplesPreserveDelimitersAndLossyIdentifiers(); tests.matchingTraceWinsTheRefillAgainstOtherDebugRequests();
        System.out.println("PlaytestLog contract: 11 cases passed");
    }
}
