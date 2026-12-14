package kg.inai.hackathon.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import kg.inai.hackathon.dto.RegisterRequest;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.EducationType;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.AuthHandlers;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.security.TwoFactorService;
import kg.inai.hackathon.service.PlatformSettingService;
import kg.inai.hackathon.service.RateLimiterService;
import kg.inai.hackathon.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final UserService userService;
    private final UserRepository userRepository;
    private final TwoFactorService twoFactorService;
    private final PlatformSettingService settingService;
    private final RateLimiterService rateLimiterService;

    public AuthController(UserService userService,
                          UserRepository userRepository,
                          TwoFactorService twoFactorService,
                          PlatformSettingService settingService,
                          RateLimiterService rateLimiterService) {
        this.userService = userService;
        this.userRepository = userRepository;
        this.twoFactorService = twoFactorService;
        this.settingService = settingService;
        this.rateLimiterService = rateLimiterService;
    }

    @GetMapping("/login")
    public String loginPage(@RequestParam(required = false) String error, Model model) {
        model.addAttribute("error", error);
        return "auth/login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        model.addAttribute("registerRequest", new RegisterRequest());
        model.addAttribute("educationTypes", EducationType.values());
        model.addAttribute("institutions", settingService.getInstitutions());
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("registerRequest") RegisterRequest req,
                           BindingResult bindingResult,
                           Model model,
                           RedirectAttributes ra) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("educationTypes", EducationType.values());
            model.addAttribute("institutions", settingService.getInstitutions());
            return "auth/register";
        }
        try {
            userService.register(req);
            ra.addFlashAttribute("success", "Регистрация прошла успешно! Войдите в систему.");
            return "redirect:/login";
        } catch (IllegalArgumentException ex) {
            model.addAttribute("error", ex.getMessage());
            model.addAttribute("educationTypes", EducationType.values());
            model.addAttribute("institutions", settingService.getInstitutions());
            return "auth/register";
        }
    }

    @GetMapping("/2fa")
    public String twoFactorPage(Authentication authentication, HttpSession session, Model model) {
        if (authentication == null || !(authentication.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal p)) {
            return "redirect:/login";
        }
        if (twoFactorService.isVerified(session)) {
            User user = userRepository.findById(p.getUser().getId()).orElse(p.getUser());
            return "redirect:" + AuthHandlers.resolveDefaultTargetUrl(user);
        }
        // For local prototype testing without SMTP, expose current session OTP hint
        model.addAttribute("demoOtpHint", session.getAttribute(TwoFactorService.SESSION_2FA_CODE));
        return "auth/two_factor";
    }

    @PostMapping("/2fa")
    public String verifyTwoFactor(@RequestParam String code,
                                  Authentication authentication,
                                  HttpSession session,
                                  RedirectAttributes ra) {
        if (authentication == null || !(authentication.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal p)) {
            return "redirect:/login";
        }
        if (twoFactorService.verifyCode(session, code)) {
            log.info("Проверка 2FA пройдена, userId={}", p.getUser().getId());
            User user = userRepository.findById(p.getUser().getId()).orElse(p.getUser());
            return "redirect:" + AuthHandlers.resolveDefaultTargetUrl(user);
        }
        log.warn("Ошибка проверки 2FA, userId={}", p.getUser().getId());
        String message = session.getAttribute(TwoFactorService.SESSION_2FA_CODE) == null
                ? "Код больше не действует. Нажмите «Отправить код повторно»."
                : "Неверный код подтверждения. Попробуйте ещё раз.";
        ra.addFlashAttribute("error", message);
        return "redirect:/2fa";
    }

    @PostMapping("/2fa/resend")
    public String resendTwoFactor(Authentication authentication, HttpSession session, RedirectAttributes ra) {
        if (authentication != null && authentication.getPrincipal() instanceof CustomUserDetailsService.CustomUserPrincipal p) {
            twoFactorService.issueCode(p.getUser(), session);
            ra.addFlashAttribute("success", "Новый одноразовый код отправлен на вашу почту");
        }
        return "redirect:/2fa";
    }

    @GetMapping("/forgot-password")
    public String forgotPasswordPage() {
        return "auth/forgot_password";
    }

    @PostMapping("/forgot-password")
    public String forgotPassword(@RequestParam String email, HttpServletRequest request, Model model) {
        log.info("Получен запрос на восстановление пароля");
        String forwarded = request.getHeader("X-Forwarded-For");
        String clientIp = (forwarded != null && !forwarded.isBlank())
                ? forwarded.split(",", 2)[0].trim()
                : request.getRemoteAddr();
        if (clientIp == null || clientIp.isBlank()) {
            clientIp = request.getRemoteAddr();
        }
        if (!rateLimiterService.tryAcquire("forgot:" + clientIp, 5, Duration.ofMinutes(15))) {
            log.warn("Превышен лимит запросов на восстановление пароля");
            model.addAttribute("error", "Слишком много запросов на восстановление пароля. Попробуйте через 15 минут.");
            return "auth/forgot_password";
        }
        userService.createResetToken(email);
        model.addAttribute("info", "Если указанный e-mail зарегистрирован, на него отправлена одноразовая ссылка для восстановления пароля (действует 30 минут).");
        return "auth/forgot_password";
    }

    @GetMapping("/reset-password")
    public String resetPasswordPage(@RequestParam String token, Model model) {
        model.addAttribute("token", token);
        return "auth/reset_password";
    }

    @PostMapping("/reset-password")
    public String resetPassword(@RequestParam String token,
                                @RequestParam String password,
                                @RequestParam String confirmPassword,
                                RedirectAttributes ra) {
        if (!password.equals(confirmPassword) || password.length() < 8) {
            ra.addFlashAttribute("error", "Пароли должны совпадать и содержать не менее 8 символов");
            return "redirect:/reset-password?token=" + token;
        }
        try {
            userService.resetPassword(token, password);
            ra.addFlashAttribute("success", "Пароль успешно изменён! Войдите с новым паролем.");
            return "redirect:/login";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/forgot-password";
        }
    }

    @GetMapping("/workspace")
    public String workspaceSelector(Authentication authentication, Model model) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) authentication.getPrincipal();
        User user = userRepository.findById(p.getUser().getId()).orElse(p.getUser());
        Set<Role> roles = user.getRoles().stream().map(r -> r.getRole()).collect(Collectors.toSet());
        model.addAttribute("roles", roles);
        model.addAttribute("isAdmin", roles.contains(Role.ADMIN));
        return "auth/workspace";
    }
}
