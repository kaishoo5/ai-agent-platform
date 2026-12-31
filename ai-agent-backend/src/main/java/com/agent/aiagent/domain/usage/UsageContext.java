package com.agent.aiagent.domain.usage;

import java.util.UUID;
import java.util.function.Supplier;

/** Only opaque IDs and a purpose travel through async boundaries. */
public record UsageContext(String requestId, String roomId, UsageType type) {

    public static final Class<UsageContext> REACTOR_KEY = UsageContext.class;
    private static final ThreadLocal<UsageContext> CURRENT = new ThreadLocal<>();

    public static UsageContext root(String roomId) {
        return new UsageContext(UUID.randomUUID().toString(), roomId, UsageType.OTHER);
    }

    public static UsageContext current() {
        UsageContext value = CURRENT.get();
        return value == null ? root(null) : value;
    }

    public UsageContext forRoom(String roomId) {
        return new UsageContext(requestId, roomId, type);
    }

    public UsageContext withType(UsageType type) {
        return new UsageContext(requestId, roomId, type == null ? UsageType.OTHER : type);
    }

    public Scope open() {
        UsageContext previous = CURRENT.get();
        CURRENT.set(this);
        return () -> {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        };
    }

    public Runnable wrap(Runnable task) {
        return () -> {
            try (Scope ignored = open()) {
                task.run();
            }
        };
    }

    public <T> Supplier<T> wrapSupplier(Supplier<T> task) {
        return () -> {
            try (Scope ignored = open()) {
                return task.get();
            }
        };
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
