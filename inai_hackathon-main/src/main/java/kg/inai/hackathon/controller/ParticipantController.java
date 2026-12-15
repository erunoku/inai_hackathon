package kg.inai.hackathon.controller;

import jakarta.validation.Valid;
import kg.inai.hackathon.dto.TeamSubmitRequest;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Controller
public class ParticipantController {

    private final HackathonService hackathonService;
    private final TeamService teamService;
    private final UserService userService;
    private final MentorService mentorService;
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final MentorDecisionRepository mentorDecisionRepository;
    private final TeamCommentRepository teamCommentRepository;
    private final RateLimiterService rateLimiterService;

    public ParticipantController(HackathonService hackathonService,
                                 TeamService teamService,
                                 UserService userService,
                                 MentorService mentorService,
                                 NotificationService notificationService,
                                 UserRepository userRepository,
                                 TeamMemberRepository teamMemberRepository,
                                 SubmissionRepository submissionRepository,
                                 MentorAssignmentRepository mentorAssignmentRepository,
                                 MentorDecisionRepository mentorDecisionRepository,
                                 TeamCommentRepository teamCommentRepository,
                                 RateLimiterService rateLimiterService) {
        this.hackathonService = hackathonService;
        this.teamService = teamService;
        this.userService = userService;
        this.mentorService = mentorService;
        this.notificationService = notificationService;
        this.userRepository = userRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.submissionRepository = submissionRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.mentorDecisionRepository = mentorDecisionRepository;
        this.teamCommentRepository = teamCommentRepository;
        this.rateLimiterService = rateLimiterService;
    }

