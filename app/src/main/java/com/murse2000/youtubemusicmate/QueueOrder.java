package com.murse2000.youtubemusicmate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

final class QueueOrder {
    private QueueOrder() { }

    // Only change upcoming tracks. Move one occurrence of each chosen song, so an
    // intentionally repeated occurrence is neither erased nor created by re-queuing.
    static List<String> place(List<String> upcoming, List<String> chosen, boolean next) {
        var batch = new LinkedHashSet<>(chosen);
        // Move the occurrence nearest the requested end. Repeating a reservation
        // can then never pull a second copy out of its original position.
        var remaining = new LinkedHashSet<>(batch);
        List<String> result = new ArrayList<>();
        if (next) result.addAll(batch);
        for (int i = 0; i < upcoming.size(); i++) {
            String id = upcoming.get(next ? i : upcoming.size() - 1 - i);
            if (!remaining.remove(id)) result.add(id);
        }
        if (!next) {
            Collections.reverse(result);
            result.addAll(batch);
        }
        return result;
    }

    // Count occurrences rather than storing a raw offset. Removed files before this
    // song must not shift a restored queue to the wrong copy.
    static <T> int resumeIndex(List<T> entries, Function<T, String> key, String id, int occurrence) {
        int first = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (!id.equals(key.apply(entries.get(i)))) continue;
            if (first < 0) first = i;
            if (--occurrence <= 0) return i;
        }
        return first;
    }
}
