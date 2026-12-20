package com.urbanpulse.tracing;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void acceptsOnlyShortAlphanumericDashIds() {
        assertThat(CorrelationId.isValid("abc-123-XYZ")).isTrue();
        assertThat(CorrelationId.isValid("a".repeat(64))).isTrue();

        assertThat(CorrelationId.isValid(null)).isFalse();
        assertThat(CorrelationId.isValid("")).isFalse();
        assertThat(CorrelationId.isValid("a".repeat(65))).isFalse();
        assertThat(CorrelationId.isValid("abc\nINFO fake log line")).isFalse();
        assertThat(CorrelationId.isValid("abc def")).isFalse();
        assertThat(CorrelationId.isValid("id_with_underscore")).isFalse();
        assertThat(CorrelationId.isValid("<script>")).isFalse();
    }

    @Test
    void invalidIdIsReplacedWithUuid() {
        String id = CorrelationId.acceptOrGenerate("bad\r\nid");
        assertThat(UUID.fromString(id)).isNotNull();
    }

    @Test
    void putsIdInMdcDuringTheRequestAndClearsItAfter() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/complaints");
        request.addHeader(CorrelationId.HEADER, "client-id-42");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seenInChain.set(MDC.get(CorrelationId.MDC_KEY)));

        assertThat(seenInChain.get()).isEqualTo("client-id-42");
        assertThat(response.getHeader(CorrelationId.HEADER)).isEqualTo("client-id-42");
        assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
    }

    @Test
    void clearsMdcEvenWhenTheRequestFails() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/complaints");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            throw new ServletException("boom");
        })).isInstanceOf(ServletException.class);

        assertThat(MDC.get(CorrelationId.MDC_KEY)).isNull();
    }

    @Test
    void logsOneLinePerRequestWithoutFullTicketIdsOrQueryStrings(CapturedOutput output) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/public/tickets/UP-7K3M9QX2/feedback");
        request.setQueryString("token=secret-value");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> ((MockHttpServletResponse) res).setStatus(201));

        assertThat(output.getOut()).contains("POST /api/public/tickets/UP-***/feedback -> 201 in");
        assertThat(output.getOut()).doesNotContain("7K3M9QX2").doesNotContain("secret-value");
    }

    @Test
    void masksTicketIdsInPaths() {
        assertThat(CorrelationIdFilter.maskedPath("/api/public/tickets/up-water234")).isEqualTo("/api/public/tickets/UP-***");
        assertThat(CorrelationIdFilter.maskedPath("/api/complaints/7")).isEqualTo("/api/complaints/7");
    }

    @Test
    void scheduledWorkGetsItsOwnIdAndRestoresTheOldOne() {
        assertThat(CorrelationId.runWithNew("sla", CorrelationId::current)).startsWith("sla-");
        assertThat(CorrelationId.current()).isNull();

        MDC.put(CorrelationId.MDC_KEY, "outer");
        try {
            CorrelationId.runWithNew("sla", () -> null);
            assertThat(CorrelationId.current()).isEqualTo("outer");
        } finally {
            MDC.clear();
        }
    }
}
