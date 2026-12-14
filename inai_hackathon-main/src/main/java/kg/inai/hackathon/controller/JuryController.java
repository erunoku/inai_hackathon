package kg.inai.hackathon.controller;

import jakarta.servlet.http.HttpServletResponse;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.service.JuryService;
import kg.inai.hackathon.service.ScoringService;
import kg.inai.hackathon.util.TimeUtils;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@Controller
@RequestMapping("/jury")
public class JuryController {

    private final JuryService juryService;
    private final ScoringService scoringService;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final CriterionRepository criterionRepository;
    private final JuryScoreRepository juryScoreRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final MentorDecisionRepository mentorDecisionRepository;

    public JuryController(JuryService juryService,
                          ScoringService scoringService,
                          UserRepository userRepository,
                          UserRoleRepository userRoleRepository,
                          CriterionRepository criterionRepository,
                          JuryScoreRepository juryScoreRepository,
                          TeamMemberRepository teamMemberRepository,
                          SubmissionRepository submissionRepository,
                          MentorDecisionRepository mentorDecisionRepository) {
        this.juryService = juryService;
        this.scoringService = scoringService;
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.criterionRepository = criterionRepository;
        this.juryScoreRepository = juryScoreRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.submissionRepository = submissionRepository;
        this.mentorDecisionRepository = mentorDecisionRepository;
    }

    private User getJury(Authentication auth) {
        CustomUserDetailsService.CustomUserPrincipal p =
                (CustomUserDetailsService.CustomUserPrincipal) auth.getPrincipal();
        return userRepository.findById(p.getUser().getId()).orElse(p.getUser());
    }

    @GetMapping("/teams")
    public String teams(@RequestParam(required = false) Long hackathonId,
                        @RequestParam(defaultValue = "all") String filter,
                        Authentication auth,
                        Model model) {
        User jury = getJury(auth);
        List<Hackathon> juryHackathons = userRoleRepository.findByUserId(jury.getId()).stream()
                .filter(r -> r.getRole() == Role.JURY && r.getHackathon() != null)
                .map(UserRole::getHackathon)
                .toList();

        Hackathon selected = null;
        if (hackathonId != null) {
            selected = juryHackathons.stream().filter(h -> h.getId().equals(hackathonId)).findFirst().orElse(null);
        } else if (!juryHackathons.isEmpty()) {
            selected = juryHackathons.get(0);
        }

        List<Team> allTeams = selected != null ? juryService.getTeamsForJury(jury, selected.getId()) : List.of();
        Map<Long, Boolean> scoredMap = new HashMap<>();
        Map<Long, MentorDecision> decisionMap = new HashMap<>();
        int scoredCount = 0;

        for (Team t : allTeams) {
            boolean scored = juryService.hasJuryScoredTeam(t.getId(), jury.getId());
            scoredMap.put(t.getId(), scored);
            if (scored) scoredCount++;
            mentorDecisionRepository.findTopByTeamIdOrderByDecidedAtDesc(t.getId())
                    .ifPresent(d -> decisionMap.put(t.getId(), d));
        }

        List<Team> filtered = allTeams.stream().filter(t -> switch (filter) {
            case "unscored" -> !scoredMap.getOrDefault(t.getId(), false);
            case "scored" -> scoredMap.getOrDefault(t.getId(), false);
            default -> true;
        }).toList();

        model.addAttribute("hackathons", juryHackathons);
        model.addAttribute("selectedHackathon", selected);
        model.addAttribute("teams", filtered);
        model.addAttribute("scoredMap", scoredMap);
        model.addAttribute("decisionMap", decisionMap);
        model.addAttribute("scoredCount", scoredCount);
        model.addAttribute("totalCount", allTeams.size());
        model.addAttribute("filter", filter);
        model.addAttribute("windowOpen", selected != null && selected.isJudgingWindowOpen(Instant.now()));
        return "jury/teams";
    }

    @GetMapping("/teams/{id}/score")
    public String scoreForm(@PathVariable Long id, Authentication auth, Model model) {
        User jury = getJury(auth);
        Team team = juryService.getTeamForJuryOrThrow(jury, id);
        Hackathon h = team.getHackathon();
        Instant now = Instant.now();

        List<Criterion> criteria = criterionRepository.findByHackathonIdOrderBySortOrderAsc(h.getId());
        List<JuryScore> myScores = juryScoreRepository.findByTeamIdAndJuryId(id, jury.getId());
        Map<Long, JuryScore> myScoreMap = new HashMap<>();
        for (JuryScore js : myScores) {
            myScoreMap.put(js.getCriterion().getId(), js);
        }

        boolean windowClosed = h.isJudgingWindowClosed(now);
        List<JuryScore> otherScores = windowClosed
                ? juryScoreRepository.findByTeamIdAndDraftFalse(id).stream()
                .filter(s -> !s.getJury().getId().equals(jury.getId())).toList()
                : List.of();

        model.addAttribute("team", team);
        model.addAttribute("hackathon", h);
        model.addAttribute("members", teamMemberRepository.findByTeamId(id));
        model.addAttribute("latestSubmission", submissionRepository.findTopByTeamIdOrderByVersionDesc(id).orElse(null));
        model.addAttribute("mentorDecision", h.isShowMentorCommentToJury()
                ? mentorDecisionRepository.findTopByTeamIdOrderByDecidedAtDesc(id).orElse(null) : null);
        model.addAttribute("criteria", criteria);
        model.addAttribute("myScoreMap", myScoreMap);
        model.addAttribute("windowOpen", h.isJudgingWindowOpen(now));
        model.addAttribute("windowClosed", windowClosed);
        model.addAttribute("otherScores", otherScores);
        return "jury/score_form";
    }