    private User getActor(Authentication auth) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) auth.getPrincipal();
        return userRepository.findById(p.getUser().getId()).orElse(p.getUser());
    }

    private boolean isAdmin(User user) {
        return user != null && user.getRoles().stream().anyMatch(r -> r.getRole() == Role.ADMIN);
    }

    private String initials(String fullName) {
        if (fullName == null || fullName.isBlank()) return "?";
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(java.util.Locale.ROOT);
        }
        return (parts[0].substring(0, 1) + parts[1].substring(0, 1)).toUpperCase(java.util.Locale.ROOT);
    }

    @GetMapping("/dashboard")
    public String dashboard(Authentication auth, Model model) {
        User user = getActor(auth);
        List<Hackathon> active = hackathonService.getPublicActiveHackathons();
        List<Team> myTeams = teamService.findUserTeams(user.getId());

        Hackathon nearest = active.isEmpty() ? null : active.get(0);
        boolean deadlineUrgent = false;
        if (nearest != null) {
            long hoursLeft = Duration.between(Instant.now(), nearest.getSubmitDeadline()).toHours();
            deadlineUrgent = hoursLeft >= 0 && hoursLeft < 24;
        }

        model.addAttribute("activeHackathons", active);
        model.addAttribute("myTeams", myTeams);
        model.addAttribute("nearestHackathon", nearest);
        model.addAttribute("deadlineUrgent", deadlineUrgent);
        return "participant/dashboard";
    }

    @GetMapping("/hackathons/{id}")
    public String hackathonDetail(@PathVariable Long id, Authentication auth, Model model) {
        User user = getActor(auth);
        Hackathon h = hackathonService.getById(id);
        Optional<Team> myTeam = teamService.findUserTeamInHackathon(id, user.getId());
        model.addAttribute("hackathon", h);
        model.addAttribute("myTeam", myTeam.orElse(null));
        model.addAttribute("isAdmin", isAdmin(user));
        return "participant/hackathon_detail";
    }

    @GetMapping("/teams/create")
    public String createTeamPage(@RequestParam(required = false) Long hackathonId, Authentication auth, Model model) {
        List<Hackathon> active = hackathonService.getPublicActiveHackathons();
        model.addAttribute("hackathons", active);
        model.addAttribute("selectedHackathonId", hackathonId != null ? hackathonId : (active.isEmpty() ? null : active.get(0).getId()));
        return "participant/team_create";
    }

    @PostMapping("/teams/create")
    public String createTeam(@RequestParam Long hackathonId,
                             @RequestParam String name,
                             Authentication auth,
                             RedirectAttributes ra) {
        User user = getActor(auth);
        try {
            Team team = teamService.createTeam(user, hackathonId, name);
            ra.addFlashAttribute("success", "Команда создана! Код для приглашения: " + team.getJoinCode());
            return "redirect:/teams/" + team.getId();
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/teams/create?hackathonId=" + hackathonId;
        }
    }

    @GetMapping("/teams/join")
    public String joinTeamPage(Authentication auth) {
        return "participant/team_join";
    }

    @PostMapping("/teams/join")
    public String joinTeam(@RequestParam String joinCode,
                           Authentication auth,
                           RedirectAttributes ra) {
        User user = getActor(auth);
        try {
            Team team = teamService.joinTeam(user, joinCode);
            ra.addFlashAttribute("success", "Вы успешно присоединились к команде «" + team.getName() + "»!");
            return "redirect:/teams/" + team.getId();
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/teams/join";
        }
    }

    @GetMapping("/teams/my")
    public String myTeamRedirect(Authentication auth) {
        User user = getActor(auth);
        List<Team> teams = teamService.findUserTeams(user.getId());
        if (teams.isEmpty()) {
            return "redirect:/dashboard";
        }
        return "redirect:/teams/" + teams.get(0).getId();
    }

    @GetMapping("/teams/{id}")
    public String teamProfile(@PathVariable Long id, Authentication auth, Model model) {
        User user = getActor(auth);
        Team team = teamService.getById(id);
        if (!teamMemberRepository.existsByTeamIdAndUserId(id, user.getId())) {
            throw new AccessDeniedException("Вы не состоите в этой команде");
        }

        boolean isTeamlead = team.getTeamlead().getId().equals(user.getId());
        Instant now = Instant.now();
        boolean beforeDeadline = !now.isAfter(team.getHackathon().getSubmitDeadline());
        boolean canSubmit = isTeamlead && beforeDeadline &&
                (team.getStatus().name().equals("DRAFT") || team.getStatus().name().equals("SUBMITTED") || team.getStatus().name().equals("REWORK"));

        List<Submission> submissions = submissionRepository.findByTeamIdOrderByVersionDesc(id);
        Submission latest = submissions.isEmpty() ? null : submissions.get(0);
        TeamSubmitRequest submitForm = new TeamSubmitRequest();
        if (latest != null) {
            submitForm.setVideoUrl(latest.getVideoUrl());
            submitForm.setPresentationUrl(latest.getPresentationUrl());
            submitForm.setProjectUrl(latest.getProjectUrl());
        }

        model.addAttribute("team", team);
        model.addAttribute("members", teamMemberRepository.findByTeamId(id));
        model.addAttribute("isTeamlead", isTeamlead);
        model.addAttribute("beforeDeadline", beforeDeadline);
        model.addAttribute("canSubmit", canSubmit);
        model.addAttribute("submissions", submissions);
        model.addAttribute("latestSubmission", latest);
        model.addAttribute("submitForm", submitForm);
        model.addAttribute("mentorAssignments", mentorAssignmentRepository.findByTeamIdAndActiveTrue(id));
        model.addAttribute("latestDecision", mentorDecisionRepository.findTopByTeamIdOrderByDecidedAtDesc(id).orElse(null));
        model.addAttribute("comments", teamCommentRepository.findByTeamIdOrderByCreatedAtAsc(id));
        return "participant/team_profile";
    }

    @PostMapping("/teams/{id}/submit")
    public String submitWork(@PathVariable Long id,
                             @Valid @ModelAttribute("submitForm") TeamSubmitRequest form,
                             BindingResult bindingResult,
                             Authentication auth,
                             RedirectAttributes ra) {
        if (bindingResult.hasErrors()) {
            ra.addFlashAttribute("error", bindingResult.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/teams/" + id;
        }
        User user = getActor(auth);
        if (!rateLimiterService.tryAcquire("submit:" + user.getId(), 10, Duration.ofMinutes(15))) {
            ra.addFlashAttribute("error", "Слишком частая отправка работы. Подождите несколько минут.");
            return "redirect:/teams/" + id;
        }
        try {
            Submission sub = teamService.submitWork(user, id, form);
            ra.addFlashAttribute("success", "Работа отправлена! Версия " + sub.getVersion());
        } catch (AccessDeniedException ex) {
            throw ex; // Returns 403 per TZ 6.9
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/teams/" + id;
    }

    @PostMapping("/teams/{id}/leave")
    public String leaveTeam(@PathVariable Long id, Authentication auth, RedirectAttributes ra) {
        User user = getActor(auth);
        try {
            teamService.leaveTeam(user, id);
            ra.addFlashAttribute("success", "Вы покинули команду");
            return "redirect:/dashboard";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/teams/" + id;
        }
    }

    @PostMapping("/teams/{id}/comment")
    public String addTeamComment(@PathVariable Long id,
                                 @RequestParam String body,
                                 Authentication auth,
                                 RedirectAttributes ra) {
        User user = getActor(auth);
        try {
            mentorService.addComment(user, id, body, false);
            ra.addFlashAttribute("success", "Сообщение отправлено");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/teams/" + id;
    }

    @GetMapping("/profile")
    public String profilePage(Authentication auth, Model model) {
        User user = getActor(auth);
        model.addAttribute("user", user);
        model.addAttribute("isAdmin", isAdmin(user));
        model.addAttribute("userInitials", initials(user.getFullName()));
        model.addAttribute("myTeams", teamService.findUserTeams(user.getId()));
        return "participant/profile";
    }

    @PostMapping("/profile")
    public String updateProfile(@RequestParam String fullName,
                                @RequestParam String institution,
                                @RequestParam(required = false) Short grade,
                                @RequestParam(required = false) Short course,
                                @RequestParam(required = false) String faculty,
                                @RequestParam(required = false) String telegram,
                                @RequestParam String phone,
                                @RequestParam(required = false) String instagram,
                                @RequestParam(required = false) String extraInfo,
                                Authentication auth,
                                RedirectAttributes ra) {
        User user = getActor(auth);
        try {
            userService.updateProfile(user, fullName, institution, grade, course, faculty, telegram, phone, instagram, extraInfo);
            ra.addFlashAttribute("success", "Профиль обновлён");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/profile";
    }

    @PostMapping("/notifications/read-all")
    public String markNotificationsRead(Authentication auth,
                                        @RequestHeader(value = "Referer", required = false) String referer) {
        User user = getActor(auth);
        notificationService.markAllRead(user.getId());
        return "redirect:" + (referer != null ? referer : "/dashboard");
    }
}
