package kg.inai.hackathon.controller;

import jakarta.servlet.http.HttpServletResponse;
import kg.inai.hackathon.dto.TeamScoreResult;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.*;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.*;
import kg.inai.hackathon.util.TimeUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin")
public class AdminController {

    private final HackathonService hackathonService;
    private final UserService userService;
    private final TeamService teamService;
    private final AssignmentService assignmentService;
    private final ScoringService scoringService;
    private final PlatformSettingService settingService;
    private final NotificationService notificationService;
    private final AuditService auditService;

    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final HackathonRepository hackathonRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final MentorDecisionRepository mentorDecisionRepository;
    private final JuryAssignmentRepository juryAssignmentRepository;
    private final JuryScoreRepository juryScoreRepository;
    private final AuditLogRepository auditLogRepository;
    private final SupportTicketRepository supportTicketRepository;

    public AdminController(HackathonService hackathonService,
                           UserService userService,
                           TeamService teamService,
                           AssignmentService assignmentService,
                           ScoringService scoringService,
                           PlatformSettingService settingService,
                           NotificationService notificationService,
                           AuditService auditService,
                           UserRepository userRepository,
                           UserRoleRepository userRoleRepository,
                           HackathonRepository hackathonRepository,
                           TeamRepository teamRepository,
                           TeamMemberRepository teamMemberRepository,
                           SubmissionRepository submissionRepository,
                           MentorAssignmentRepository mentorAssignmentRepository,
                           MentorDecisionRepository mentorDecisionRepository,
                           JuryAssignmentRepository juryAssignmentRepository,
                           JuryScoreRepository juryScoreRepository,
                           AuditLogRepository auditLogRepository,
                           SupportTicketRepository supportTicketRepository) {
        this.hackathonService = hackathonService;
        this.userService = userService;
        this.teamService = teamService;
        this.assignmentService = assignmentService;
        this.scoringService = scoringService;
        this.settingService = settingService;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.hackathonRepository = hackathonRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.submissionRepository = submissionRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.mentorDecisionRepository = mentorDecisionRepository;
        this.juryAssignmentRepository = juryAssignmentRepository;
        this.juryScoreRepository = juryScoreRepository;
        this.auditLogRepository = auditLogRepository;
        this.supportTicketRepository = supportTicketRepository;
    }

