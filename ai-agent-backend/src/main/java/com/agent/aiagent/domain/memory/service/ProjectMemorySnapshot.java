package com.agent.aiagent.domain.memory.service;

/** Captured at admission; never deserialized from a client or model. */
public record ProjectMemorySnapshot(String roomId, String projectId, long revision, long membershipRevision,
                                    boolean enabled, boolean automatic, boolean consent) {}
