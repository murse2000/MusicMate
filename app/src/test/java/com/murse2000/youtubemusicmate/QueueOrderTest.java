package com.murse2000.youtubemusicmate;

import org.junit.Test;
import java.util.List;
import java.util.function.Function;
import static org.junit.Assert.assertEquals;

public class QueueOrderTest {
    @Test public void nextMovesExistingSongsAndKeepsTheInputOrder() {
        var upcoming = List.of("x", "b", "y", "a");
        var request = List.of("a", "new", "b");
        assertEquals(List.of("a", "new", "b", "x", "y"), QueueOrder.place(upcoming, request, true));
    }

    @Test public void appendingTheSameSelectionTwiceDoesNotGrowTheQueue() {
        var request = List.of("b", "a", "b");
        var appended = QueueOrder.place(List.of("a", "c", "d"), request, false);
        assertEquals(List.of("c", "d", "b", "a"), appended);
        assertEquals(appended, QueueOrder.place(appended, request, false));
    }

    @Test public void intentionalRepeatsAreNotDeduplicated() {
        var upcoming = List.of("x", "a", "b", "a");
        assertEquals(List.of("a", "x", "b", "a"), QueueOrder.place(upcoming, List.of("a"), true));
        assertEquals(upcoming, QueueOrder.place(upcoming, List.of("a"), false));
        assertEquals(List.of("a", "x", "b", "a"),
                QueueOrder.place(List.of("a", "x", "a", "b"), List.of("a"), false));
        assertEquals(List.of("b", "a"), QueueOrder.place(List.of(), List.of("b", "a"), true));
    }

    @Test public void reservingTheSameTailKeepsEarlierDuplicatesInPlace() {
        var upcoming = List.of("a", "x", "b", "a", "b");
        assertEquals(upcoming, QueueOrder.place(upcoming, List.of("a", "b"), false));
        assertEquals(upcoming, QueueOrder.place(upcoming, List.of(), true));
    }

    @Test public void resumeUsesThePlayedOccurrenceEvenIfOtherFilesAreMissing() {
        var ids = List.of("a", "b", "a", "c");
        Function<String, String> key = Function.identity();
        assertEquals(2, QueueOrder.resumeIndex(ids, key, "a", 2));
        assertEquals(1, QueueOrder.resumeIndex(List.of("a", "a", "c"), key, "a", 2));
        assertEquals(0, QueueOrder.resumeIndex(ids, key, "a", 0));
        assertEquals(0, QueueOrder.resumeIndex(ids, key, "a", 5));
        assertEquals(-1, QueueOrder.resumeIndex(ids, key, "missing", 1));
    }
}
