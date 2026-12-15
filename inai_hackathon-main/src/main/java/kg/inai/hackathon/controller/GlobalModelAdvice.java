package kg.inai.hackathon.controller;

import jakarta.servlet.http.HttpServletRequest;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.NotificationService;
import kg.inai.hackathon.util.TimeUtils;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.Set;
import java.util.stream.Collectors;

@ControllerAdvice
public class GlobalModelAdvice {

    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final TimeUtils timeUtils;

    public GlobalModelAdvice(UserRepository userRepository,
                             NotificationService notificationService,
                             TimeUtils timeUtils) {
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.timeUtils = timeUtils;
    }

    @ModelAttribute
    public void addCommonAttributes(HttpServletRequest request, Authentication authentication, Model model) {
        model.addAttribute("timeUtils", timeUtils);
        boolean isAdminArea = request != null && request.getRequestURI() != null
                && request.getRequestURI().startsWith("/admin");
        model.addAttribute("isAdminArea", isAdminArea);
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal principal) {
            User user = userRepository.findById(principal.getUser().getId()).orElse(principal.getUser());
            model.addAttribute("currentUser", user);
            Set<Role> roles = user.getRoles().stream().map(r -> r.getRole()).collect(Collectors.toSet());
            model.addAttribute("userRolesSet", roles);
            model.addAttribute("unreadCount", notificationService.countUnread(user.getId()));
            model.addAttribute("recentNotifications", notificationService.getRecentForUser(user.getId()));
        }
    }
}

