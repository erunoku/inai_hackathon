package kg.inai.hackathon.controller;

import jakarta.servlet.http.HttpServletResponse;
import kg.inai.hackathon.dto.TeamScoreResult;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.*;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.*;
import kg.inai.hackathon.util.CsvExportHelper;
import kg.inai.hackathon.util.TimeUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
    private final SupportMessageRepository supportMessageRepository;
    private final TeamCommentRepository teamCommentRepository;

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
                           SupportTicketRepository supportTicketRepository,
                           SupportMessageRepository supportMessageRepository,
                           TeamCommentRepository teamCommentRepository) {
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
        this.supportMessageRepository = supportMessageRepository;
        this.teamCommentRepository = teamCommentRepository;
    }

    private User getAdmin(Authentication auth) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) auth.getPrincipal();
        return userRepository.findById(p.getUser().getId()).orElse(p.getUser());
    }

    /** Поисковая строка без лишних пробелов; null, если пусто. */
    private static String normalizeSearch(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Null-безопасная проверка вхождения; needleLower уже в нижнем регистре. */
    private static boolean containsIgnoreCase(String haystack, String needleLower) {
        return haystack != null && haystack.toLowerCase().contains(needleLower);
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
        // Этапы для ручного переключения: «Завершён» и «Архив» — только своими действиями
        model.addAttribute("stageOptions", List.of(HackathonStatus.DRAFT, HackathonStatus.PUBLISHED,
                HackathonStatus.RUNNING, HackathonStatus.MENTORING, HackathonStatus.JUDGING));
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
                                @RequestParam(value = "bannerFile", required = false) MultipartFile bannerFile,
                                @RequestParam(defaultValue = "false") boolean clearBanner,
                                @RequestParam(required = false) String bannerBadge,
                                @RequestParam(required = false) String bannerLocation,
                                @RequestParam(required = false) String bannerTheme,
                                @RequestParam(required = false) String bannerAudience,
                                @RequestParam(required = false) String bannerOrganizer,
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
            String effectiveBannerUrl = (bannerUrl != null && !bannerUrl.isBlank()) ? bannerUrl.trim() : null;
            if (clearBanner) {
                effectiveBannerUrl = null;
            }
            if (bannerFile != null && !bannerFile.isEmpty()) {
                effectiveBannerUrl = storeBannerFile(bannerFile);
            }

            Hackathon form = new Hackathon();
            form.setId(id);
            form.setTitle(title);
            form.setShortDescription(shortDescription);
            form.setTaskText(taskText);
            form.setBannerUrl(effectiveBannerUrl);
            form.setBannerBadge(bannerBadge);
            form.setBannerLocation(bannerLocation);
            form.setBannerTheme(bannerTheme);
            form.setBannerAudience(bannerAudience);
            form.setBannerOrganizer(bannerOrganizer);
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

    private String storeBannerFile(MultipartFile file) throws IOException {
        if (file.getSize() > 2L * 1024 * 1024) {
            throw new IllegalArgumentException("Допустимы только изображения PNG, JPG, WEBP или GIF до 2 МБ");
        }
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase(Locale.ROOT) : "";
        String ext = switch (contentType) {
            case "image/png" -> ".png";
            case "image/jpeg", "image/jpg" -> ".jpg";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            default -> throw new IllegalArgumentException("Допустимы только изображения PNG, JPG, WEBP или GIF до 2 МБ");
        };
        Path dir = Paths.get("data", "uploads", "banners").toAbsolutePath().normalize();
        Files.createDirectories(dir);
        String filename = UUID.randomUUID() + ext;
        Files.copy(file.getInputStream(), dir.resolve(filename), StandardCopyOption.REPLACE_EXISTING);
        return "/uploads/banners/" + filename;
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
        String query = normalizeSearch(q);
        String queryLower = query != null ? query.toLowerCase() : null;
        List<User> all = userRepository.findAll().stream()
                .filter(u -> queryLower == null
                        || containsIgnoreCase(u.getFullName(), queryLower)
                        || containsIgnoreCase(u.getEmail(), queryLower)
                        || (u.getPhone() != null && u.getPhone().contains(query)))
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
        model.addAttribute("q", query);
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
        StringBuilder csv = new StringBuilder();
        csv.append(CsvExportHelper.row("ID", "ФИО", "Email", "Телефон", "УЗ", "Статус", "Дата регистрации"));
        for (User u : userRepository.findAll()) {
            csv.append(CsvExportHelper.row(
                    u.getId(), u.getFullName(), u.getEmail(), u.getPhone(),
                    u.getEducationSummary(), u.isBlocked() ? "Заблокирован" : "Активен",
                    TimeUtils.formatBishkek(u.getCreatedAt())));
        }
        CsvExportHelper.writeCsvResponse(response, "users.csv", csv.toString());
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
        // Пароль и токен администратор не видит (ТЗ 7.5, правило 2): ссылка уходит только на почту пользователя
        userService.createResetToken(u.getEmail());
        auditService.log(getAdmin(auth), "ADMIN_RESET_PWD", "user", id, null, "Отправлена ссылка сброса");
        ra.addFlashAttribute("success", "Одноразовая ссылка для сброса пароля отправлена на почту пользователя");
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
        String searchNorm = normalizeSearch(search);
        String query = searchNorm != null ? searchNorm : normalizeSearch(q);
        String queryLower = query != null ? query.toLowerCase() : null;
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        List<Team> teams = selected != null
                ? teamRepository.findByHackathonIdOrderByCreatedAtDesc(selected.getId()).stream()
                .filter(t -> status == null || t.getStatus() == status)
                .filter(t -> queryLower == null || containsIgnoreCase(t.getName(), queryLower))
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
        List<Submission> submissions = submissionRepository.findByTeamIdOrderByVersionDesc(id);
        List<MentorAssignment> mentorAssignments = mentorAssignmentRepository.findByTeamIdAndActiveTrue(id);
        List<JuryScore> scores = juryScoreRepository.findByTeamIdAndDraftFalse(id);

        model.addAttribute("team", team);
        model.addAttribute("members", teamMemberRepository.findByTeamId(id));
        model.addAttribute("submissions", submissions);
        model.addAttribute("submission", submissions.isEmpty() ? null : submissions.get(0));
        model.addAttribute("mentorAssignments", mentorAssignments);
        model.addAttribute("currentMentor", mentorAssignments.isEmpty() ? null : mentorAssignments.get(0).getMentor());
        model.addAttribute("decisions", mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(id));
        model.addAttribute("comments", teamCommentRepository.findByTeamIdOrderByCreatedAtAsc(id));
        model.addAttribute("scores", scores);
        model.addAttribute("juryScores", scores);
        return "admin/team_card";
    }

    @PostMapping({"/teams/{id}/leader", "/teams/{id}/change-leader"})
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

    @PostMapping("/teams/{id}/set-prize")
    public String setTeamPrize(@PathVariable Long id,
                               @RequestParam(required = false) String place,
                               @RequestParam(required = false) String prizePlace,
                               Authentication auth,
                               RedirectAttributes ra) {
        try {
            String effectivePlace = prizePlace != null ? prizePlace : place;
            scoringService.setPrizePlace(getAdmin(auth), id, effectivePlace);
            ra.addFlashAttribute("success", "Призовое место обновлено");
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
        StringBuilder csv = new StringBuilder();
        csv.append(CsvExportHelper.row("ID", "Название", "Код", "Тимлид", "Участников", "Статус", "Дата создания"));
        for (Team t : teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId)) {
            csv.append(CsvExportHelper.row(
                    t.getId(), t.getName(), t.getJoinCode(), t.getTeamlead().getFullName(),
                    t.getMembers().size(), t.getStatus().getLabel(), TimeUtils.formatBishkek(t.getCreatedAt())));
        }
        CsvExportHelper.writeCsvResponse(response, "teams.csv", csv.toString());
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

        List<User> allUsers = userRepository.findAll();
        List<User> candidates = List.of();
        if (selected != null) {
            Set<Long> existingMentorIds = mentors.stream().map(User::getId).collect(Collectors.toSet());
            Long hId = selected.getId();
            candidates = allUsers.stream()
                    .filter(u -> !existingMentorIds.contains(u.getId()))
                    .filter(u -> !teamMemberRepository.existsByTeamHackathonIdAndUserId(hId, u.getId()))
                    .toList();
        }

        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("mentors", mentors);
        model.addAttribute("mentorRoles", mentorRoles);
        model.addAttribute("assignmentMap", assignmentMap);
        model.addAttribute("assignedCounts", assignedCounts);
        model.addAttribute("reviewedCounts", reviewedCounts);
        model.addAttribute("allUsers", allUsers);
        model.addAttribute("candidates", candidates);
        return "admin/mentors";
    }

    @PostMapping("/mentors/grant")
    public String grantMentor(@RequestParam(required = false) Long userId, @RequestParam Long hackathonId,
                              Authentication auth, RedirectAttributes ra) {
        if (userId == null) {
            ra.addFlashAttribute("error", "Выберите пользователя из списка");
            return "redirect:/admin/mentors?hackathonId=" + hackathonId;
        }
        try {
            userService.grantRole(getAdmin(auth), userId, Role.MENTOR, hackathonId);
            ra.addFlashAttribute("success", "Ментор назначен");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/mentors?hackathonId=" + hackathonId;
    }

    @PostMapping("/mentors/revoke")
    public String revokeMentor(@RequestParam(required = false) Long userRoleId,
                               @RequestParam(required = false) Long mentorId,
                               @RequestParam Long hackathonId,
                               Authentication auth, RedirectAttributes ra) {
        try {
            Long effectiveRoleId = userRoleId;
            if (effectiveRoleId == null && mentorId != null) {
                effectiveRoleId = userRoleRepository.findByUserIdAndRoleAndHackathonId(mentorId, Role.MENTOR, hackathonId)
                        .map(UserRole::getId)
                        .orElseThrow(() -> new IllegalArgumentException("Роль ментора не найдена"));
            }
            if (effectiveRoleId == null) {
                throw new IllegalArgumentException("Не указан ментор для отзыва роли");
            }
            userService.revokeRole(getAdmin(auth), effectiveRoleId);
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
            Map<Long, Set<Long>> teamActiveMentorIds = new HashMap<>();
            for (MentorAssignment ma : activeAssignments) {
                assignmentMap.putIfAbsent(ma.getTeam().getId(), ma.getMentor());
                teamActiveMentorIds.computeIfAbsent(ma.getTeam().getId(), k -> new HashSet<>())
                        .add(ma.getMentor().getId());
            }

            List<Team> allHackathonTeams = new ArrayList<>(teamRepository.findByHackathonIdOrderByCreatedAtDesc(hId));
            allHackathonTeams.sort(Comparator.comparing(Team::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(Team::getId, Comparator.nullsLast(Comparator.naturalOrder())));
            List<Team> teamsWithoutBlock = allHackathonTeams.stream()
                    .filter(t -> t.getMentorBlock() == null || t.getMentorBlock().isBlank())
                    .toList();
            Map<String, List<Team>> blocksMap = AssignmentService.groupTeamsByBlock(allHackathonTeams);
            Map<String, User> blockMentorMap = new LinkedHashMap<>();
            Map<String, String> blockMentorSummary = new LinkedHashMap<>();
            for (Map.Entry<String, List<Team>> entry : blocksMap.entrySet()) {
                List<Team> blockTeams = entry.getValue();
                Set<Long> distinctMentorIds = new LinkedHashSet<>();
                boolean allHaveAssignment = true;
                for (Team t : blockTeams) {
                    Set<Long> mIds = teamActiveMentorIds.getOrDefault(t.getId(), Set.of());
                    if (mIds.isEmpty()) {
                        allHaveAssignment = false;
                    } else {
                        distinctMentorIds.addAll(mIds);
                    }
                }
                if (allHaveAssignment && distinctMentorIds.size() == 1) {
                    Long commonId = distinctMentorIds.iterator().next();
                    User commonMentor = assignmentMap.values().stream()
                            .filter(u -> u.getId().equals(commonId))
                            .findFirst()
                            .orElseGet(() -> userRepository.findById(commonId).orElse(null));
                    blockMentorMap.put(entry.getKey(), commonMentor);
                    if (commonMentor != null) {
                        blockMentorSummary.put(entry.getKey(), commonMentor.getFullName());
                    }
                } else if (!distinctMentorIds.isEmpty()) {
                    blockMentorSummary.put(entry.getKey(), "Назначено частично / разные менторы");
                }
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
            model.addAttribute("allHackathonTeams", allHackathonTeams);
            model.addAttribute("teamsWithoutBlock", teamsWithoutBlock);
            model.addAttribute("blocksMap", blocksMap);
            model.addAttribute("blockMentorMap", blockMentorMap);
            model.addAttribute("blockMentorSummary", blockMentorSummary);
            model.addAttribute("existingBlockNames", new ArrayList<>(blocksMap.keySet()));
            model.addAttribute("blockCount", blocksMap.size());

            if (previewAuto) {
                try {
                    Map<Team, List<User>> multiPlan = assignmentService.previewRoundRobinMulti(hId);
                    Map<Team, User> singlePlan = new LinkedHashMap<>();
                    List<Map<String, Object>> roundRobinPreview = new ArrayList<>();
                    for (Map.Entry<Team, List<User>> entry : multiPlan.entrySet()) {
                        if (!entry.getValue().isEmpty()) {
                            singlePlan.put(entry.getKey(), entry.getValue().get(0));
                        }
                        for (User m : entry.getValue()) {
                            Map<String, Object> row = new LinkedHashMap<>();
                            row.put("team", entry.getKey());
                            row.put("mentor", m);
                            roundRobinPreview.add(row);
                        }
                    }
                    model.addAttribute("autoPreviewPlan", singlePlan);
                    model.addAttribute("roundRobinPreview", roundRobinPreview);
                } catch (Exception ex) {
                    model.addAttribute("error", ex.getMessage());
                }
            }
        }
        return "admin/assignment";
    }

    @PostMapping("/assignment/round-robin-preview")
    public String previewRoundRobin(@RequestParam Long hackathonId) {
        return "redirect:/admin/assignment?hackathonId=" + hackathonId + "&previewAuto=true";
    }

    @PostMapping("/assignment/assign")
    public String assignManual(@RequestParam Long hackathonId,
                               @RequestParam(value = "teamIds", required = false) List<Long> teamIds,
                               @RequestParam(value = "teamId", required = false) Long teamId,
                               @RequestParam Long mentorId,
                               Authentication auth,
                               RedirectAttributes ra) {
        try {
            List<Long> effectiveTeamIds = new ArrayList<>();
            if (teamIds != null) {
                effectiveTeamIds.addAll(teamIds);
            }
            if (teamId != null && !effectiveTeamIds.contains(teamId)) {
                effectiveTeamIds.add(teamId);
            }
            assignmentService.assignTeamsToMentor(getAdmin(auth), effectiveTeamIds, mentorId);
            ra.addFlashAttribute("success", "Команды закреплены за ментором");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping({"/assignment/auto/confirm", "/assignment/round-robin-confirm"})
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

    @PostMapping("/assignment/blocks/auto-split")
    public String autoSplitBlocks(@RequestParam Long hackathonId,
                                  @RequestParam(defaultValue = "BY_MENTORS") String mode,
                                  @RequestParam(required = false) Integer blockSize,
                                  @RequestParam(required = false) Integer blockCount,
                                  @RequestParam(defaultValue = "false") boolean onlyWithoutBlock,
                                  Authentication auth,
                                  RedirectAttributes ra) {
        try {
            int created = assignmentService.autoSplitIntoBlocks(getAdmin(auth), hackathonId, mode, blockSize, blockCount, onlyWithoutBlock);
            ra.addFlashAttribute("success", "Команды разделены на блоки (" + created + ")");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/blocks/move")
    public String moveTeamsToBlock(@RequestParam Long hackathonId,
                                   @RequestParam(value = "teamIds", required = false) List<Long> teamIds,
                                   @RequestParam(required = false) String blockName,
                                   @RequestParam(required = false) String customBlockName,
                                   Authentication auth,
                                   RedirectAttributes ra) {
        try {
            String effectiveBlock = (customBlockName != null && !customBlockName.isBlank())
                    ? customBlockName.trim()
                    : blockName;
            assignmentService.setTeamsBlock(getAdmin(auth), hackathonId, teamIds, effectiveBlock);
            String label = (effectiveBlock == null || effectiveBlock.isBlank())
                    ? "Команды убраны из блока"
                    : "Команды перенесены в «" + effectiveBlock.trim() + "»";
            ra.addFlashAttribute("success", label);
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/blocks/assign")
    public String assignBlockToMentor(@RequestParam Long hackathonId,
                                      @RequestParam String blockName,
                                      @RequestParam Long mentorId,
                                      Authentication auth,
                                      RedirectAttributes ra) {
        try {
            assignmentService.assignBlockToMentor(getAdmin(auth), hackathonId, blockName, mentorId);
            ra.addFlashAttribute("success", "Блок «" + blockName + "» закреплён за ментором");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/blocks/auto-assign")
    public String autoAssignBlocks(@RequestParam Long hackathonId,
                                   Authentication auth,
                                   RedirectAttributes ra) {
        try {
            int count = assignmentService.assignAllBlocksAuto(getAdmin(auth), hackathonId);
            ra.addFlashAttribute("success", count > 0
                    ? "Блоки автоматически распределены между менторами (" + count + ")"
                    : "Все блоки уже имеют назначенных менторов");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/blocks/unassign")
    public String unassignBlock(@RequestParam Long hackathonId,
                                @RequestParam String blockName,
                                Authentication auth,
                                RedirectAttributes ra) {
        try {
            assignmentService.unassignBlock(getAdmin(auth), hackathonId, blockName);
            ra.addFlashAttribute("success", "Назначения менторов сняты с блока «" + blockName + "»");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/assignment?hackathonId=" + hackathonId;
    }

    @PostMapping("/assignment/blocks/clear")
    public String clearBlocks(@RequestParam Long hackathonId,
                              Authentication auth,
                              RedirectAttributes ra) {
        try {
            assignmentService.clearBlocks(getAdmin(auth), hackathonId);
            ra.addFlashAttribute("success", "Разбиение на блоки очищено");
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

            List<User> allUsers = userRepository.findAll();
            Set<Long> existingJuryIds = juryMembers.stream().map(User::getId).collect(Collectors.toSet());
            List<User> candidates = allUsers.stream()
                    .filter(u -> !existingJuryIds.contains(u.getId()))
                    .filter(u -> !teamMemberRepository.existsByTeamHackathonIdAndUserId(hId, u.getId()))
                    .toList();

            model.addAttribute("juryMembers", juryMembers);
            model.addAttribute("juryRoles", juryRoles);
            model.addAttribute("teams", approvedTeams);
            model.addAttribute("approvedTeams", approvedTeams);
            model.addAttribute("assignedCounts", assignedCounts);
            model.addAttribute("scoredCounts", scoredCounts);
            model.addAttribute("poolAssignments", poolAssignmentsMap);
            model.addAttribute("candidates", candidates);
        }
        return "admin/jury";
    }

    @PostMapping("/jury/grant")
    public String grantJury(@RequestParam(required = false) Long userId, @RequestParam Long hackathonId,
                            Authentication auth, RedirectAttributes ra) {
        if (userId == null) {
            ra.addFlashAttribute("error", "Выберите пользователя из списка");
            return "redirect:/admin/jury?hackathonId=" + hackathonId;
        }
        try {
            userService.grantRole(getAdmin(auth), userId, Role.JURY, hackathonId);
            ra.addFlashAttribute("success", "Член жюри назначен");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/jury?hackathonId=" + hackathonId;
    }

    @PostMapping("/jury/revoke")
    public String revokeJury(@RequestParam(required = false) Long userRoleId,
                             @RequestParam(required = false) Long juryId,
                             @RequestParam Long hackathonId,
                             Authentication auth, RedirectAttributes ra) {
        try {
            Long effectiveRoleId = userRoleId;
            if (effectiveRoleId == null && juryId != null) {
                effectiveRoleId = userRoleRepository.findByUserIdAndRoleAndHackathonId(juryId, Role.JURY, hackathonId)
                        .map(UserRole::getId)
                        .orElseThrow(() -> new IllegalArgumentException("Роль жюри не найдена"));
            }
            if (effectiveRoleId == null) {
                throw new IllegalArgumentException("Не указан член жюри для отзыва роли");
            }
            userService.revokeRole(getAdmin(auth), effectiveRoleId);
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

    @PostMapping("/jury/unassign-pool")
    public String unassignJuryPool(@RequestParam Long hackathonId, @RequestParam Long teamId, @RequestParam Long juryId,
                                   Authentication auth, RedirectAttributes ra) {
        try {
            assignmentService.unassignTeamFromJuryPool(getAdmin(auth), teamId, juryId);
            ra.addFlashAttribute("success", "Команда убрана из пула жюри");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/jury?hackathonId=" + hackathonId;
    }

    // А-10. Результаты и публикация
    @GetMapping("/results")
    public String results(@RequestParam(required = false) Long hackathonId,
                          @RequestParam(required = false) String view,
                          @RequestParam(defaultValue = "summary") String mode,
                          Model model) {
        List<Hackathon> hackathons = hackathonService.getAllForAdmin();
        Hackathon selected = hackathonId != null
                ? hackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null)
                : (hackathons.isEmpty() ? null : hackathons.get(0));

        String effectiveMode = (view != null && !view.isBlank()) ? view : mode;
        model.addAttribute("hackathons", hackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("mode", effectiveMode);
        model.addAttribute("viewMode", effectiveMode);

        if (selected != null) {
            List<TeamScoreResult> results = scoringService.calculateResults(selected.getId());
            List<Team> incomplete = results.stream()
                    .filter(r -> !r.isFullyScored())
                    .map(TeamScoreResult::getTeam)
                    .toList();
            List<String> incompleteTeams = incomplete.stream()
                    .map(Team::getName)
                    .toList();
            model.addAttribute("results", results);
            model.addAttribute("incomplete", incomplete);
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
    public String unpublishResults(@RequestParam Long hackathonId,
                                   @RequestParam(required = false) String comment,
                                   @RequestParam(required = false) String reason,
                                   Authentication auth, RedirectAttributes ra) {
        try {
            String effectiveComment = (comment != null && !comment.isBlank()) ? comment : reason;
            scoringService.unpublishResults(getAdmin(auth), hackathonId, effectiveComment);
            ra.addFlashAttribute("success", "Результаты сняты с публикации");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/results?hackathonId=" + hackathonId;
    }

    @PostMapping({"/results/prize", "/results/set-prize"})
    public String setPrize(@RequestParam(required = false) Long hackathonId,
                           @RequestParam Long teamId,
                           @RequestParam(required = false) String prizePlace,
                           @RequestParam(required = false) String place,
                           Authentication auth, RedirectAttributes ra) {
        Long effectiveHackathonId = hackathonId != null ? hackathonId : teamService.getById(teamId).getHackathon().getId();
        try {
            String effectivePlace = prizePlace != null ? prizePlace : place;
            scoringService.setPrizePlace(getAdmin(auth), teamId, effectivePlace);
            ra.addFlashAttribute("success", "Призовое место обновлено");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/results?hackathonId=" + effectiveHackathonId;
    }

    @GetMapping("/results/export")
    public void exportResults(@RequestParam Long hackathonId, HttpServletResponse response) throws IOException {
        Hackathon h = hackathonService.getById(hackathonId);
        List<TeamScoreResult> results = scoringService.calculateResults(hackathonId);
        List<Object> header = new ArrayList<>(List.of("Место", "Команда", "УЗ", "Призовое место"));
        for (Criterion c : h.getCriteria()) {
            header.add(c.getName() + " (ср.)");
        }
        header.add("Итог");

        StringBuilder csv = new StringBuilder();
        csv.append(CsvExportHelper.row(header.toArray()));
        for (TeamScoreResult r : results) {
            List<Object> line = new ArrayList<>();
            line.add(r.getRank());
            line.add(r.getTeam().getName());
            line.add(r.getTeam().getTeamlead().getInstitution());
            line.add(r.getTeam().getPrizePlace());
            for (Criterion c : h.getCriteria()) {
                line.add(r.getCriterionAvgMap().getOrDefault(c.getId(), BigDecimal.ZERO));
            }
            line.add(r.getTotalScore());
            csv.append(CsvExportHelper.row(line.toArray()));
        }
        CsvExportHelper.writeCsvResponse(response, "results_hackathon_" + hackathonId + ".csv", csv.toString());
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
    private Page<AuditLog> searchAudit(String actor, String action, String entity,
                                       String dateFrom, String dateTo, Pageable pageable) {
        String a = normalizeSearch(actor);
        String ac = normalizeSearch(action);
        String en = normalizeSearch(entity);
        Instant from = parseFilterDate(dateFrom);
        Instant to = parseFilterDate(dateTo);
        return auditLogRepository.search(
                a != null ? "%" + a.toLowerCase() + "%" : null,
                ac != null ? "%" + ac.toLowerCase() + "%" : null,
                en != null ? en.toLowerCase() : null,
                from,
                to != null ? to.plus(1, ChronoUnit.DAYS) : null,   // «по дату» включительно
                pageable);
    }

    /** Дата фильтра (yyyy-MM-dd) — начало суток по Бишкеку; некорректная дата игнорируется. */
    private static Instant parseFilterDate(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return java.time.LocalDate.parse(value.trim()).atStartOfDay(TimeUtils.BISHKEK_ZONE).toInstant();
        } catch (Exception ex) {
            return null;
        }
    }

    @GetMapping("/audit")
    public String audit(@RequestParam(required = false) String actor,
                        @RequestParam(required = false) String action,
                        @RequestParam(required = false) String entity,
                        @RequestParam(required = false) String dateFrom,
                        @RequestParam(required = false) String dateTo,
                        @RequestParam(defaultValue = "0") int page,
                        Model model) {
        int size = 25;
        Page<AuditLog> logsPage = searchAudit(actor, action, entity, dateFrom, dateTo,
                PageRequest.of(Math.max(0, page), size));
        if (logsPage.getTotalPages() > 0 && page >= logsPage.getTotalPages()) {
            logsPage = searchAudit(actor, action, entity, dateFrom, dateTo,
                    PageRequest.of(logsPage.getTotalPages() - 1, size));
        }
        model.addAttribute("logs", logsPage.getContent());
        model.addAttribute("totalCount", logsPage.getTotalElements());
        model.addAttribute("currentPage", logsPage.getNumber());
        model.addAttribute("totalPages", Math.max(1, logsPage.getTotalPages()));
        model.addAttribute("filterActor", normalizeSearch(actor));
        model.addAttribute("filterAction", normalizeSearch(action));
        model.addAttribute("filterEntity", normalizeSearch(entity));
        model.addAttribute("filterDateFrom", dateFrom);
        model.addAttribute("filterDateTo", dateTo);
        return "admin/audit";
    }

    @GetMapping("/audit/export")
    public void exportAudit(@RequestParam(required = false) String actor,
                            @RequestParam(required = false) String action,
                            @RequestParam(required = false) String entity,
                            @RequestParam(required = false) String dateFrom,
                            @RequestParam(required = false) String dateTo,
                            HttpServletResponse response) throws IOException {
        StringBuilder csv = new StringBuilder();
        csv.append(CsvExportHelper.row("Время", "Кто", "Роль", "Действие", "Объект", "ID", "Было", "Стало", "IP"));
        for (AuditLog l : searchAudit(actor, action, entity, dateFrom, dateTo, Pageable.unpaged()).getContent()) {
            csv.append(CsvExportHelper.row(
                    TimeUtils.formatBishkek(l.getCreatedAt()),
                    l.getActorName(), l.getActorRole(), l.getAction(), l.getEntity(),
                    l.getEntityId(), l.getOldValue(), l.getNewValue(), l.getIpAddress()));
        }
        CsvExportHelper.writeCsvResponse(response, "audit_log.csv", csv.toString());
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

        List<User> admins = userRepository.findAll().stream()
                .filter(u -> u.getRoles().stream().anyMatch(r -> r.getRole() == Role.ADMIN))
                .toList();

        model.addAttribute("tickets", slice);
        model.addAttribute("admins", admins);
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
                              @RequestParam(value = "status", required = false) TicketStatus status,
                              @RequestParam(value = "newStatus", required = false) TicketStatus newStatus,
                              Authentication auth,
                              RedirectAttributes ra) {
        SupportTicket ticket = supportTicketRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Обращение не найдено"));
        User admin = getAdmin(auth);
        TicketStatus effectiveStatus = status != null ? status : (newStatus != null ? newStatus : TicketStatus.IN_PROGRESS);
        String cleanReply = reply != null ? reply.trim() : "";

        if (!cleanReply.isEmpty()) {
            SupportMessage msg = new SupportMessage();
            msg.setTicket(ticket);
            msg.setAuthor(admin);
            msg.setFromAdmin(true);
            msg.setBody(cleanReply);
            msg.setCreatedAt(Instant.now());
            supportMessageRepository.save(msg);
            ticket.setReply(cleanReply);
        }

        ticket.setStatus(effectiveStatus);
        ticket.setAssignedTo(admin);
        ticket.setClosedAt(effectiveStatus == TicketStatus.CLOSED ? Instant.now() : null);
        supportTicketRepository.save(ticket);

        if (ticket.getUser() != null && !cleanReply.isEmpty()) {
            notificationService.notify(ticket.getUser(), "SUPPORT_REPLY",
                    "Ответ по обращению #" + ticket.getId() + ": " + ticket.getSubject(),
                    cleanReply);
        }
        auditService.log(admin, "SUPPORT_REPLY", "ticket", id, null, effectiveStatus.name());
        ra.addFlashAttribute("success", "Ответ отправлен");
        return "redirect:/admin/support#ticket-" + id;
    }

    @PostMapping("/support/{id}/assign")
    public String assignTicket(@PathVariable Long id,
                               @RequestParam(required = false) Long adminId,
                               Authentication auth,
                               RedirectAttributes ra) {
        SupportTicket ticket = supportTicketRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Обращение не найдено"));
        User actor = getAdmin(auth);
        User assignee = adminId != null ? userRepository.findById(adminId).orElse(null) : null;
        ticket.setAssignedTo(assignee);
        if (assignee != null && ticket.getStatus() == TicketStatus.NEW) {
            ticket.setStatus(TicketStatus.IN_PROGRESS);
        }
        supportTicketRepository.save(ticket);
        auditService.log(actor, "SUPPORT_ASSIGN", "ticket", id, null,
                assignee != null ? assignee.getEmail() : "UNASSIGNED");
        ra.addFlashAttribute("success", assignee != null
                ? "Ответственный назначен: " + assignee.getFullName()
                : "Ответственный снят");
        return "redirect:/admin/support#ticket-" + id;
    }

    @PostMapping("/support/{id}/close")
    public String closeTicket(@PathVariable Long id,
                              Authentication auth,
                              RedirectAttributes ra) {
        SupportTicket ticket = supportTicketRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Обращение не найдено"));
        User admin = getAdmin(auth);
        ticket.setStatus(TicketStatus.CLOSED);
        ticket.setClosedAt(Instant.now());
        if (ticket.getAssignedTo() == null) {
            ticket.setAssignedTo(admin);
        }
        supportTicketRepository.save(ticket);
        if (ticket.getUser() != null) {
            notificationService.notify(ticket.getUser(), "SUPPORT_CLOSED",
                    "Обращение #" + ticket.getId() + " закрыто",
                    "Администрация закрыла обращение «" + ticket.getSubject() + "».");
        }
        auditService.log(admin, "SUPPORT_CLOSE", "ticket", id, null, "CLOSED");
        ra.addFlashAttribute("success", "Обращение #" + id + " закрыто");
        return "redirect:/admin/support#ticket-" + id;
    }

    // А-13. Настройки платформы
    @GetMapping("/settings")
    public String settings(Model model) {
        String supportContacts = settingService.get(PlatformSettingService.KEY_SUPPORT_CONTACTS, "");
        String institutionsList = settingService.get(PlatformSettingService.KEY_INSTITUTIONS, "");
        model.addAttribute("aboutText", settingService.get(PlatformSettingService.KEY_ABOUT, ""));
        model.addAttribute("partnersText", settingService.get(PlatformSettingService.KEY_PARTNERS, ""));
        model.addAttribute("faqText", settingService.get(PlatformSettingService.KEY_FAQ, ""));
        model.addAttribute("supportContacts", supportContacts);
        model.addAttribute("supportContactText", supportContacts);
        model.addAttribute("institutionsList", institutionsList);
        model.addAttribute("institutionsText", institutionsList);
        return "admin/settings";
    }

    @PostMapping({"/settings", "/settings/save"})
    public String saveSettings(@RequestParam(required = false) String aboutText,
                               @RequestParam(required = false) String about,
                               @RequestParam(required = false) String partnersText,
                               @RequestParam(required = false) String partners,
                               @RequestParam(required = false) String faqText,
                               @RequestParam(required = false) String faq,
                               @RequestParam(required = false) String supportContacts,
                               @RequestParam(required = false) String supportContact,
                               @RequestParam(required = false) String institutionsList,
                               @RequestParam(required = false) String institutions,
                               Authentication auth,
                               RedirectAttributes ra) {
        String effectiveAbout = aboutText != null ? aboutText : (about != null ? about : "");
        String effectivePartners = partnersText != null ? partnersText : (partners != null ? partners : "");
        String effectiveFaq = faqText != null ? faqText : (faq != null ? faq : "");
        String effectiveSupport = supportContacts != null ? supportContacts : (supportContact != null ? supportContact : "");
        String rawInstitutions = institutionsList != null ? institutionsList : (institutions != null ? institutions : "");
        String normalizedInstitutions = Arrays.stream(rawInstitutions.split("\\r?\\n|\\|"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.joining("|"));

        settingService.set(PlatformSettingService.KEY_ABOUT, effectiveAbout);
        settingService.set(PlatformSettingService.KEY_PARTNERS, effectivePartners);
        settingService.set(PlatformSettingService.KEY_FAQ, effectiveFaq);
        settingService.set(PlatformSettingService.KEY_SUPPORT_CONTACTS, effectiveSupport);
        settingService.set(PlatformSettingService.KEY_INSTITUTIONS, normalizedInstitutions);
        auditService.log(getAdmin(auth), "SETTINGS_UPDATE", "platform", null, null, "Обновлены настройки платформы");
        ra.addFlashAttribute("success", "Настройки платформы сохранены");
        return "redirect:/admin/settings";
    }
}
