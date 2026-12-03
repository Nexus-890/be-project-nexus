package com.group5.paymentservice.payment;

import com.group5.paymentservice.payment.event.PaymentSessionEventConsumer;
import com.group5.paymentservice.payout.evidence.PayoutEvidenceStorage;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

class RefundRecipientTest extends PaymentDatabaseTestSupport {
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G'};

    @Autowired private WebApplicationContext context;
    @Autowired private PaymentSessionEventConsumer listener;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JsonMapper mapper;
    @Autowired private Tracer tracer;
    @MockitoBean private JwtDecoder decoder;
    @MockitoBean private PayoutEvidenceStorage storage;
    private RefundFixtures fixtures;
    private MockMvc mvc;
    private RefundFixtures.PaidGroup group;

    @BeforeEach
    void setup() {
        fixtures = new RefundFixtures(jdbc, mapper, tracer);
        group = fixtures.paidGroup();
        reset(decoder);
        when(decoder.decode("support")).thenReturn(token("support", UUID.randomUUID(), "SUPPORT_STAFF",
                List.of("ORDER.REFUND")));
        when(decoder.decode("buyer")).thenReturn(token("buyer", group.buyerId(), "BUYER",
                List.of("PROFILE.VIEW", "PROFILE.UPDATE")));
        when(storage.configured()).thenReturn(true);
        mvc = webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void aPaidOrderCancelledOutsideAnyTraceStillGetsItsRefund() {
        listener.receive(fixtures.record(
                fixtures.cancelled(group.bigOrder(), group.groupId(), group.buyerId(), RefundFixtures.BIG)));

        assertThat(fixtures.refunds(group.bigOrder())).isEqualTo(1);
        assertThat(fixtures.outbox("OrderRefundRequested", group.bigOrder())).isEqualTo(1);
    }

    @Test
    void theBuyerSavesARefundAccountThatIsStoredEncryptedAndReturnedMasked() throws Exception {
        perform(get("/api/v1/payments/refund-account/me").header("Authorization", "Bearer buyer"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());

        saveAccount("970436", "0123456789", "NGUYEN VAN A").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bankCode").value("970436"))
                .andExpect(jsonPath("$.data.accountLast4").value("6789"))
                .andExpect(jsonPath("$.data.accountNumber").doesNotExist());

        String stored = jdbc.queryForObject(
                "SELECT account_number_encrypted FROM buyer_refund_accounts WHERE buyer_id = ?",
                String.class, group.buyerId());
        assertThat(stored).startsWith("v1:").doesNotContain("0123456789");
        perform(get("/api/v1/payments/refund-account/me").header("Authorization", "Bearer buyer"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accountHolderName").value("NGUYEN VAN A"));
    }

    @Test
    void anUnsupportedBankOrMalformedNumberIsRejected() throws Exception {
        saveAccount("123456", "0123456789", "NGUYEN VAN A").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_REFUND_ACCOUNT_INVALID"));
        saveAccount("970436", "12AB", "NGUYEN VAN A").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_REFUND_ACCOUNT_INVALID"));
    }

    @Test
    void supportSeesTheBuyerAccountAndAQrUntilTheReceiptLocksTheRecipient() throws Exception {
        cancel();
        String refundId = fixtures.refund(group.bigOrder()).get("id").toString();
        refunds().andExpect(jsonPath("$.data[0].recipient").doesNotExist());
        perform(get("/api/v1/refunds/" + refundId + "/transfer-qr").header("Authorization", "Bearer support"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_REFUND_RECIPIENT_MISSING"));

        saveAccount("970436", "0123456789", "NGUYEN VAN A").andExpect(status().isOk());
        refunds().andExpect(jsonPath("$.data[0].recipient.accountLast4").value("6789"))
                .andExpect(jsonPath("$.data[0].recipient.locked").value(false));
        byte[] qr = perform(get("/api/v1/refunds/" + refundId + "/transfer-qr")
                        .header("Authorization", "Bearer support"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(qr).startsWith(PNG_SIGNATURE);

        perform(multipart("/api/v1/refunds/" + refundId + "/evidence")
                .file(new MockMultipartFile("file", "proof.pdf", "application/pdf",
                        "%PDF-1.4\n% refund proof\n%%EOF\n".getBytes(StandardCharsets.US_ASCII)))
                .param("bankReference", "FT2612030001").header("Authorization", "Bearer support"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.recipient.locked").value(true));

        saveAccount("970415", "9876543210", "NGUYEN VAN A").andExpect(status().isOk());
        refunds().andExpect(jsonPath("$.data[0].recipient.bankCode").value("970436"))
                .andExpect(jsonPath("$.data[0].recipient.accountLast4").value("6789"));
    }

    private void cancel() {
        listener.receive(fixtures.record(
                fixtures.cancelled(group.bigOrder(), group.groupId(), group.buyerId(), RefundFixtures.BIG)));
    }

    private ResultActions refunds() throws Exception {
        return perform(get("/api/v1/refunds").param("orderId", group.bigOrder().toString())
                .header("Authorization", "Bearer support")).andExpect(status().isOk());
    }

    private ResultActions saveAccount(String bankCode, String number, String holder) throws Exception {
        return perform(put("/api/v1/payments/refund-account/me").header("Authorization", "Bearer buyer")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bankCode\":\"" + bankCode + "\",\"accountNumber\":\"" + number
                        + "\",\"accountHolderName\":\"" + holder + "\"}"));
    }

    private ResultActions perform(RequestBuilder request) throws Exception {
        try {
            return fixtures.traced(() -> {
                try {
                    return mvc.perform(request);
                } catch (Exception exception) {
                    throw new IllegalStateException(exception);
                }
            });
        } catch (IllegalStateException wrapped) {
            if (wrapped.getCause() instanceof Exception cause) throw cause;
            throw wrapped;
        }
    }

    private static Jwt token(String value, UUID userId, String role, List<String> privileges) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(userId.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600))
                .claim("roles", List.of(role)).claim("privileges", privileges).build();
    }
}
