package com.exportautomation.security;

import com.exportautomation.repository.RevokedAccessTokenRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    public static final String AUTH_ERROR_ATTR = "jwt_auth_error";

    private final JwtService jwtService;
    private final CustomUserDetailsService userDetailsService;
    private final RevokedAccessTokenRepository revokedAccessTokenRepository;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    public JwtAuthenticationFilter(JwtService jwtService,
                                   CustomUserDetailsService userDetailsService,
                                   RevokedAccessTokenRepository revokedAccessTokenRepository,
                                   AuthenticationEntryPoint authenticationEntryPoint) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
        this.revokedAccessTokenRepository = revokedAccessTokenRepository;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            Claims claims = jwtService.parseAndValidateAccessToken(token);
            String jti = claims.getId();
            if (jti != null && revokedAccessTokenRepository.existsByJti(jti)) {
                SecurityContextHolder.clearContext();
                request.setAttribute(AUTH_ERROR_ATTR, "Access token has been revoked");
                authenticationEntryPoint.commence(request, response,
                        new org.springframework.security.authentication.InsufficientAuthenticationException("Access token has been revoked"));
                return;
            }

            Long userId = jwtService.extractUserId(claims);
            UserPrincipal principal = userDetailsService.loadUserById(userId);
            if (!principal.isEnabled()) {
                SecurityContextHolder.clearContext();
                request.setAttribute(AUTH_ERROR_ATTR, "User account is disabled");
                authenticationEntryPoint.commence(request, response,
                        new org.springframework.security.authentication.DisabledException("User account is disabled"));
                return;
            }

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);

            filterChain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            SecurityContextHolder.clearContext();
            request.setAttribute(AUTH_ERROR_ATTR, "Access token has expired");
            authenticationEntryPoint.commence(request, response,
                    new org.springframework.security.authentication.CredentialsExpiredException("Access token has expired"));
        } catch (JwtException | IllegalArgumentException e) {
            SecurityContextHolder.clearContext();
            logger.debug("Invalid JWT token: {}", e.getMessage());
            request.setAttribute(AUTH_ERROR_ATTR, "Invalid access token");
            authenticationEntryPoint.commence(request, response,
                    new org.springframework.security.authentication.BadCredentialsException("Invalid access token"));
        } catch (Exception e) {
            SecurityContextHolder.clearContext();
            logger.debug("Authentication failed: {}", e.getMessage());
            request.setAttribute(AUTH_ERROR_ATTR, "Authentication failed");
            authenticationEntryPoint.commence(request, response,
                    new org.springframework.security.authentication.BadCredentialsException("Authentication failed"));
        }
    }
}
