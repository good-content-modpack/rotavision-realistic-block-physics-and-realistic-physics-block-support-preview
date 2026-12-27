package com.goodcontent.blocksupportpreview.placementpreview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class PreviewRequestBudgetTest {
    @Test void boundsQueuedWorkAndSendRateIndependentlyPerConnection() {
        var budget = new PreviewRequestBudget<Object>();
        var first = new Object();
        var second = new Object();
        assertTrue(budget.tryAcquire(first, 100));
        assertFalse(budget.tryAcquire(first, 100));
        assertTrue(budget.tryAcquire(second, 100));
        budget.finish(first);
        assertTrue(budget.tryAcquire(first, 100));
        budget.finish(first);
        assertFalse(budget.tryAcquire(first, 349));
        assertTrue(budget.tryAcquire(first, 350));
        assertFalse(budget.tryAcquire(first, 1_100), "Time must not release a queued job");
        budget.finish(first);
        assertTrue(budget.tryAcquire(first, 1_100));
        budget.finish(first);
        assertTrue(budget.tryAcquire(first, 1_100));
        budget.finish(first);
        assertFalse(budget.tryAcquire(first, 1_100), "Idle time cannot generate an unbounded burst");
    }
}
