package com.petlife.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.petlife.common.ApiResponse;
import com.petlife.mapper.AccountMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;

@Configuration
public class SecurityConfiguration {
  @Bean
  PasswordEncoder passwords() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  SecretKeySpec jwtKey(@Value("${petlife.jwt-secret}") String secret) {
    byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < 32)
      throw new IllegalStateException("JWT_SECRET must contain at least 32 bytes");
    return new SecretKeySpec(bytes, "HmacSHA256");
  }

  @Bean
  JwtEncoder encoder(SecretKeySpec key) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(key));
  }

  @Bean
  JwtDecoder decoder(SecretKeySpec key, AccountMapper accounts) {
    var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    OAuth2TokenValidator<Jwt> current =
        jwt -> {
          try {
            var a = accounts.selectById(Long.parseLong(jwt.getSubject()));
            if (a != null
                && Boolean.TRUE.equals(a.getEnabled())
                && a.getRole().equals(jwt.getClaimAsString("role"))
                && a.getTokenVersion().longValue()
                    == ((Number) jwt.getClaim("tokenVersion")).longValue()
                && jwt.getAudience().contains("petlife"))
              return OAuth2TokenValidatorResult.success();
          } catch (NumberFormatException | NullPointerException ex) {
            /* invalid claims */
          }
          return OAuth2TokenValidatorResult.failure(
              new OAuth2Error("invalid_token", "Token revoked or account disabled", null));
        };
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer("petlife"), current));
    return decoder;
  }

  @Bean
  SecurityFilterChain security(
      HttpSecurity http,
      ObjectMapper json,
      Environment env,
      @Value("${petlife.cors-origins}") String origins)
      throws Exception {
    var converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(
        jwt ->
            List.of(
                new org.springframework.security.core.authority.SimpleGrantedAuthority(
                    "ROLE_" + jwt.getClaimAsString("role"))));
    var cors = new CorsConfiguration();
    cors.setAllowedOrigins(Arrays.asList(origins.split(",")));
    cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
    cors.setExposedHeaders(List.of("X-Trace-Id"));
    var source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", cors);
    http.cors(c -> c.configurationSource(source))
        .csrf(c -> c.disable())
        .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    http.authorizeHttpRequests(
        a -> {
          a.requestMatchers(
                  "/api/v1/auth/register",
                  "/api/v1/chat/ws",
                  "/api/v1/auth/login",
                  "/api/v1/auth/merchant/login",
                  "/api/v1/public/**",
                  "/actuator/health")
              .permitAll();
          if (env.acceptsProfiles(org.springframework.core.env.Profiles.of("dev", "test")))
            a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
          a.requestMatchers("/api/v1/merchant/**")
              .hasRole("MERCHANT")
              .requestMatchers("/api/v1/me/**")
              .hasRole("USER")
              .anyRequest()
              .authenticated();
        });
    http.oauth2ResourceServer(
        o ->
            o.jwt(j -> j.jwtAuthenticationConverter(converter))
                .authenticationEntryPoint((r, s, e) -> write(s, json, 401, "UNAUTHENTICATED")));
    http.exceptionHandling(
        e ->
            e.authenticationEntryPoint((r, s, x) -> write(s, json, 401, "UNAUTHENTICATED"))
                .accessDeniedHandler((r, s, x) -> write(s, json, 403, "FORBIDDEN")));
    return http.build();
  }

  private void write(HttpServletResponse response, ObjectMapper json, int status, String code)
      throws java.io.IOException {
    response.setStatus(status);
    response.setContentType("application/json;charset=UTF-8");
    json.writeValue(
        response.getOutputStream(),
        new ApiResponse<>(code, status == 401 ? "请重新登录" : "无操作权限", null, MDC.get("traceId")));
  }
}
