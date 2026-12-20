package lk.coopfed.knoweb.kernel.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import lk.coopfed.knoweb.kernel.api.ConfigRegistry;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Tests {@link ApiRateLimitFilter} (PRF-07): 600 calls/minute per client from configuration,
 * HTTP 429 {@code api.rate_limited} with {@code Retry-After} once exceeded, per-client isolation,
 * refill after waiting, and skipping sync/OPTIONS/actuator requests.
 */
class ApiRateLimitFilterTest {

    private final MovableClock clock = new MovableClock();
    private final ConfigRegistry config = mock(ConfigRegistry.class);
    private final ProblemResponses problems = mock(ProblemResponses.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private ApiRateLimitFilter filter;

    @BeforeEach
    void setUp() {
        when(config.getInt(eq(ApiRateLimitFilter.CONFIG_KEY), any(), anyInt())).thenReturn(600);
        when(problems.toProblem(any(ProblemException.class), any(Locale.class))).thenAnswer(inv -> {
            ProblemException ex = inv.getArgument(0);
            ProblemDetail detail = ProblemDetail.forStatus(HttpStatus.TOO_MANY_REQUESTS);
            detail.setTitle("Too many API requests");
            detail.setProperty("code", ex.messageId());
            detail.setProperty("params", ex.parameters());
            return detail;
        });
        filter = new ApiRateLimitFilter(config, problems, mapper, clock, true);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsUpTo600CallsThenReturns429WithRetryAfterAndRefills() throws Exception {
        authenticateJwt("coop-erp-web", "user-1");
        AtomicInteger passed = new AtomicInteger();
        FilterChain chain = (req, res) -> passed.incrementAndGet();

        for (int i = 0; i < 600; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }
        assertThat(passed.get()).isEqualTo(600);

        MockHttpServletResponse limited = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), limited, chain);

        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(limited.getContentAsString()).contains("\"code\":\"api.rate_limited\"");
        assertThat(passed.get()).isEqualTo(600);

        clock.advance(Duration.ofSeconds(1));
        MockHttpServletResponse recovered = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), recovered, chain);
        assertThat(recovered.getStatus()).isEqualTo(200);
        assertThat(passed.get()).isEqualTo(601);
    }

    @Test
    void oneClientSpendingItsBucketDoesNotBlockAnotherClient() throws Exception {
        when(config.getInt(eq(ApiRateLimitFilter.CONFIG_KEY), any(), anyInt())).thenReturn(2);
        FilterChain chain = (req, res) -> {};

        authenticateJwt("coop-erp-web", "user-a");
        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse blocked = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), blocked, chain);
        assertThat(blocked.getStatus()).isEqualTo(429);

        authenticateJwt("coop-erp-web", "user-b");
        MockHttpServletResponse otherClient = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), otherClient, chain);
        assertThat(otherClient.getStatus()).isEqualTo(200);
    }

    @Test
    void skipsSyncOptionsAndNonApiPaths() {
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/v1/sync/heartbeat")))
                .isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("OPTIONS", "/v1/session")))
                .isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/actuator/health")))
                .isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/v1/session")))
                .isFalse();

        ApiRateLimitFilter disabled = new ApiRateLimitFilter(config, problems, mapper, clock, false);
        assertThat(disabled.shouldNotFilter(new MockHttpServletRequest("GET", "/v1/session")))
                .isTrue();
    }

    @Test
    void authenticatesNonJwtPrincipalWithoutError() throws Exception {
        when(config.getInt(eq(ApiRateLimitFilter.CONFIG_KEY), any(), anyInt())).thenReturn(1);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken("service-user", "n/a", List.of()));
        FilterChain chain = (req, res) -> {};

        MockHttpServletResponse first = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), first, chain);
        assertThat(first.getStatus()).isEqualTo(200);

        MockHttpServletResponse second = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/v1/session"), second, chain);
        assertThat(second.getStatus()).isEqualTo(429);
    }

    private static void authenticateJwt(String azp, String sub) {
        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "RS256")
                .claim("azp", azp)
                .subject(sub)
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-12-07T06:00:00Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
