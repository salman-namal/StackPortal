package com.stackportal.security.filter;

import com.stackportal.tenant.context.TenantContext;
import com.stackportal.entity.master.TenantStatus;
import com.stackportal.repository.master.TenantRepository;
import com.stackportal.repository.master.PlatformUserRepository;
import com.stackportal.service.user.UserService;
import com.stackportal.entity.tenant.User;
import com.stackportal.security.jwt.JwtService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserService userService;
    private final TenantRepository tenantRepository;
    private final PlatformUserRepository platformUserRepository;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || request.getRequestURI().startsWith(request.getContextPath() + "/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        final String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        final String jwt = authHeader.substring(7);
        final String username;
        final String scope;
        try {
            username = jwtService.extractUsername(jwt);
            scope = jwtService.getScopeFromToken(jwt);
        } catch (RuntimeException ex) {
            writeError(response, HttpStatus.UNAUTHORIZED, "Invalid or expired access token");
            return;
        }

        if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            if ("PLATFORM".equals(scope)) {
                authenticatePlatformRequest(request, response, filterChain, jwt, username);
                return;
            }

            if (isPlatformRoute(request)) {
                writeError(response, HttpStatus.FORBIDDEN, "Tenant tokens cannot access platform APIs");
                return;
            }
            Long tenantId = jwtService.getTenantIdFromToken(jwt);
            if (tenantId == null) {
                writeError(response, HttpStatus.UNAUTHORIZED, "Invalid JWT tenant claim");
                return;
            }
            if (tenantRepository.findById(tenantId)
                    .map(tenant -> tenant.getStatus() != TenantStatus.ACTIVE)
                    .orElse(true)) {
                writeError(response, HttpStatus.FORBIDDEN, "Tenant is inactive or does not exist");
                return;
            }

            String clientTenantHeader = request.getHeader("X-Tenant-ID");
            if (clientTenantHeader == null || clientTenantHeader.isBlank()) {
                clientTenantHeader = request.getHeader("x-tenant-id");
            }
            if (clientTenantHeader != null && !clientTenantHeader.isBlank() && !clientTenantHeader.trim().equals(String.valueOf(tenantId))) {
                writeError(response, HttpStatus.FORBIDDEN, "Tenant mismatch");
                return;
            }

            Long resolvedTenantId = TenantContext.getTenantId();
            if (resolvedTenantId != null && !resolvedTenantId.equals(tenantId)) {
                writeError(response, HttpStatus.FORBIDDEN, "Tenant mismatch");
                return;
            }

            TenantContext.setTenantId(tenantId);

            UserDetails userDetails;
            try { userDetails = userService.loadUserByUsername(username); }
            catch (org.springframework.security.core.userdetails.UsernameNotFoundException ex) {
                writeError(response, HttpStatus.UNAUTHORIZED, "Session expired. Please sign in again.");
                return;
            }
            if (userDetails instanceof User user && jwtService.getCredentialVersion(jwt) != user.getCredentialVersion()) {
                writeError(response, HttpStatus.UNAUTHORIZED, "Session expired. Please sign in again.");
                return;
            }
            if (userDetails.isEnabled() && jwtService.isTokenValid(jwt, userDetails.getUsername())) {
                UsernamePasswordAuthenticationToken authToken =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authToken);
            }
        }

        filterChain.doFilter(request, response);
    }

    private void authenticatePlatformRequest(HttpServletRequest request,
                                             HttpServletResponse response,
                                             FilterChain filterChain,
                                             String jwt,
                                             String username) throws IOException, ServletException {
        if (!isPlatformRoute(request)) {
            writeError(response, HttpStatus.FORBIDDEN, "Platform tokens cannot access tenant APIs");
            return;
        }
        var user = platformUserRepository.findByEmailIgnoreCaseOrUsernameIgnoreCase(username, username);
        if (user.isEmpty() || !user.get().isEnabled() || !jwtService.isTokenValid(jwt, user.get().getUsername())) {
            writeError(response, HttpStatus.UNAUTHORIZED, "Invalid platform access token");
            return;
        }
        UsernamePasswordAuthenticationToken authToken =
                new UsernamePasswordAuthenticationToken(user.get(), null, user.get().getAuthorities());
        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authToken);
        filterChain.doFilter(request, response);
    }

    private boolean isPlatformRoute(HttpServletRequest request) {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        return path.startsWith(contextPath + "/api/tenants")
                || path.startsWith(contextPath + "/api/platform/");
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"success\":false,\"message\":\"" + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\",\"data\":null}");
    }
}

