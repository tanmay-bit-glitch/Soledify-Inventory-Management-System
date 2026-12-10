package com.soledify.audit;

/**
 * Shared abstraction for publishing security and RBAC audit events.
 * Persistent storage listeners can subscribe once an approved audit migration exists.
 */
public interface AuditEventPublisher {
    void publish(SecurityAuditEvent event);
}
