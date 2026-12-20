package lk.coopfed.knoweb.kernel.internal.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import lk.coopfed.knoweb.kernel.api.ConfigRegistry;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-client rate limit for non-sync {@code /v1/**} API traffic (PRF-07): each authenticated
 * client gets {@code api.rate.calls_per_minute} calls per minute (600 by default in the
 * configuration register), returning RFC 9457 {@code 429 Too Many Requests} with
 * {@code Retry-After} once spent. Device sync routes under {@code /v1/sync/**} keep their own
 * stricter device/byte buckets in {@code SyncRateLimiter}.
 */
@Component
@Profile("web")
@Order(SecurityProperties.DEFAULT_FILTER_ORDER + 3)
public class ApiRateLimitFilter extends OncePerRequestFilter {

    static final String CONFIG_KEY = "api.rate.calls_per_minute";
    static final int DEFAULT_CALLS_PER_MINUTE = 600;
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final ConfigRegistry config;
    private final ProblemResponses problems;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final boolean enabled;
    private final Cache<String, TokenBucket> buckets =
            Caffeine.newBuilder().expireAfterAccess(Duration.ofHours(2)).build();

    @Autowired
    public ApiRateLimitFilter(
            ConfigRegistry config,
            ProblemResponses problems,
            ObjectMapper mapper,
            Clock clock,
            @Value("${coop-erp.api.rate-limit.enabled:true}") boolean enabled) {
        this.config = config;
        this.problems = problems;
        this.mapper = mapper;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !enabled
                || HttpMethod.OPTIONS.matches(request.getMethod())
                || !uri.startsWith("/v1/")
                || uri.startsWith("/v1/sync/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Duration wait = tryConsume(clientKey(request));
        if (!wait.isZero()) {
            writeRateLimited(request, response, wait);
            return;
        }
        chain.doFilter(request, response);
    }

    Duration tryConsume(String key) {
        Instant now = clock.instant();
        int perMinute = Math.max(1, config.getInt(CONFIG_KEY, null, DEFAULT_CALLS_PER_MINUTE));
        TokenBucket bucket = buckets.get(key, ignored -> new TokenBucket(now));
        synchronized (bucket) {
            bucket.refill(now, perMinute, MINUTE);
            Duration wait = bucket.waitFor(1, perMinute, MINUTE);
            if (!wait.isZero()) {
                return wait;
            }
            bucket.take(1);
            return Duration.ZERO;
        }
    }

    private void writeRateLimited(HttpServletRequest request, HttpServletResponse response, Duration wait)
            throws IOException {
        long retryAfterSeconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        ProblemDetail problem = problems.toProblem(
                new ProblemException("api.rate_limited", Map.of("retry_after", retryAfterSeconds)),
                request.getLocale());
        response.setStatus(problem.getStatus());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        mapper.writeValue(response.getWriter(), problem);
    }

    private static String clientKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            String azp = jwt.getToken().getClaimAsString("azp");
            String sub = jwt.getToken().getSubject();
            return "jwt:" + (azp == null ? "" : azp) + ":" + (sub == null ? auth.getName() : sub);
        }
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "principal:" + auth.getName();
        }
        String remote = request.getRemoteAddr();
        return "ip:" + (remote == null ? "unknown" : remote);
    }
}
