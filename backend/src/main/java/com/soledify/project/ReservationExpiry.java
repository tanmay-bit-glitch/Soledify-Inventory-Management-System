package com.soledify.project;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods=false)
@EnableScheduling
class ReservationExpiry {
    private static final Logger LOG = LoggerFactory.getLogger(ReservationExpiry.class);
    private record Due(long projectId, long id) {}

    private final JdbcClient db;
    private final TransactionTemplate transactions;
    private final ReservationService reservations;

    ReservationExpiry(JdbcClient db, TransactionTemplate transactions, ReservationService reservations) {
        this.db = db;
        this.transactions = transactions;
        this.reservations = reservations;
    }

    @Scheduled(fixedDelayString="${soledify.reservations.expiry-check-ms:5000}")
    void sweep() {
        var due = db.sql("""
                SELECT project_id,id FROM stock_reservations
                WHERE status='ACTIVE' AND expires_at<=UTC_TIMESTAMP(6) ORDER BY expires_at,id LIMIT 100
                """).query(Due.class).list();
        for (var row : due) {
            try {
                transactions.executeWithoutResult(transaction -> reservations.expire(row.projectId(),row.id()));
            } catch (RuntimeException error) {
                LOG.warn("Could not expire reservation {}. The next sweep will retry it.",row.id(),error);
            }
        }
    }
}
