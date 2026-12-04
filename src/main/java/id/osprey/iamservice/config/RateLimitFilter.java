package id.osprey.iamservice.config;

import id.osprey.iamservice.adapter.rest.ErrorResponse;
import id.osprey.iamservice.domain.security.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Membatasi jumlah permintaan dari satu sumber dalam rentang waktu tertentu.
 *
 * Implementasi sekarang mendelegasikan pengecekan batas ke {@link RateLimiter},
 * yang secara default didukung oleh Redis (ADR-0030). Counter disimpan bersama
 * di Redis sehingga batas benar-benar berlaku lintas instance dalam deployment
 * multi-instance.
 *
 * Jika Redis tidak dikonfigurasi atau tidak tersedia, RateLimiter
 * implementasi akan fail-open (bolehkan permintaan) dan mencatat peringatan
 * ke log, sehingga ketersediaan layanan diutamakan.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final IamProperties properties;
    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    @Autowired
    public RateLimitFilter(IamProperties properties,
                           RateLimiter rateLimiter,
                           ObjectMapper objectMapper) {
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        if (isProtectedPath(request) && isRateLimited(request)) {
            log.warn("Rate limit triggered for {} on {}", clientKey(request), request.getRequestURI());
            writeTooManyRequests(request, response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Hanya endpoint autentikasi yang dilindungi rate limiter.
     */
    private boolean isProtectedPath(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/v1/auth/");
    }

    private boolean isRateLimited(HttpServletRequest request) {
        IamProperties.RateLimit limit = properties.rateLimit();
        if (limit == null || limit.maxRequests() <= 0) {
            return false;
        }

        return rateLimiter.isRateLimited(clientKey(request), request.getRequestURI());
    }

    /**
     * Kunci pembatasan diambil dari alamat IP.
     */
    private String clientKey(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    private void writeTooManyRequests(HttpServletRequest request, HttpServletResponse response)
            throws IOException {

        ErrorResponse body = ErrorResponse.of(
                HttpStatus.TOO_MANY_REQUESTS,
                "Too many requests, please retry later",
                request.getRequestURI(),
                null);

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType("application/json");
        objectMapper.writeValue(response.getWriter(), body);
    }
}
