package com.group5.shipmentservice.shipping.service;

import com.group5.common_core.exception.DomainException;
import com.group5.shipmentservice.shared.config.ShippingProperties;
import com.group5.shipmentservice.shared.exception.ShipmentErrorCode;
import com.group5.shipmentservice.shipping.adapter.CarrierAdapter;
import com.group5.shipmentservice.shipping.adapter.CarrierRegistry;
import com.group5.shipmentservice.shipping.dto.response.LocalityResponse;
import com.group5.shipmentservice.shipping.resilience.CarrierExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShippingAddressServiceTest {
    private static final List<LocalityResponse> PROVINCES = List.of(new LocalityResponse("1000001", "Hồ Chí Minh"));
    private static final List<LocalityResponse> WARDS = List.of(new LocalityResponse("1003646", "Phường Sài Gòn"));

    private final CarrierAdapter adapter = mock(CarrierAdapter.class);
    private ShippingAddressService service;

    @BeforeEach
    void setUp() {
        when(adapter.code()).thenReturn("GHN");
        when(adapter.name()).thenReturn("Giao Hàng Nhanh");
        when(adapter.cachedProvinces()).thenReturn(Optional.empty());
        when(adapter.cachedWards(any())).thenReturn(Optional.empty());
        // The breaker opens after the first failure.
        ShippingProperties properties = new ShippingProperties(ShippingProperties.CarrierMode.GHN, 3000, 0, 10,
                BigDecimal.valueOf(1_000_000), 1, 30000, "http://catalog-service", null, null, Map.of());
        service = new ShippingAddressService(new CarrierRegistry(List.of(adapter)), new CarrierExecutor(properties));
    }

    @Test
    void cachedListsAreServedWhileTheBreakerIsOpen() {
        openBreaker();
        when(adapter.cachedProvinces()).thenReturn(Optional.of(PROVINCES));
        when(adapter.cachedWards("1000001")).thenReturn(Optional.of(WARDS));

        assertThat(service.getProvinces()).isEqualTo(PROVINCES);
        assertThat(service.getWards("1000001")).isEqualTo(WARDS);
        verify(adapter, never()).getWards(any(), any());
    }

    @Test
    void wardsThatAreNotCachedStillGoThroughTheBreaker() {
        openBreaker();
        when(adapter.cachedProvinces()).thenReturn(Optional.of(PROVINCES));

        assertThatThrownBy(() -> service.getWards("1000001")).isInstanceOfSatisfying(DomainException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ShipmentErrorCode.CIRCUIT_OPEN.code()));
        verify(adapter, never()).getWards(any(), any());
    }

    @Test
    void missingListsAreLoadedFromTheCarrier() {
        when(adapter.getProvinces(any())).thenReturn(PROVINCES);
        when(adapter.getWards(eq("1000001"), any())).thenReturn(WARDS);

        assertThat(service.getProvinces()).isEqualTo(PROVINCES);
        assertThat(service.getWards("1000001")).isEqualTo(WARDS);
    }

    @Test
    void unknownProvinceIsRejectedFromTheCachedList() {
        when(adapter.cachedProvinces()).thenReturn(Optional.of(PROVINCES));

        assertThatThrownBy(() -> service.getWards("999")).isInstanceOfSatisfying(DomainException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ShipmentErrorCode.INVALID_ADDRESS.code()));
        verify(adapter, never()).getWards(any(), any());
    }

    private void openBreaker() {
        when(adapter.getProvinces(any())).thenThrow(new DomainException(ShipmentErrorCode.CARRIER_UNAVAILABLE));
        assertThatThrownBy(() -> service.getProvinces()).isInstanceOf(DomainException.class);
    }
}