    private User getAdmin(Authentication auth) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) auth.getPrincipal();
        return userRepository.findById(p.getUser().getId()).orElse(p.getUser());
    }

    // А-1. Дашборд администратора
    @GetMapping({"", "/dashboard"})
    public String dashboard(@RequestParam(required = false) Long hackathonId, Model model) {
        List<Hackathon> allHackathons = hackathonService.getAllForAdmin();
        Hackathon selected = null;
        if (hackathonId != null) {
            selected = allHackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null);
        } else if (!allHackathons.isEmpty()) {
            selected = allHackathons.get(0);
        }
        model.addAttribute("hackathons", allHackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("recentAudit", auditLogRepository.findTop10ByOrderByCreatedAtDesc());

        if (selected != null) {
            Long hId = selected.getId();
            List<Team> teams = teamRepository.findByHackathonIdOrderByCreatedAtDesc(hId);
            long participantsCount = teamMemberRepository.countByTeamHackathonId(hId);
            long teamsTotal = teams.size();
            long submittedCount = teams.stream().filter(t -> t.getStatus().isAtLeastSubmitted()).count();
            long unassignedCount = assignmentService.getUnassignedSubmittedTeams(hId).size();
            long inReviewCount = teams.stream().filter(t -> t.getStatus() == TeamStatus.IN_REVIEW).count();
            long approvedCount = teams.stream().filter(t -> t.getStatus().isAtLeastApproved()).count();
            long rejectedCount = teams.stream().filter(t -> t.getStatus() == TeamStatus.REJECTED).count();
            long scoredCount = teams.stream().filter(t -> t.getStatus() == TeamStatus.SCORED || t.getStatus() == TeamStatus.WINNER).count();

            model.addAttribute("participantsCount", participantsCount);
            model.addAttribute("teamsTotal", teamsTotal);
            model.addAttribute("submittedCount", submittedCount);
            model.addAttribute("unassignedCount", unassignedCount);
            model.addAttribute("inReviewCount", inReviewCount);
            model.addAttribute("approvedCount", approvedCount);
            model.addAttribute("rejectedCount", rejectedCount);
            model.addAttribute("scoredCount", scoredCount);

            // Mentor progress
            long hoursToMentorDeadline = Duration.between(Instant.now(), selected.getMentorDeadline()).toHours();
            List<Map<String, Object>> mentorProgress = new ArrayList<>();
            for (User m : assignmentService.getMentorsForHackathon(hId)) {
                List<MentorAssignment> assigned = mentorAssignmentRepository.findByMentorIdAndTeamHackathonIdAndActiveTrue(m.getId(), hId);
                long rev = assigned.stream().filter(ma -> ma.getTeam().getStatus() != TeamStatus.IN_REVIEW
                        && ma.getTeam().getStatus() != TeamStatus.SUBMITTED).count();
                int pct = assigned.isEmpty() ? 0 : (int) ((rev * 100.0) / assigned.size());
                boolean alert = hoursToMentorDeadline < 24 && !assigned.isEmpty() && rev < (assigned.size() / 2.0);
                List<Double> reviewHours = new ArrayList<>();
                for (MentorAssignment ma : assigned) {
                    mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(ma.getTeam().getId()).stream()
                            .filter(d -> d.getMentor().getId().equals(m.getId()))
                            .findFirst()
                            .ifPresent(d -> {
                                double hrs = Math.max(0.0, Duration.between(ma.getAssignedAt(), d.getDecidedAt()).toMinutes() / 60.0);
                                reviewHours.add(hrs);
                            });
                }
                String avgHours = reviewHours.isEmpty() ? "—"
                        : String.format(Locale.US, "%.1f ч", reviewHours.stream().mapToDouble(Double::doubleValue).average().orElse(0));
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("mentor", m);
                row.put("assigned", assigned.size());
                row.put("reviewed", rev);
                row.put("remaining", assigned.size() - rev);
                row.put("percent", pct);
                row.put("alert", alert);
                row.put("avgHours", avgHours);
                mentorProgress.add(row);
            }
            model.addAttribute("mentorProgress", mentorProgress);

            // Jury progress
            List<Map<String, Object>> juryProgress = new ArrayList<>();
            for (User j : assignmentService.getJuryForHackathon(hId)) {
                int expected = selected.getJuryMode() == JuryMode.POOLS
                        ? juryAssignmentRepository.findByJuryId(j.getId()).stream()
                        .filter(ja -> ja.getTeam().getHackathon().getId().equals(hId)).toList().size()
                        : (int) approvedCount;
                List<JuryScore> judgeScores = juryScoreRepository.findByJuryIdAndDraftFalse(j.getId()).stream()
                        .filter(s -> s.getTeam().getHackathon().getId().equals(hId))
                        .toList();
                long done = judgeScores.stream()
                        .map(s -> s.getTeam().getId()).distinct().count();
                int pct = expected == 0 ? 0 : (int) Math.min(100, (done * 100.0) / expected);
                String avgGiven = judgeScores.isEmpty() ? "—"
                        : String.format(Locale.US, "%.1f%%", judgeScores.stream()
                        .mapToDouble(s -> (s.getScore() * 100.0) / Math.max(1, s.getCriterion().getMaxScore()))
                        .average().orElse(0));
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("jury", j);
                row.put("done", done);
                row.put("expected", expected);
                row.put("percent", pct);
                row.put("avgScore", avgGiven);
                juryProgress.add(row);
            }
            model.addAttribute("juryProgress", juryProgress);

            // Institution distribution (TZ 10.4)
            Map<String, Long> instCounts = teams.stream()
                    .collect(Collectors.groupingBy(t -> t.getTeamlead().getInstitution(), Collectors.counting()));
            model.addAttribute("institutionStats", instCounts);

            // Score stats (TZ 10.4)
            List<TeamScoreResult> results = scoringService.calculateResults(hId).stream()
                    .filter(r -> r.getJuryCount() > 0).toList();
            if (!results.isEmpty()) {
                List<Double> vals = results.stream().map(r -> r.getTotalScore().doubleValue()).sorted().toList();
                double avg = vals.stream().mapToDouble(Double::doubleValue).average().orElse(0);
                double median = vals.size() % 2 == 0
                        ? (vals.get(vals.size() / 2 - 1) + vals.get(vals.size() / 2)) / 2.0
                        : vals.get(vals.size() / 2);
                model.addAttribute("avgScore", String.format(Locale.US, "%.2f", avg));
                model.addAttribute("medianScore", String.format(Locale.US, "%.2f", median));
                model.addAttribute("bestScore", vals.get(vals.size() - 1));
                model.addAttribute("worstScore", vals.get(0));
            }
        }
        return "admin/dashboard";
    }

    // А-2. Список хакатонов
    @GetMapping("/hackathons")
    public String hackathons(Model model) {
        List<Hackathon> list = hackathonService.getAllForAdmin();
        Map<Long, Long> teamCounts = new HashMap<>();
        Map<Long, Long> memberCounts = new HashMap<>();
        for (Hackathon h : list) {
            teamCounts.put(h.getId(), teamRepository.countByHackathonId(h.getId()));
            memberCounts.put(h.getId(), teamMemberRepository.countByTeamHackathonId(h.getId()));
        }
        model.addAttribute("hackathons", list);
        model.addAttribute("teamCounts", teamCounts);
        model.addAttribute("memberCounts", memberCounts);
        model.addAttribute("statuses", HackathonStatus.values());
        return "admin/hackathons";
    }

    // А-3. Создание / редактирование хакатона
    @GetMapping("/hackathons/new")
    public String newHackathon(Model model) {
        Hackathon h = new Hackathon();
        Instant now = Instant.now();
        h.setRegStart(now);
        h.setRegDeadline(now.plus(3, ChronoUnit.DAYS));
        h.setSubmitDeadline(now.plus(7, ChronoUnit.DAYS));
        h.setMentorDeadline(now.plus(9, ChronoUnit.DAYS));
        h.setJuryStart(now.plus(10, ChronoUnit.DAYS));
        h.setJuryDeadline(now.plus(12, ChronoUnit.DAYS));
        h.setResultsDate(now.plus(13, ChronoUnit.DAYS));
        h.setCriteria(hackathonService.defaultCriteria(h));
        populateHackathonFormModel(model, h);
        return "admin/hackathon_form";
    }

    @GetMapping("/hackathons/{id}/edit")
    public String editHackathon(@PathVariable Long id, Model model) {
        Hackathon h = hackathonService.getById(id);
        if (h.getCriteria().isEmpty()) {
            h.setCriteria(hackathonService.defaultCriteria(h));
        }
        populateHackathonFormModel(model, h);
        return "admin/hackathon_form";
    }

    private void populateHackathonFormModel(Model model, Hackathon h) {
        model.addAttribute("hackathon", h);
        model.addAttribute("juryModes", JuryMode.values());
        model.addAttribute("regStartStr", TimeUtils.formatForInput(h.getRegStart()));
        model.addAttribute("regDeadlineStr", TimeUtils.formatForInput(h.getRegDeadline()));
        model.addAttribute("submitDeadlineStr", TimeUtils.formatForInput(h.getSubmitDeadline()));
        model.addAttribute("mentorDeadlineStr", TimeUtils.formatForInput(h.getMentorDeadline()));
        model.addAttribute("juryStartStr", TimeUtils.formatForInput(h.getJuryStart()));
        model.addAttribute("juryDeadlineStr", TimeUtils.formatForInput(h.getJuryDeadline()));
        model.addAttribute("resultsDateStr", TimeUtils.formatForInput(h.getResultsDate()));
    }

    @PostMapping("/hackathons/save")
    public String saveHackathon(@RequestParam(required = false) Long id,
                                @RequestParam String title,
                                @RequestParam String shortDescription,
                                @RequestParam String taskText,
                                @RequestParam(required = false) String bannerUrl,
                                @RequestParam String regStartStr,
                                @RequestParam String regDeadlineStr,
                                @RequestParam String submitDeadlineStr,
                                @RequestParam String mentorDeadlineStr,
                                @RequestParam String juryStartStr,
                                @RequestParam String juryDeadlineStr,
                                @RequestParam String resultsDateStr,
                                @RequestParam Short minTeamSize,
                                @RequestParam Short maxTeamSize,
                                @RequestParam Short mentorsPerTeam,
                                @RequestParam(defaultValue = "false") boolean autoStages,
                                @RequestParam JuryMode juryMode,
                                @RequestParam(defaultValue = "false") boolean showMentorCommentToJury,
                                @RequestParam(defaultValue = "false") boolean requireAllMentors,
                                @RequestParam(required = false) String checklistItems,
                                @RequestParam(value = "critName", required = false) List<String> critNames,
                                @RequestParam(value = "critDesc", required = false) List<String> critDescs,
                                @RequestParam(value = "critWeight", required = false) List<Short> critWeights,
                                @RequestParam(value = "critMax", required = false) List<Short> critMaxScores,
                                @RequestParam(defaultValue = "false") boolean publishNow,
                                Authentication auth,
                                RedirectAttributes ra) {
        User admin = getAdmin(auth);
        try {
            Hackathon form = new Hackathon();
            form.setId(id);
            form.setTitle(title);
            form.setShortDescription(shortDescription);
            form.setTaskText(taskText);
            form.setBannerUrl(bannerUrl);
            form.setRegStart(TimeUtils.parseFromBishkekInput(regStartStr));
            form.setRegDeadline(TimeUtils.parseFromBishkekInput(regDeadlineStr));
            form.setSubmitDeadline(TimeUtils.parseFromBishkekInput(submitDeadlineStr));
            form.setMentorDeadline(TimeUtils.parseFromBishkekInput(mentorDeadlineStr));
            form.setJuryStart(TimeUtils.parseFromBishkekInput(juryStartStr));
            form.setJuryDeadline(TimeUtils.parseFromBishkekInput(juryDeadlineStr));
            form.setResultsDate(TimeUtils.parseFromBishkekInput(resultsDateStr));
            form.setMinTeamSize(minTeamSize);
            form.setMaxTeamSize(maxTeamSize);
            form.setMentorsPerTeam(mentorsPerTeam);
            form.setAutoStages(autoStages);
            form.setJuryMode(juryMode);
            form.setShowMentorCommentToJury(showMentorCommentToJury);
            form.setRequireAllMentors(requireAllMentors);
            form.setChecklistItems(checklistItems);

            Hackathon saved = hackathonService.saveHackathon(admin, form, critNames, critDescs, critWeights, critMaxScores, publishNow);
            ra.addFlashAttribute("success", publishNow ? "Хакатон опубликован!" : "Хакатон сохранён");
            return "redirect:/admin/hackathons/" + saved.getId() + "/edit";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return id != null ? "redirect:/admin/hackathons/" + id + "/edit" : "redirect:/admin/hackathons/new";
        }
    }

    @PostMapping("/hackathons/{id}/publish")
    public String publishHackathon(@PathVariable Long id, Authentication auth, RedirectAttributes ra) {
        try {
            hackathonService.publish(getAdmin(auth), id);
            ra.addFlashAttribute("success", "Хакатон опубликован");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/hackathons";
    }

    @PostMapping("/hackathons/{id}/stage")
    public String changeStage(@PathVariable Long id, @RequestParam HackathonStatus status,
                              Authentication auth, RedirectAttributes ra) {
        try {
            hackathonService.changeStage(getAdmin(auth), id, status);
            ra.addFlashAttribute("success", "Этап изменён на «" + status.getLabel() + "»");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/hackathons";
    }

    @PostMapping("/hackathons/{id}/archive")
    public String archiveHackathon(@PathVariable Long id, @RequestParam String confirmTitle,
                                   Authentication auth, RedirectAttributes ra) {
        try {
            hackathonService.archive(getAdmin(auth), id, confirmTitle);
            ra.addFlashAttribute("success", "Хакатон перенесён в архив");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/hackathons";
    }

    @PostMapping("/hackathons/{id}/delete")
    public String deleteHackathon(@PathVariable Long id, @RequestParam String confirmTitle,
                                  Authentication auth, RedirectAttributes ra) {
        try {
            hackathonService.delete(getAdmin(auth), id, confirmTitle);
            ra.addFlashAttribute("success", "Хакатон удалён");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/hackathons";
    }

    // А-4. Участники (вся база)
    @GetMapping("/users")
    public String users(@RequestParam(required = false) String q,
                        @RequestParam(required = false) Role role,
                        @RequestParam(required = false) EducationType eduType,
                        @RequestParam(required = false) Boolean blocked,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        List<User> all = userRepository.findAll().stream()
                .filter(u -> q == null || q.isBlank()
                        || u.getFullName().toLowerCase().contains(q.toLowerCase())
                        || u.getEmail().toLowerCase().contains(q.toLowerCase())
                        || u.getPhone().contains(q))
                .filter(u -> role == null || u.getRoles().stream().anyMatch(r -> r.getRole() == role))
                .filter(u -> eduType == null || u.getEducationType() == eduType)
                .filter(u -> blocked == null || u.isBlocked() == blocked)
                .sorted(Comparator.comparing(User::getCreatedAt).reversed())
                .toList();

        int pageSize = 25;
        int totalPages = Math.max(1, (int) Math.ceil((double) all.size() / pageSize));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        List<User> slice = all.subList(safePage * pageSize, Math.min((safePage + 1) * pageSize, all.size()));

        Map<Long, List<Team>> userTeamsMap = new HashMap<>();
        for (User u : slice) {
            userTeamsMap.put(u.getId(), teamService.findUserTeams(u.getId()));
        }

        model.addAttribute("users", slice);
        model.addAttribute("userTeamsMap", userTeamsMap);
        model.addAttribute("q", q);
        model.addAttribute("role", role);
        model.addAttribute("eduType", eduType);
        model.addAttribute("blocked", blocked);
        model.addAttribute("currentPage", safePage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("allRoles", Role.values());
        model.addAttribute("eduTypes", EducationType.values());
        model.addAttribute("hackathons", hackathonService.getAllForAdmin());
        return "admin/users";
    }

    @GetMapping("/users/export")
    public void exportUsers(HttpServletResponse response) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=users.csv");
        response.getOutputStream().write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        PrintWriter w = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);
        w.println("ID;ФИО;Email;Телефон;УЗ;Статус;Дата регистрации");
        for (User u : userRepository.findAll()) {
            w.printf("%d;%s;%s;%s;%s;%s;%s%n",
                    u.getId(), u.getFullName(), u.getEmail(), u.getPhone(),
                    u.getEducationSummary(), u.isBlocked() ? "Заблокирован" : "Активен",
                    TimeUtils.formatBishkek(u.getCreatedAt()));
        }
        w.flush();
    }

    // А-5. Карточка участника
    @GetMapping("/users/{id}")
    public String userCard(@PathVariable Long id, Model model) {
        User u = userRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        model.addAttribute("user", u);
        model.addAttribute("userTeams", teamService.findUserTeams(id));
        model.addAttribute("history", auditLogRepository.findByActorIdOrderByCreatedAtDesc(id));
        model.addAttribute("hackathons", hackathonService.getAllForAdmin());
        model.addAttribute("allRoles", Role.values());
        model.addAttribute("eduTypes", EducationType.values());
        return "admin/user_card";
    }

    @PostMapping("/users/{id}/update")
    public String updateUser(@PathVariable Long id,
                             @RequestParam String fullName,
                             @RequestParam String email,
                             @RequestParam EducationType educationType,
                             @RequestParam String institution,
                             @RequestParam(required = false) Short grade,
                             @RequestParam(required = false) Short course,
                             @RequestParam(required = false) String faculty,
                             @RequestParam String phone,
                             @RequestParam(required = false) String telegram,
                             @RequestParam(required = false) String instagram,
                             @RequestParam(required = false) String extraInfo,
                             Authentication auth,
                             RedirectAttributes ra) {
        try {
            userService.adminUpdateUser(getAdmin(auth), id, fullName, email, educationType, institution,
                    grade, course, faculty, phone, telegram, instagram, extraInfo);
            ra.addFlashAttribute("success", "Данные участника обновлены");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users/" + id;
    }

    @PostMapping("/users/{id}/roles")
    public String grantRole(@PathVariable Long id,
                            @RequestParam Role role,
                            @RequestParam(required = false) Long hackathonId,
                            Authentication auth,
                            RedirectAttributes ra) {
        try {
            userService.grantRole(getAdmin(auth), id, role, hackathonId);
            ra.addFlashAttribute("success", "Роль «" + role.getLabel() + "» выдана");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users/" + id;
    }

    @PostMapping("/users/{id}/roles/revoke")
    public String revokeRole(@PathVariable Long id,
                             @RequestParam Long userRoleId,
                             Authentication auth,
                             RedirectAttributes ra) {
        try {
            userService.revokeRole(getAdmin(auth), userRoleId);
            ra.addFlashAttribute("success", "Роль отозвана");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users/" + id;
    }

    @PostMapping("/users/{id}/block")
    public String toggleBlock(@PathVariable Long id,
                              @RequestParam boolean blocked,
                              @RequestParam(required = false) String reason,
                              Authentication auth,
                              RedirectAttributes ra) {
        try {
            userService.setBlocked(getAdmin(auth), id, blocked, reason);
            ra.addFlashAttribute("success", blocked ? "Пользователь заблокирован" : "Пользователь разблокирован");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/users/" + id;
    }

    @PostMapping("/users/{id}/reset-password")
    public String adminResetPassword(@PathVariable Long id, Authentication auth, RedirectAttributes ra) {
        User u = userRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        String token = userService.createResetToken(u.getEmail());
        auditService.log(getAdmin(auth), "ADMIN_RESET_PWD", "user", id, null, "Отправлена ссылка сброса");
        ra.addFlashAttribute("success", "Одноразовая ссылка сброса отправлена пользователю (токен: " + token + ")");
        return "redirect:/admin/users/" + id;
    }

    @PostMapping("/users/{id}/delete")
    public String deleteUser(@PathVariable Long id, Authentication auth, RedirectAttributes ra) {
        try {
            userService.deleteUser(getAdmin(auth), id);
            ra.addFlashAttribute("success", "Учётная запись удалена");
            return "redirect:/admin/users";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/admin/users/" + id;
        }
    }

    // А-6. Команды
    @GetMapping("/teams")
    public String teams(@RequestParam(required = false) Long hackathonId,
                        @RequestParam(required = false) TeamStatus status,
                        @RequestParam(required = false) String q,
                        @RequestParam(required = false) String search,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        String query = (search != null && !search.isBlank()) ? search : q;
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        List<Team> teams = selected != null
                ? teamRepository.findByHackathonIdOrderByCreatedAtDesc(selected.getId()).stream()
                .filter(t -> status == null || t.getStatus() == status)
                .filter(t -> query == null || query.isBlank() || t.getName().toLowerCase().contains(query.toLowerCase()))
                .toList()
                : List.of();

        Map<Long, List<MentorAssignment>> mentorMap = new HashMap<>();
        Map<Long, MentorDecision> decisionMap = new HashMap<>();
        Map<Long, Submission> latestSubMap = new HashMap<>();
        for (Team t : teams) {
            mentorMap.put(t.getId(), mentorAssignmentRepository.findByTeamIdAndActiveTrue(t.getId()));
            mentorDecisionRepository.findTopByTeamIdOrderByDecidedAtDesc(t.getId()).ifPresent(d -> decisionMap.put(t.getId(), d));
            submissionRepository.findTopByTeamIdOrderByVersionDesc(t.getId()).ifPresent(s -> latestSubMap.put(t.getId(), s));
        }

        Map<String, Long> stats = new HashMap<>();
        stats.put("total", (long) teams.size());
        stats.put("submitted", teams.stream().filter(t -> t.getStatus() == TeamStatus.SUBMITTED).count());
        stats.put("approved", teams.stream().filter(t -> t.getStatus().isAtLeastApproved()).count());
        stats.put("rejected", teams.stream().filter(t -> t.getStatus() == TeamStatus.REJECTED).count());
        stats.put("winner", teams.stream().filter(t -> t.getStatus() == TeamStatus.WINNER).count());
        model.addAttribute("stats", stats);

        int pageSize = 20;
        int safePage = Math.max(0, page);
        int start = Math.min(safePage * pageSize, teams.size());
        int end = Math.min(start + pageSize, teams.size());
        Page<Team> teamsPage = new org.springframework.data.domain.PageImpl<>(
                teams.subList(start, end), PageRequest.of(safePage, pageSize), teams.size());

        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("teams", teamsPage);
        model.addAttribute("currentPage", teamsPage.getNumber());
        model.addAttribute("totalPages", Math.max(1, teamsPage.getTotalPages()));
        model.addAttribute("mentorMap", mentorMap);
        model.addAttribute("decisionMap", decisionMap);
        model.addAttribute("latestSubMap", latestSubMap);
        model.addAttribute("statuses", TeamStatus.values());
        model.addAttribute("selectedStatus", status);
        model.addAttribute("filterStatus", status);
        model.addAttribute("q", query);
        model.addAttribute("filterSearch", query);
        return "admin/teams";
    }

    @GetMapping("/teams/{id}")
    public String teamDetail(@PathVariable Long id, Model model) {
        Team team = teamService.getById(id);
        model.addAttribute("team", team);
        model.addAttribute("members", teamMemberRepository.findByTeamId(id));
        model.addAttribute("submissions", submissionRepository.findByTeamIdOrderByVersionDesc(id));
        model.addAttribute("mentorAssignments", mentorAssignmentRepository.findByTeamIdAndActiveTrue(id));
        model.addAttribute("decisions", mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(id));
        model.addAttribute("scores", juryScoreRepository.findByTeamIdAndDraftFalse(id));
        return "admin/team_card";
    }

    @PostMapping("/teams/{id}/leader")
    public String changeLeader(@PathVariable Long id, @RequestParam Long newLeaderId,
                               Authentication auth, RedirectAttributes ra) {
        try {
            teamService.changeTeamlead(getAdmin(auth), id, newLeaderId);
            ra.addFlashAttribute("success", "Тимлид команды изменён");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/teams/" + id;
    }

    @PostMapping("/teams/{id}/reopen")
    public String reopenRejected(@PathVariable Long id, @RequestParam(required = false) String reason,
                                 Authentication auth, RedirectAttributes ra) {
        try {
            teamService.reopenRejectedTeam(getAdmin(auth), id, reason);
            ra.addFlashAttribute("success", "Команда возвращена на проверку ментору");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/teams/" + id;
    }

    @PostMapping("/teams/{id}/disband")
    public String disbandTeam(@PathVariable Long id, Authentication auth, RedirectAttributes ra) {
        try {
            teamService.disbandTeam(getAdmin(auth), id);
            ra.addFlashAttribute("success", "Команда расформирована");
            return "redirect:/admin/teams";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/admin/teams/" + id;
        }
    }

    @GetMapping("/teams/export")
    public void exportTeams(@RequestParam Long hackathonId, HttpServletResponse response) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=teams.csv");
        response.getOutputStream().write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        PrintWriter w = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);
        w.println("ID;Название;Код;Тимлид;Участников;Статус;Дата создания");
        for (Team t : teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId)) {
            w.printf("%d;%s;%s;%s;%d;%s;%s%n",
                    t.getId(), t.getName(), t.getJoinCode(), t.getTeamlead().getFullName(),
                    t.getMembers().size(), t.getStatus().getLabel(), TimeUtils.formatBishkek(t.getCreatedAt()));
        }
        w.flush();
    }

    // А-7. Менторы
    @GetMapping("/mentors")
    public String mentors(@RequestParam(required = false) Long hackathonId, Model model) {
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        List<UserRole> mentorRoles = selected != null
                ? userRoleRepository.findByRoleAndHackathonId(Role.MENTOR, selected.getId())
                : List.of();
        List<User> mentors = mentorRoles.stream().map(UserRole::getUser).distinct().toList();

        Map<Long, Long> assignedCounts = new HashMap<>();
        Map<Long, Long> reviewedCounts = new HashMap<>();
        Map<Long, List<Team>> assignmentMap = new HashMap<>();
        if (selected != null) {
            for (UserRole ur : mentorRoles) {
                List<MentorAssignment> list = mentorAssignmentRepository
                        .findByMentorIdAndTeamHackathonIdAndActiveTrue(ur.getUser().getId(), selected.getId());
                long rev = list.stream().filter(ma -> ma.getTeam().getStatus() != TeamStatus.IN_REVIEW
                        && ma.getTeam().getStatus() != TeamStatus.SUBMITTED).count();
                assignedCounts.put(ur.getUser().getId(), (long) list.size());
                reviewedCounts.put(ur.getUser().getId(), rev);
                assignmentMap.put(ur.getUser().getId(), list.stream().map(MentorAssignment::getTeam).toList());
            }
        }

        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("mentors", mentors);
        model.addAttribute("mentorRoles", mentorRoles);
        model.addAttribute("assignmentMap", assignmentMap);
        model.addAttribute("assignedCounts", assignedCounts);
        model.addAttribute("reviewedCounts", reviewedCounts);
        model.addAttribute("allUsers", userRepository.findAll());
        return "admin/mentors";
    }

    @PostMapping("/mentors/grant")
    public String grantMentor(@RequestParam Long userId, @RequestParam Long hackathonId,
                              Authentication auth, RedirectAttributes ra) {
        try {
            userService.grantRole(getAdmin(auth), userId, Role.MENTOR, hackathonId);
            ra.addFlashAttribute("success", "Ментор назначен");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/mentors?hackathonId=" + hackathonId;
    }

    @PostMapping("/mentors/revoke")
    public String revokeMentor(@RequestParam Long userRoleId, @RequestParam Long hackathonId,
                               Authentication auth, RedirectAttributes ra) {
        try {
            userService.revokeRole(getAdmin(auth), userRoleId);
            ra.addFlashAttribute("success", "Роль ментора отозвана, нерассмотренные команды возвращены в нераспределённые");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/mentors?hackathonId=" + hackathonId;
    }

    // А-8. Распределение команд по менторам
    @GetMapping("/assignment")
    public String assignment(@RequestParam(required = false) Long hackathonId,
                             @RequestParam(defaultValue = "false") boolean previewAuto,
                             Model model) {
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);

        if (selected != null) {
            Long hId = selected.getId();
            List<Team> unassigned = assignmentService.getUnassignedSubmittedTeams(hId);
            List<Team> draftTeams = teamRepository.findByHackathonIdAndStatus(hId, TeamStatus.DRAFT);
            List<User> mentors = assignmentService.getMentorsForHackathon(hId);
            List<MentorAssignment> activeAssignments = mentorAssignmentRepository.findByTeamHackathonIdAndActiveTrue(hId);

            Map<Long, Long> mentorAssigned = new HashMap<>();
            Map<Long, Long> mentorReviewed = new HashMap<>();
            for (User m : mentors) {
                List<MentorAssignment> list = activeAssignments.stream()
                        .filter(ma -> ma.getMentor().getId().equals(m.getId())).toList();
                long rev = list.stream().filter(ma -> ma.getTeam().getStatus() != TeamStatus.IN_REVIEW
                        && ma.getTeam().getStatus() != TeamStatus.SUBMITTED).count();
                mentorAssigned.put(m.getId(), (long) list.size());
                mentorReviewed.put(m.getId(), rev);
            }

            List<Team> assignedTeams = activeAssignments.stream()
                    .map(MentorAssignment::getTeam).distinct().toList();
            Map<Long, User> assignmentMap = new HashMap<>();
            for (MentorAssignment ma : activeAssignments) {
                assignmentMap.putIfAbsent(ma.getTeam().getId(), ma.getMentor());
            }

            model.addAttribute("unassignedTeams", unassigned);
            model.addAttribute("assignedTeams", assignedTeams);
            model.addAttribute("assignmentMap", assignmentMap);
            model.addAttribute("draftCount", draftTeams.size());
            model.addAttribute("mentors", mentors);
            model.addAttribute("mentorAssigned", mentorAssigned);
            model.addAttribute("mentorReviewed", mentorReviewed);
            model.addAttribute("activeAssignments", activeAssignments);
            model.addAttribute("mentorDeadlinePassed", Instant.now().isAfter(selected.getMentorDeadline()));

            if (previewAuto) {
                try {
                    model.addAttribute("autoPreviewPlan", assignmentService.previewRoundRobin(hId));
                } catch (Exception ex) {
                    model.addAttribute("error", ex.getMessage());
                }
            }
        }
        return "admin/assignment";
    }

    @PostMapping("/assignment/assign")
    public String assignManual(@RequestParam Long hackathonId,
                               @RequestParam(value = "teamIds", required = false) List<Long> teamIds,
                               @RequestParam Long mentorId,
                               Authentication auth,
                               RedirectAttributes ra) {
        try {
            assignmentService.assignTeamsToMentor(getAdmin(auth), teamIds, mentorId);
            ra.addFlashAttribute("success", "Команды закреплены за ментором");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/auto/confirm")
    public String confirmAuto(@RequestParam Long hackathonId, Authentication auth, RedirectAttributes ra) {
        try {
            assignmentService.confirmRoundRobin(getAdmin(auth), hackathonId);
            ra.addFlashAttribute("success", "Команды распределены поровну между менторами");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/reassign")
    public String reassign(@RequestParam Long hackathonId, @RequestParam Long teamId, @RequestParam Long newMentorId,
                           Authentication auth, RedirectAttributes ra) {
        try {
            assignmentService.reassignTeam(getAdmin(auth), teamId, newMentorId);
            ra.addFlashAttribute("success", "Команда перекинута другому ментору");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/unassign")
    public String unassign(@RequestParam Long hackathonId, @RequestParam Long teamId,
                           Authentication auth, RedirectAttributes ra) {
        try {
            assignmentService.unassignTeam(getAdmin(auth), teamId);
            ra.addFlashAttribute("success", "Назначение снято");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    // А-9. Жюри
    @GetMapping("/jury")
    public String jury(@RequestParam(required = false) Long hackathonId, Model model) {
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("allUsers", userRepository.findAll());

        if (selected != null) {
            Long hId = selected.getId();
            List<UserRole> juryRoles = userRoleRepository.findByRoleAndHackathonId(Role.JURY, hId);
            List<Team> approvedTeams = teamRepository.findByHackathonIdAndStatusIn(hId,
                    List.of(TeamStatus.APPROVED, TeamStatus.SCORED, TeamStatus.WINNER));

            Map<Long, Long> assignedCounts = new HashMap<>();
            Map<Long, Long> scoredCounts = new HashMap<>();
            for (UserRole jr : juryRoles) {
                long uid = jr.getUser().getId();
                long expected = selected.getJuryMode() == JuryMode.POOLS
                        ? juryAssignmentRepository.findByJuryId(uid).stream()
                        .filter(ja -> ja.getTeam().getHackathon().getId().equals(hId)).count()
                        : approvedTeams.size();
                long done = juryScoreRepository.findByJuryIdAndDraftFalse(uid).stream()
                        .filter(s -> s.getTeam().getHackathon().getId().equals(hId))
                        .map(s -> s.getTeam().getId()).distinct().count();
                assignedCounts.put(uid, expected);
                scoredCounts.put(uid, done);
            }

            List<User> juryMembers = juryRoles.stream().map(UserRole::getUser).distinct().toList();
            List<JuryAssignment> rawPoolAssignments = juryAssignmentRepository.findByTeamHackathonId(hId);
            Map<Long, List<Team>> poolAssignmentsMap = new HashMap<>();
            for (JuryAssignment ja : rawPoolAssignments) {
                poolAssignmentsMap.computeIfAbsent(ja.getJury().getId(), k -> new ArrayList<>()).add(ja.getTeam());
            }

            model.addAttribute("juryMembers", juryMembers);
            model.addAttribute("juryRoles", juryRoles);
            model.addAttribute("teams", approvedTeams);
            model.addAttribute("approvedTeams", approvedTeams);
            model.addAttribute("assignedCounts", assignedCounts);
            model.addAttribute("scoredCounts", scoredCounts);
            model.addAttribute("poolAssignments", poolAssignmentsMap);
        }
        return "admin/jury";
    }

    @PostMapping("/jury/grant")
    public String grantJury(@RequestParam Long userId, @RequestParam Long hackathonId,
                            Authentication auth, RedirectAttributes ra) {
        try {
            userService.grantRole(getAdmin(auth), userId, Role.JURY, hackathonId);
            ra.addFlashAttribute("success", "Член жюри назначен");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/jury?hackathonId=" + hackathonId;
    }

    @PostMapping("/jury/revoke")
    public String revokeJury(@RequestParam Long userRoleId, @RequestParam Long hackathonId,
                             Authentication auth, RedirectAttributes ra) {
        try {
            userService.revokeRole(getAdmin(auth), userRoleId);
            ra.addFlashAttribute("success", "Роль жюри отозвана");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/jury?hackathonId=" + hackathonId;
    }

    @PostMapping("/jury/assign-pool")
    public String assignJuryPool(@RequestParam Long hackathonId, @RequestParam Long teamId, @RequestParam Long juryId,
                                 Authentication auth, RedirectAttributes ra) {
        try {
            assignmentService.assignTeamToJuryPool(getAdmin(auth), teamId, juryId);
            ra.addFlashAttribute("success", "Команда добавлена в пул жюри");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/jury?hackathonId=" + hackathonId;
    }

    // А-10. Результаты и публикация
    @GetMapping("/results")
    public String results(@RequestParam(required = false) Long hackathonId,
                          @RequestParam(defaultValue = "summary") String mode,
                          Model model) {
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("mode", mode);

        if (selected != null) {
            List<TeamScoreResult> results = scoringService.calculateResults(selected.getId());
            List<String> incompleteTeams = results.stream()
                    .filter(r -> !r.isFullyScored())
                    .map(r -> r.getTeam().getName())
                    .toList();
            model.addAttribute("results", results);
            model.addAttribute("incompleteTeams", incompleteTeams);
            model.addAttribute("criteria", selected.getCriteria());
        }
        return "admin/results";
    }

    @PostMapping("/results/publish")
    public String publishResults(@RequestParam Long hackathonId, Authentication auth, RedirectAttributes ra) {
        try {
            scoringService.publishResults(getAdmin(auth), hackathonId);
            ra.addFlashAttribute("success", "Результаты опубликованы! Лидерборд открыт участникам.");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/results?hackathonId=" + hackathonId;
    }

    @PostMapping("/results/unpublish")
    public String unpublishResults(@RequestParam Long hackathonId, @RequestParam String comment,
                                   Authentication auth, RedirectAttributes ra) {
        try {
            scoringService.unpublishResults(getAdmin(auth), hackathonId, comment);
            ra.addFlashAttribute("success", "Результаты сняты с публикации");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/results?hackathonId=" + hackathonId;
    }

    @PostMapping("/results/prize")
    public String setPrize(@RequestParam Long hackathonId, @RequestParam Long teamId,
                           @RequestParam(required = false) String prizePlace,
                           Authentication auth, RedirectAttributes ra) {
        try {
            scoringService.setPrizePlace(getAdmin(auth), teamId, prizePlace);
            ra.addFlashAttribute("success", "Призовое место обновлено");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/results?hackathonId=" + hackathonId;
    }

    @GetMapping("/results/export")
    public void exportResults(@RequestParam Long hackathonId, HttpServletResponse response) throws IOException {
        Hackathon h = hackathonService.getById(hackathonId);
        List<TeamScoreResult> results = scoringService.calculateResults(hackathonId);
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=results_hackathon_" + hackathonId + ".csv");
        response.getOutputStream().write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        PrintWriter w = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);
        StringBuilder header = new StringBuilder("Место;Команда;УЗ;Призовое место");
        for (Criterion c : h.getCriteria()) {
            header.append(";").append(c.getName()).append(" (ср.)");
        }
        header.append(";Итог");
        w.println(header);

        for (TeamScoreResult r : results) {
            StringBuilder line = new StringBuilder();
            line.append(r.getRank()).append(";")
                    .append(r.getTeam().getName()).append(";")
                    .append(r.getTeam().getTeamlead().getInstitution()).append(";")
                    .append(r.getTeam().getPrizePlace() != null ? r.getTeam().getPrizePlace() : "");
            for (Criterion c : h.getCriteria()) {
                BigDecimal avg = r.getCriterionAvgMap().getOrDefault(c.getId(), BigDecimal.ZERO);
                line.append(";").append(avg);
            }
            line.append(";").append(r.getTotalScore());
            w.println(line);
        }
        w.flush();
    }

    @GetMapping("/results/export-excel")
    public void exportResultsExcel(@RequestParam Long hackathonId, HttpServletResponse response) throws IOException {
        Hackathon h = hackathonService.getById(hackathonId);
        List<TeamScoreResult> results = scoringService.calculateResults(hackathonId);
        response.setContentType("application/vnd.ms-excel; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=results_hackathon_" + hackathonId + ".xls");
        PrintWriter w = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);

        w.println("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        w.println("<?mso-application progid=\"Excel.Sheet\"?>");
        w.println("<Workbook xmlns=\"urn:schemas-microsoft-com:office:spreadsheet\" xmlns:ss=\"urn:schemas-microsoft-com:office:spreadsheet\">");
        w.println("<Styles><Style ss:ID=\"hdr\"><Font ss:Bold=\"1\"/></Style></Styles>");
        w.println("<Worksheet ss:Name=\"Results\"><Table>");

        w.print("<Row>");
        writeXmlCell(w, "Место", true);
        writeXmlCell(w, "Команда", true);
        writeXmlCell(w, "УЗ", true);
        writeXmlCell(w, "Призовое место", true);
        for (Criterion c : h.getCriteria()) {
            writeXmlCell(w, c.getName() + " (ср.)", true);
        }
        writeXmlCell(w, "Итог", true);
        w.println("</Row>");

        for (TeamScoreResult r : results) {
            w.print("<Row>");
            writeXmlNumberCell(w, String.valueOf(r.getRank()));
            writeXmlCell(w, r.getTeam().getName(), false);
            writeXmlCell(w, r.getTeam().getTeamlead().getInstitution(), false);
            writeXmlCell(w, r.getTeam().getPrizePlace() != null ? r.getTeam().getPrizePlace() : "", false);
            for (Criterion c : h.getCriteria()) {
                BigDecimal avg = r.getCriterionAvgMap().getOrDefault(c.getId(), BigDecimal.ZERO);
                writeXmlNumberCell(w, avg.toPlainString());
            }
            writeXmlNumberCell(w, r.getTotalScore().toPlainString());
            w.println("</Row>");
        }
        w.println("</Table></Worksheet></Workbook>");
        w.flush();
    }

    private void writeXmlCell(PrintWriter w, String val, boolean header) {
        String style = header ? " ss:StyleID=\"hdr\"" : "";
        w.print("<Cell" + style + "><Data ss:Type=\"String\">" + escapeXml(val) + "</Data></Cell>");
    }

    private void writeXmlNumberCell(PrintWriter w, String num) {
        w.print("<Cell><Data ss:Type=\"Number\">" + escapeXml(num) + "</Data></Cell>");
    }

    private String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    // А-11. Журнал действий
    @GetMapping("/audit")
    public String audit(@RequestParam(required = false) String actor,
                        @RequestParam(required = false) String action,
                        @RequestParam(required = false) String entity,
                        @RequestParam(required = false) String dateFrom,
                        @RequestParam(required = false) String dateTo,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        Page<AuditLog> logsPage = auditLogRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, 25));
        List<AuditLog> filtered = logsPage.getContent().stream()
                .filter(l -> actor == null || actor.isBlank() || (l.getActorName() != null && l.getActorName().toLowerCase().contains(actor.toLowerCase())))
                .filter(l -> action == null || action.isBlank() || l.getAction().toLowerCase().contains(action.toLowerCase()))
                .filter(l -> entity == null || entity.isBlank() || (l.getEntity() != null && l.getEntity().equalsIgnoreCase(entity)))
                .toList();
        model.addAttribute("logs", filtered);
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", Math.max(1, logsPage.getTotalPages()));
        model.addAttribute("filterActor", actor);
        model.addAttribute("filterAction", action);
        model.addAttribute("filterEntity", entity);
        model.addAttribute("filterDateFrom", dateFrom);
        model.addAttribute("filterDateTo", dateTo);
        return "admin/audit";
    }

    @GetMapping("/audit/export")
    public void exportAudit(HttpServletResponse response) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=audit_log.csv");
        response.getOutputStream().write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        PrintWriter w = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);
        w.println("Время;Кто;Роль;Действие;Объект;ID;Было;Стало;IP");
        for (AuditLog l : auditLogRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            w.printf("%s;%s;%s;%s;%s;%s;%s;%s;%s%n",
                    TimeUtils.formatBishkek(l.getCreatedAt()),
                    l.getActorName(), l.getActorRole(), l.getAction(), l.getEntity(),
                    l.getEntityId() != null ? l.getEntityId() : "",
                    l.getOldValue() != null ? l.getOldValue().replace(";", ",") : "",
                    l.getNewValue() != null ? l.getNewValue().replace(";", ",") : "",
                    l.getIpAddress());
        }
        w.flush();
    }

    // А-12. Обращения в поддержку
    @GetMapping("/support")
    public String supportTickets(@RequestParam(required = false) String status,
                                 @RequestParam(defaultValue = "0") int page,
                                 Model model) {
        List<SupportTicket> allTickets = supportTicketRepository.findAllByOrderByCreatedAtDesc();

        // Filter by status if provided
        List<SupportTicket> filtered = status != null && !status.isBlank()
                ? allTickets.stream().filter(t -> t.getStatus() != null && t.getStatus().name().equals(status)).toList()
                : allTickets;

        // Pagination
        int pageSize = 20;
        int totalPages = Math.max(1, (int) Math.ceil((double) filtered.size() / pageSize));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        List<SupportTicket> slice = filtered.subList(safePage * pageSize, Math.min((safePage + 1) * pageSize, filtered.size()));

        // Count by status
        long countNew = allTickets.stream().filter(t -> t.getStatus() == TicketStatus.NEW).count();
        long countInProgress = allTickets.stream().filter(t -> t.getStatus() == TicketStatus.IN_PROGRESS).count();
        long countClosed = allTickets.stream().filter(t -> t.getStatus() == TicketStatus.CLOSED).count();

        model.addAttribute("tickets", slice);
        model.addAttribute("filterStatus", status);
        model.addAttribute("countNew", countNew);
        model.addAttribute("countInProgress", countInProgress);
        model.addAttribute("countClosed", countClosed);
        model.addAttribute("currentPage", safePage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("statuses", TicketStatus.values());
        return "admin/support";
    }

    @PostMapping("/support/{id}/reply")
    public String replyTicket(@PathVariable Long id,
                              @RequestParam String reply,
                              @RequestParam TicketStatus status,
                              Authentication auth,
                              RedirectAttributes ra) {
        SupportTicket ticket = supportTicketRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Обращение не найдено"));
        User admin = getAdmin(auth);
        ticket.setReply(reply.trim());
        ticket.setStatus(status);
        ticket.setAssignedTo(admin);
        if (status == TicketStatus.CLOSED) {
            ticket.setClosedAt(Instant.now());
        }
        supportTicketRepository.save(ticket);
        if (ticket.getUser() != null) {
            notificationService.notify(ticket.getUser(), "SUPPORT_REPLY",
                    "Ответ по обращению #" + ticket.getId() + ": " + ticket.getSubject(),
                    reply.trim());
        }
        auditService.log(admin, "SUPPORT_REPLY", "ticket", id, null, status.name());
        ra.addFlashAttribute("success", "Ответ отправлен");
        return "redirect:/admin/support";
    }

    // А-13. Настройки платформы
    @GetMapping("/settings")
    public String settings(Model model) {
        model.addAttribute("aboutText", settingService.get(PlatformSettingService.KEY_ABOUT, ""));
        model.addAttribute("partnersText", settingService.get(PlatformSettingService.KEY_PARTNERS, ""));
        model.addAttribute("faqText", settingService.get(PlatformSettingService.KEY_FAQ, ""));
        model.addAttribute("supportContacts", settingService.get(PlatformSettingService.KEY_SUPPORT_CONTACTS, ""));
        model.addAttribute("institutionsList", settingService.get(PlatformSettingService.KEY_INSTITUTIONS, ""));
        return "admin/settings";
    }

    @PostMapping("/settings")
    public String saveSettings(@RequestParam String aboutText,
                               @RequestParam String partnersText,
                               @RequestParam String faqText,
                               @RequestParam String supportContacts,
                               @RequestParam String institutionsList,
                               Authentication auth,
                               RedirectAttributes ra) {
        settingService.set(PlatformSettingService.KEY_ABOUT, aboutText);
        settingService.set(PlatformSettingService.KEY_PARTNERS, partnersText);
        settingService.set(PlatformSettingService.KEY_FAQ, faqText);
        settingService.set(PlatformSettingService.KEY_SUPPORT_CONTACTS, supportContacts);
        settingService.set(PlatformSettingService.KEY_INSTITUTIONS, institutionsList);
        auditService.log(getAdmin(auth), "SETTINGS_UPDATE", "platform", null, null, "Обновлены настройки платформы");
        ra.addFlashAttribute("success", "Настройки платформы сохранены");
        return "redirect:/admin/settings";
    }
}
