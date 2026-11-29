package com.taskforge.controlplane.security.jwt;

import com.taskforge.controlplane.entity.AuthSession;
import com.taskforge.controlplane.repository.AuthSessionRepository;
import com.taskforge.controlplane.security.AuthenticatedUser;
import com.taskforge.controlplane.security.SecurityErrorHandlers;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenService tokenService;
    private final AuthSessionRepository sessionRepository;
    private final SecurityErrorHandlers errorHandlers;

    public JwtAuthenticationFilter(JwtTokenService tokenService, AuthSessionRepository sessionRepository,
                                   SecurityErrorHandlers errorHandlers) {
        this.tokenService = tokenService;
        this.sessionRepository = sessionRepository;
        this.errorHandlers = errorHandlers;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            chain.doFilter(request, response);
            return;
        }
        try {
            JwtTokenService.AccessClaims claims = tokenService.validate(authorization.substring(7));
            AuthSession session = sessionRepository.findActiveSessionWithUser(claims.sessionId(), Instant.now())
                    .filter(active -> active.getUser().getId().equals(claims.userId()))
                    .orElseThrow(InvalidAccessTokenException::new);
            var user = session.getUser();
            AuthenticatedUser principal = new AuthenticatedUser(user.getId(), claims.sessionId(), user.getUsername(), user.getEmail(), user.getRole(), user.getCreatedAt());
            var authentication = new UsernamePasswordAuthenticationToken(
                    principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            chain.doFilter(request, response);
        } catch (InvalidAccessTokenException exception) {
            SecurityContextHolder.clearContext();
            errorHandlers.commence(request, response,
                    new org.springframework.security.authentication.BadCredentialsException("Invalid access token"));
        }
    }
}
