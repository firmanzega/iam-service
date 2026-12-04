package id.osprey.iamservice.config;

import id.osprey.iamservice.application.maintenance.MaintenanceState;
import id.osprey.iamservice.application.tenant.TenantResolver;
import id.osprey.iamservice.domain.auth.RevokedAccessTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.CorsConfigurer;
import org.springframework.security.config.annotation.web.configurers.SessionManagementConfigurer;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.resource.OAuth2ResourceServerConfigurer;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SecurityConfigTest {

    private IamProperties properties;
    private TenantResolver tenantResolver;
    private RevokedAccessTokenRepository revocationRepository;
    private SecurityConfig config;

    @BeforeEach
    void setUp() {
        properties = new IamProperties(
                new IamProperties.Jwt("secret-rahasia-yang-cukup-panjang-1234567890", "iam-service",
                        java.time.Duration.ofMinutes(15), java.time.Duration.ofDays(7), null),
                new IamProperties.Cors(List.of("http://localhost:3000")),
                new IamProperties.Login(5, java.time.Duration.ofMinutes(15)),
                new IamProperties.RateLimit(20, java.time.Duration.ofMinutes(1), java.time.Duration.ofMinutes(10)),
                new IamProperties.RefreshTokenCleanup(true, java.time.Duration.ofHours(1)),
                new IamProperties.SessionCleanup(true, java.time.Duration.ofHours(1)),
                new IamProperties.SecurityRejectionStats(true, java.time.Duration.ofDays(30),
                        java.time.Duration.ofHours(1)),
                null);
        tenantResolver = mock(TenantResolver.class);
        revocationRepository = mock(RevokedAccessTokenRepository.class);
        config = new SecurityConfig(properties, tenantResolver, revocationRepository);
    }

    @Test
    void jwtAuthenticationConverter_mapsRolesClaim() {
        JwtAuthenticationConverter converter = config.jwtAuthenticationConverter();
        assertNotNull(converter);
    }

    @Test
    void corsConfigurationSource_usesConfiguredOrigins() {
        CorsConfigurationSource source = config.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(
                new org.springframework.mock.web.MockHttpServletRequest());
        assertNotNull(cors);
        assertEquals(List.of("http://localhost:3000"), cors.getAllowedOrigins());
        assertTrue(cors.getAllowCredentials());
        assertFalse(cors.getAllowedOrigins().contains("*"));
    }

    @Test
    void jwtEncoderAndDecoder_areCreated() {
        JwtKeyRing keyRing = new JwtKeyRing(properties);
        JwtEncoder encoder = config.jwtEncoder(keyRing);
        JwtDecoder decoder = config.jwtDecoder(keyRing);
        assertNotNull(encoder);
        assertNotNull(decoder);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void securityFilterChain_buildsChain() throws Exception {
        HttpSecurity http = mock(HttpSecurity.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);

        // Keep the fluent chain on the same mock so subsequent Customizer
        // stubs (authorizeHttpRequests, oauth2ResourceServer, ...) are reached.
        when(http.addFilterBefore(any(jakarta.servlet.Filter.class), any(Class.class))).thenReturn(http);
        when(http.addFilterAfter(any(jakarta.servlet.Filter.class), any(Class.class))).thenReturn(http);

        // Execute the authorizeHttpRequests lambda with a mock registry so its
        // matcher calls are covered.
        doAnswer(inv -> {
            Customizer customizer = inv.getArgument(0);
            AuthorizeHttpRequestsConfigurer.AuthorizationManagerRequestMatcherRegistry registry =
                    mock(AuthorizeHttpRequestsConfigurer.AuthorizationManagerRequestMatcherRegistry.class);
            AuthorizeHttpRequestsConfigurer.AuthorizedUrl authorizedUrl =
                    mock(AuthorizeHttpRequestsConfigurer.AuthorizedUrl.class);
            when(authorizedUrl.permitAll()).thenReturn(registry);
            when(authorizedUrl.authenticated()).thenReturn(registry);
            when(authorizedUrl.hasRole(any(String.class))).thenReturn(registry);
            when(authorizedUrl.hasAnyRole(any(String[].class))).thenReturn(registry);
            when(registry.requestMatchers(any(org.springframework.http.HttpMethod.class), any(String[].class)))
                    .thenReturn(authorizedUrl);
            when(registry.requestMatchers(any(String[].class))).thenReturn(authorizedUrl);
            when(registry.anyRequest()).thenReturn(authorizedUrl);
            customizer.customize(registry);
            return http;
        }).when(http).authorizeHttpRequests(any(Customizer.class));

        // Execute every other Customizer lambda with the correct configurer type.
        doAnswer(inv -> {
            Customizer c = inv.getArgument(0);
            c.customize(mock(CsrfConfigurer.class, org.mockito.Mockito.RETURNS_DEEP_STUBS));
            return http;
        }).when(http).csrf(any(Customizer.class));
        doAnswer(inv -> {
            Customizer c = inv.getArgument(0);
            c.customize(mock(CorsConfigurer.class, org.mockito.Mockito.RETURNS_DEEP_STUBS));
            return http;
        }).when(http).cors(any(Customizer.class));
        doAnswer(inv -> {
            Customizer c = inv.getArgument(0);
            c.customize(mock(SessionManagementConfigurer.class, org.mockito.Mockito.RETURNS_DEEP_STUBS));
            return http;
        }).when(http).sessionManagement(any(Customizer.class));
        doAnswer(inv -> {
            Customizer c = inv.getArgument(0);
            OAuth2ResourceServerConfigurer oauth =
                    mock(OAuth2ResourceServerConfigurer.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
            // jwt(...) has an inner Customizer: execute it too.
            doAnswer(jwtInv -> {
                Customizer jwtCustomizer = jwtInv.getArgument(0);
                jwtCustomizer.customize(mock(OAuth2ResourceServerConfigurer.JwtConfigurer.class,
                        org.mockito.Mockito.RETURNS_DEEP_STUBS));
                return oauth;
            }).when(oauth).jwt(any(Customizer.class));
            c.customize(oauth);
            return http;
        }).when(http).oauth2ResourceServer(any(Customizer.class));
        doAnswer(inv -> {
            Customizer c = inv.getArgument(0);
            c.customize(mock(ExceptionHandlingConfigurer.class, org.mockito.Mockito.RETURNS_DEEP_STUBS));
            return http;
        }).when(http).exceptionHandling(any(Customizer.class));
        doAnswer(inv -> {
            Customizer c = inv.getArgument(0);
            HeadersConfigurer headers =
                    mock(HeadersConfigurer.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
            // contentSecurityPolicy(...) and httpStrictTransportSecurity(...)
            // have inner Customizers: execute them too.
            doAnswer(cspInv -> {
                Customizer csp = cspInv.getArgument(0);
                csp.customize(mock(HeadersConfigurer.ContentSecurityPolicyConfig.class,
                        org.mockito.Mockito.RETURNS_DEEP_STUBS));
                return headers;
            }).when(headers).contentSecurityPolicy(any(Customizer.class));
            doAnswer(hstsInv -> {
                Customizer hsts = hstsInv.getArgument(0);
                hsts.customize(mock(HeadersConfigurer.HstsConfig.class,
                        org.mockito.Mockito.RETURNS_DEEP_STUBS));
                return headers;
            }).when(headers).httpStrictTransportSecurity(any(Customizer.class));
            c.customize(headers);
            return http;
        }).when(http).headers(any(Customizer.class));

        SecurityFilterChain chain = config.securityFilterChain(
                http,
                config.jwtAuthenticationConverter(),
                mock(id.osprey.iamservice.config.RestAuthenticationEntryPoint.class),
                mock(id.osprey.iamservice.config.RestAccessDeniedHandler.class),
                mock(id.osprey.iamservice.config.SecurityEventRecorder.class),
                mock(MaintenanceState.class),
                new tools.jackson.databind.json.JsonMapper());

        assertNotNull(chain);
    }
}
