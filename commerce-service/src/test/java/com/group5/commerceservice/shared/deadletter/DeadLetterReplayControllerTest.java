package com.group5.commerceservice.shared.deadletter;

import com.group5.common_security.CurrentUser;
import com.group5.common_web.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeadLetterReplayControllerTest {
    private final CurrentUser admin = new CurrentUser(UUID.randomUUID(), Set.of("ADMIN"), Set.of());

    @Test
    void replayWrapsTheResultAndPassesTheCallerAsActor() throws Exception {
        DeadLetterReplayService service = mock(DeadLetterReplayService.class);
        UUID eventId = UUID.randomUUID();
        var letter = new DeadLetterReplayResult.DeadLetter(eventId, "AuctionWon", "auction-1", "nexus.auction.events",
                "auction-1", Instant.parse("2026-11-28T01:00:00Z"), "Catalog returned an invalid SKU response", 0, 4L,
                DeadLetterReplayResult.Status.REPLAYED);
        when(service.replay(any(), eq(admin.id()))).thenReturn(
                new DeadLetterReplayResult(false, 3, false, List.of(letter), List.of()));

        mvc(service).perform(post("/api/v1/orders/dead-letters/replay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventIds\":[\"" + eventId + "\"],\"dryRun\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.scanned").value(3))
                .andExpect(jsonPath("$.data.deadLetters[0].eventId").value(eventId.toString()))
                .andExpect(jsonPath("$.data.deadLetters[0].originalTopic").value("nexus.auction.events"))
                .andExpect(jsonPath("$.data.deadLetters[0].status").value("REPLAYED"));
    }

    @Test
    void replayWithoutEventIdsIsRejectedBeforeReadingKafka() throws Exception {
        @SuppressWarnings("unchecked")
        KafkaTemplate<byte[], byte[]> template = mock(KafkaTemplate.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<JsonMapper> mapper = mock(ObjectProvider.class);
        when(mapper.getIfAvailable(any())).thenReturn(JsonMapper.shared());
        var service = new DeadLetterReplayService(new KafkaProperties(), template, mapper);

        mvc(service).perform(post("/api/v1/orders/dead-letters/replay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dryRun\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMERCE_INVALID_DEAD_LETTER_REPLAY"));
        verifyNoInteractions(template);
    }

    @Test
    void moreThanOneHundredEventIdsAreRejected() throws Exception {
        DeadLetterReplayService service = mock(DeadLetterReplayService.class);
        String ids = IntStream.range(0, 101).mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                .collect(Collectors.joining(","));

        mvc(service).perform(post("/api/v1/orders/dead-letters/replay").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventIds\":[" + ids + "],\"dryRun\":false}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private MockMvc mvc(DeadLetterReplayService service) {
        return MockMvcBuilders.standaloneSetup(new DeadLetterReplayController(service))
                .setControllerAdvice(new GlobalExceptionHandler(null))
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override public boolean supportsParameter(MethodParameter parameter) {
                        return parameter.getParameterType() == CurrentUser.class;
                    }
                    @Override public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                            NativeWebRequest request, WebDataBinderFactory factory) { return admin; }
                }).build();
    }
}
