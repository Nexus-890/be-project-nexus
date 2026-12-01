package com.group5.shipmentservice.shipping.job;

import com.group5.common_core.exception.DomainException;
import com.group5.shipmentservice.shipping.adapter.CarrierRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Keeps the carrier's province and ward lists loaded, on its own thread so a slow carrier delays no other job. */
@Component
@ConditionalOnProperty(name = "nexus.shipping.locality-warm-up-enabled", havingValue = "true", matchIfMissing = true)
public class LocalityWarmUpJob implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(LocalityWarmUpJob.class);
    private final CarrierRegistry carriers;
    private final long delayMs;
    private ScheduledExecutorService worker;

    public LocalityWarmUpJob(CarrierRegistry carriers,
                             @Value("${nexus.shipping.locality-warm-up-ms:60000}") long delayMs) {
        this.carriers = carriers;
        this.delayMs = delayMs;
    }

    void warmUp() {
        try {
            carriers.getDefaultAdapter().refreshLocalities();
        } catch (DomainException error) {
            log.debug("Locality warm-up skipped code={}", error.getErrorCode());
        } catch (RuntimeException error) {
            // An escaped exception would cancel every later run.
            log.warn("Locality warm-up failed", error);
        }
    }

    @Override
    public synchronized void start() {
        if (worker != null) return;
        worker = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("locality-warm-up").factory());
        worker.scheduleWithFixedDelay(this::warmUp, 0, delayMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (worker == null) return;
        worker.shutdownNow();
        worker = null;
    }

    @Override
    public synchronized boolean isRunning() {
        return worker != null;
    }
}
