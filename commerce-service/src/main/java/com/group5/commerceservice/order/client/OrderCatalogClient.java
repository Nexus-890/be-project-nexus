package com.group5.commerceservice.order.client;

import com.group5.common_core.exception.DomainException;
import com.group5.common_core.model.ApiResponse;
import com.group5.commerceservice.cart.dto.CatalogSkuResponse;
import com.group5.commerceservice.order.client.config.OrderFeignConfiguration;
import com.group5.commerceservice.order.client.config.OrderHttpClient;
import com.group5.commerceservice.shared.exception.CommerceErrorCode;
import feign.Request;
import feign.RequestInterceptor;
import feign.codec.DecodeException;
import feign.codec.Decoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Private cost reads must never alter the public Catalog client's cart/voucher behavior. */
@FeignClient(name = "catalog-service", contextId = "orderCatalogClient",
        configuration = OrderCatalogClient.Configuration.class)
public interface OrderCatalogClient {
    @GetMapping("/internal/v1/catalog/skus/{id}")
    ApiResponse<CatalogSkuResponse> getOrderSkuById(@PathVariable("id") UUID id);

    class Configuration extends OrderFeignConfiguration {
        @Override
        @Bean
        public Decoder orderResponseDecoder(ObjectMapper mapper) {
            return (response, type) -> {
                if (response.body() == null) throw invalid(response);
                try {
                    var root = mapper.readTree(response.body().asInputStream().readAllBytes());
                    var data = root.path("data");
                    if (!root.isObject() || !root.path("code").isIntegralNumber()
                            || root.path("code").bigIntegerValue().signum() != 0
                            || !root.path("message").isString() || !data.isObject()
                            || !data.path("id").isString() || !data.path("productId").isString()
                            || !data.path("costPrice").isNumber()) throw invalid(response);
                    return mapper.convertValue(root, mapper.constructType(type));
                } catch (RuntimeException failure) {
                    throw invalid(response);
                }
            };
        }

        private static DecodeException invalid(feign.Response response) {
            return new DecodeException(response.status(), "Invalid private Catalog SKU response", response.request());
        }

        @Bean
        public RequestInterceptor orderCatalogBearer(CatalogCostTokenProvider tokens) {
            return template -> {
                template.removeHeader(HttpHeaders.AUTHORIZATION);
                template.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken());
            };
        }

        @Bean
        public CatalogCostTokenProvider catalogCostTokens(OrderHttpClient transport,
                @Value("${nexus.security.jwt.issuer:http://localhost:18080/realms/nexus}") String issuer,
                @Value("${nexus.order.catalog-costs.client-secret:}") String secret) {
            return new CatalogCostTokenProvider(transport, issuer, secret);
        }

        @Override
        @Bean
        public RequestInterceptor orderBearerRelay() {
            return template -> { }; // The private client uses only its machine identity.
        }
    }

    /** Uses the existing bounded transport, issuer and timeout; only the private credential is separate. */
    public static class CatalogCostTokenProvider {
        private final OrderHttpClient transport;
        private final String tokenUri;
        private final String secret;
        private String cachedToken;
        private long expiresAt;

        public CatalogCostTokenProvider(OrderHttpClient transport, String issuer, String secret) {
            this.transport = transport;
            this.tokenUri = issuer.replaceAll("/+$", "") + "/protocol/openid-connect/token";
            this.secret = secret;
        }

        public synchronized String accessToken() {
            long started = System.nanoTime();
            if (cachedToken != null && started < expiresAt) return cachedToken;
            if (secret == null || secret.isBlank()) throw unavailable();
            String form = "grant_type=client_credentials&client_id=nexus-commerce-service&client_secret="
                    + URLEncoder.encode(secret, StandardCharsets.UTF_8);
            var request = Request.create(Request.HttpMethod.POST, tokenUri,
                    Map.of("Content-Type", List.of("application/x-www-form-urlencoded"),
                            "Accept", List.of("application/json")), form.getBytes(StandardCharsets.UTF_8),
                    StandardCharsets.UTF_8, new feign.RequestTemplate());
            try (var response = transport.execute(request, new Request.Options())) {
                if (response.status() != 200 || response.body() == null) throw unavailable();
                byte[] bytes = response.body().asInputStream().readAllBytes();
                if (bytes.length > 65536) throw unavailable();
                var body = JsonMapper.shared().readTree(bytes);
                var token = body.path("access_token");
                var lifetime = body.path("expires_in");
                if (!token.isString() || token.asString().isBlank() || token.asString().chars().anyMatch(Character::isWhitespace)
                        || !"Bearer".equalsIgnoreCase(body.path("token_type").asString())
                        || !lifetime.isIntegralNumber() || !lifetime.canConvertToLong()
                        || lifetime.longValue() < 1 || lifetime.longValue() > 86400) throw unavailable();
                expiresAt = started + Duration.ofSeconds(lifetime.longValue())
                        .minusMillis(Math.min(30000, lifetime.longValue() * 100)).toNanos();
                if (System.nanoTime() >= expiresAt) throw unavailable();
                cachedToken = token.asString();
                return cachedToken;
            } catch (java.io.IOException | RuntimeException failure) {
                throw unavailable();
            }
        }

        private static DomainException unavailable() { return new DomainException(CommerceErrorCode.CATALOG_UNAVAILABLE); }
    }
}