    @PostMapping("/teams/{id}/score")
    public String saveScore(@PathVariable Long id,
                            @RequestParam Map<String, String> params,
                            @RequestParam(defaultValue = "false") boolean draft,
                            Authentication auth,
                            RedirectAttributes ra) {
        User jury = getJury(auth);
        Map<Long, Short> scoreMap = new HashMap<>();
        Map<Long, String> commentMap = new HashMap<>();

        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getKey().startsWith("score_") && e.getValue() != null && !e.getValue().isBlank()) {
                Long critId = Long.parseLong(e.getKey().substring("score_".length()));
                scoreMap.put(critId, Short.parseShort(e.getValue().trim()));
            } else if (e.getKey().startsWith("comment_")) {
                Long critId = Long.parseLong(e.getKey().substring("comment_".length()));
                commentMap.put(critId, e.getValue());
            }
        }

        try {
            juryService.saveScores(jury, id, scoreMap, commentMap, draft);
            ra.addFlashAttribute("success", draft ? "Черновик оценки сохранён" : "Оценка успешно сохранена!");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/jury/teams/" + id + "/score";
    }

    @PostMapping("/teams/{id}/conflict")
    public String declareConflict(@PathVariable Long id,
                                  @RequestParam(required = false) String reason,
                                  Authentication auth,
                                  RedirectAttributes ra) {
        User jury = getJury(auth);
        try {
            juryService.declareConflict(jury, id, reason);
            ra.addFlashAttribute("success", "Самоотвод зафиксирован, администратор уведомлён");
            return "redirect:/jury/teams";
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/jury/teams/" + id + "/score";
        }
    }

    @GetMapping("/my-scores")
    public String myScores(Authentication auth, Model model) {
        User jury = getJury(auth);
        List<JuryScore> scores = juryScoreRepository.findByJuryIdAndDraftFalse(jury.getId());
        Map<Team, List<JuryScore>> byTeam = new LinkedHashMap<>();
        for (JuryScore js : scores) {
            byTeam.computeIfAbsent(js.getTeam(), k -> new ArrayList<>()).add(js);
        }

        Map<Long, BigDecimal> myWeightedTotal = new HashMap<>();
        Map<Long, BigDecimal> allJuryAvg = new HashMap<>();
        Instant now = Instant.now();

        for (Map.Entry<Team, List<JuryScore>> e : byTeam.entrySet()) {
            Team t = e.getKey();
            double total = 0.0;
            for (JuryScore js : e.getValue()) {
                total += ((double) js.getScore() / js.getCriterion().getMaxScore()) * js.getCriterion().getWeight();
            }
            myWeightedTotal.put(t.getId(), BigDecimal.valueOf(total).setScale(2, RoundingMode.HALF_UP));

            if (t.getHackathon().isJudgingWindowClosed(now)) {
                scoringService.calculateResults(t.getHackathon().getId()).stream()
                        .filter(r -> r.getTeam().getId().equals(t.getId()))
                        .findFirst()
                        .ifPresent(r -> allJuryAvg.put(t.getId(), r.getTotalScore()));
            }
        }

        model.addAttribute("scoresByTeam", byTeam);
        model.addAttribute("myWeightedTotal", myWeightedTotal);
        model.addAttribute("allJuryAvg", allJuryAvg);
        return "jury/my_scores";
    }

    @GetMapping("/my-scores/export")
    public void exportMyScores(Authentication auth, HttpServletResponse response) throws IOException {
        User jury = getJury(auth);
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=my_jury_scores.csv");
        response.getOutputStream().write(0xEF);
        response.getOutputStream().write(0xBB);
        response.getOutputStream().write(0xBF);

        PrintWriter writer = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);
        writer.println("Команда;Хакатон;Критерий;Балл;Макс;Вес%;Дата");
        for (JuryScore js : juryScoreRepository.findByJuryIdAndDraftFalse(jury.getId())) {
            writer.printf("%s;%s;%s;%d;%d;%d;%s%n",
                    js.getTeam().getName(),
                    js.getTeam().getHackathon().getTitle(),
                    js.getCriterion().getName(),
                    js.getScore(),
                    js.getCriterion().getMaxScore(),
                    js.getCriterion().getWeight(),
                    TimeUtils.formatBishkek(js.getScoredAt()));
        }
        writer.flush();
    }
}
