package com.group5.paymentservice.payment;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(
        properties = {
            "spring.config.name=payment-service-test",
            "spring.config.import=",
            "spring.cloud.config.enabled=false",
            "spring.cloud.discovery.enabled=false",
            "spring.cloud.compatibility-verifier.enabled=false",
            "eureka.client.enabled=false",
            "spring.kafka.listener.auto-startup=false",
            "nexus.outbox.relay.enabled=false",
            "nexus.payment.pending-cancellations.cron=-",
            "nexus.payment.payout-eligibility.cron=-",
            "nexus.payout.jobs-enabled=false",
            "nexus.payout.manual.expiry-cron=-",
            "nexus.payout.manual.evidence.cleanup-enabled=false",
            "nexus.payout.manual.evidence.cleanup-enabled=false",
            "management.tracing.export.zipkin.enabled=false",
            "spring.jpa.hibernate.ddl-auto=validate",
            // Cached Spring contexts share one PostgreSQL container (100 connections by default).
            "spring.datasource.hikari.maximum-pool-size=3",
            "nexus.payment.provider=SEPAY",
            "nexus.payment.sepay.bank-id=970416",
            "nexus.payment.sepay.bank-account=0000000002",
            "nexus.payment.sepay.account-name=DO VAN A",
            "nexus.payment.sepay.vietqr-template=compact",
            "nexus.payment.sepay.webhook.secret=unit-test-only-webhook-secret",
            "nexus.payout.account-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "nexus.security.public-endpoints[0].method=POST",
            "nexus.security.public-endpoints[0].path=/api/v1/webhooks/sepay",
            "nexus.security.jwt.issuer=user-service",
            "nexus.security.jwt.audience=nexus-services",
            "nexus.security.jwt.jwk-set-uri=http://127.0.0.1:1/.well-known/jwks.json"
        })
public abstract class PaymentDatabaseTestSupport {
    private static class ContainerHolder {
        private static final PostgreSQLContainer DATABASE =
                new PostgreSQLContainer(
                        System.getProperty("nexus.test.postgres.image", "postgres:18-alpine"));

        static {
            DATABASE.start();
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        if ("true".equals(System.getenv("PAYMENT_DB_TEST"))) {
            registry.add("spring.datasource.url", () -> required("PAYMENT_TEST_DB_URL"));
            registry.add("spring.datasource.username", () -> required("PAYMENT_TEST_DB_USERNAME"));
            registry.add("spring.datasource.password", () -> required("PAYMENT_TEST_DB_PASSWORD"));
        } else {
            registry.add("spring.datasource.url", ContainerHolder.DATABASE::getJdbcUrl);
            registry.add("spring.datasource.username", ContainerHolder.DATABASE::getUsername);
            registry.add("spring.datasource.password", ContainerHolder.DATABASE::getPassword);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank())
            throw new IllegalStateException(name + " is required for external DB tests");
        return value;
    }
}
