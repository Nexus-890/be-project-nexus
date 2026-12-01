package com.group5.shipmentservice.shipping.job;

import com.group5.common_core.exception.DomainException;
import com.group5.shipmentservice.shared.exception.ShipmentErrorCode;
import com.group5.shipmentservice.shipping.adapter.CarrierAdapter;
import com.group5.shipmentservice.shipping.adapter.CarrierRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalityWarmUpJobTest {
    private final CarrierRegistry carriers = mock(CarrierRegistry.class);
    private final CarrierAdapter adapter = mock(CarrierAdapter.class);

    @Test
    void refreshesOnStartAndKeepsRunningAfterAFailure() {
        when(carriers.getDefaultAdapter()).thenReturn(adapter);
        doThrow(new IllegalStateException("boom")).doNothing().when(adapter).refreshLocalities();
        LocalityWarmUpJob job = new LocalityWarmUpJob(carriers, 20);
        job.start();
        try {
            verify(adapter, timeout(5000).atLeast(2)).refreshLocalities();
            assertThat(job.isRunning()).isTrue();
        } finally {
            job.stop();
        }
        assertThat(job.isRunning()).isFalse();
    }

    @Test
    void doesNothingWithoutAConfiguredCarrier() {
        when(carriers.getDefaultAdapter())
                .thenThrow(new DomainException(ShipmentErrorCode.CARRIER_CONFIGURATION_ERROR));
        assertThatCode(() -> new LocalityWarmUpJob(carriers, 1000).warmUp()).doesNotThrowAnyException();
    }
}
