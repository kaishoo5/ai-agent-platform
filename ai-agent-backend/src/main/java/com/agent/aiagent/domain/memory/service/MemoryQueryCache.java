package com.agent.aiagent.domain.memory.service;

import java.util.List;
import java.util.Objects;

/** Request-thread only: stores only the existing question vector, not memory text. */
public final class MemoryQueryCache {
    private static final ThreadLocal<Entry> CACHE = new ThreadLocal<>();
    private record Entry(String question, String model, List<Double> vector) {}
    private MemoryQueryCache() {}

    public static void remember(String question, String model, List<Double> vector) {
        CACHE.set(new Entry(question, model, vector == null ? null : List.copyOf(vector)));
    }
    public static List<Double> get(String question, String model) {
        Entry entry = CACHE.get();
        return entry != null && Objects.equals(question, entry.question()) && Objects.equals(model, entry.model())
                ? entry.vector() : null;
    }
    public static void clear() { CACHE.remove(); }
}
