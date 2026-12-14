package kg.inai.hackathon.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import kg.inai.hackathon.entity.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class TwoFactorFilter extends OncePerRequestFilter {

    private final TwoFactorService twoFactorService;

    public TwoFactorFilter(TwoFactorService twoFactorService) {
        this.twoFactorService = twoFactorService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path.startsWith("/2fa") || path.startsWith("/logout") || path.startsWith("/login")
                || path.startsWith("/css/") || path.startsWith("/js/") || path.startsWith("/h2-console")) {
            filterChain.doFilter(request, response);
            return;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal principal) {
            User user = principal.getUser();
            if (twoFactorService.requiresTwoFactor(user)) {
                HttpSession session = request.getSession(false);
                if (session == null || !twoFactorService.isVerified(session)) {
                    response.sendRedirect("/2fa");
                    return;
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
