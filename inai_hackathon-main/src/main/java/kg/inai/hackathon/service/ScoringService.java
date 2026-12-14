package kg.inai.hackathon.service;

import kg.inai.hackathon.dto.TeamScoreResult;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

@Service
public class ScoringService {

    private final TeamRepository teamRepository;
    private final CriterionRepository criterionRepository;
    private final JuryScoreRepository juryScoreRepository;
    private final JuryAssignmentRepository juryAssignmentRepository;
    private final UserRoleRepository userRoleRepository;
    private final HackathonRepository hackathonRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public ScoringService(TeamRepository teamRepository,
                          CriterionRepository criterionRepository,
                          JuryScoreRepository juryScoreRepository,
                          JuryAssignmentRepository juryAssignmentRepository,
                          UserRoleRepository userRoleRepository,
                          HackathonRepository hackathonRepository,
                          TeamMemberRepository teamMemberRepository,
                          AuditService auditService,
                          NotificationService notificationService) {
        this.teamRepository = teamRepository;
        this.criterionRepository = criterionRepository;
        this.juryScoreRepository = juryScoreRepository;
        this.juryAssignmentRepository = juryAssignmentRepository;
        this.userRoleRepository = userRoleRepository;
        this.hackathonRepository = hackathonRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    /**
     * Computes ranked results per TZ 10.1 and tie-breaking per TZ 10.2.
     */
    public List<TeamScoreResult> calculateResults(Long hackathonId) {
        Hackathon hackathon = hackathonRepository.findById(hackathonId)
                .orElseThrow(() -> new IllegalArgumentException("Хакатон не найден"));
        List<Criterion> criteria = criterionRepository.findByHackathonIdOrderBySortOrderAsc(hackathonId);
        List<Team> eligibleTeams = teamRepository.findByHackathonIdAndStatusIn(hackathonId,
                List.of(TeamStatus.APPROVED, TeamStatus.SCORED, TeamStatus.WINNER));

        Criterion topWeightCriterion = criteria.stream()
                .max(Comparator.comparingInt(Criterion::getWeight))
                .orElse(null);

        int allJuryCount = userRoleRepository.findByRoleAndHackathonId(Role.JURY, hackathonId).size();

        List<TeamScoreResult> results = new ArrayList<>();
        for (Team team : eligibleTeams) {
            List<JuryScore> scores = juryScoreRepository.findByTeamIdAndDraftFalse(team.getId());
            int expectedJury = hackathon.getJuryMode() == JuryMode.POOLS
                    ? juryAssignmentRepository.findByTeamId(team.getId()).size()
                    : allJuryCount;

            Set<Long> juryIds = new HashSet<>();
            for (JuryScore js : scores) {
                juryIds.add(js.getJury().getId());
            }

            Map<Long, BigDecimal> avgMap = new LinkedHashMap<>();
            Map<Long, BigDecimal> contribMap = new LinkedHashMap<>();
            BigDecimal total = BigDecimal.ZERO;

            for (Criterion c : criteria) {
                List<Short> critScores = scores.stream()
                        .filter(s -> s.getCriterion().getId().equals(c.getId()))
                        .map(JuryScore::getScore)
                        .toList();
                if (critScores.isEmpty()) {
                    avgMap.put(c.getId(), BigDecimal.ZERO);
                    contribMap.put(c.getId(), BigDecimal.ZERO);
                } else {
                    double sum = critScores.stream().mapToInt(Short::intValue).sum();
                    BigDecimal avg = BigDecimal.valueOf(sum / critScores.size())
                            .setScale(2, RoundingMode.HALF_UP);
                    BigDecimal norm = BigDecimal.valueOf(sum / critScores.size())
                            .divide(BigDecimal.valueOf(c.getMaxScore()), 6, RoundingMode.HALF_UP);
                    BigDecimal contrib = norm.multiply(BigDecimal.valueOf(c.getWeight()))
                            .setScale(2, RoundingMode.HALF_UP);
                    avgMap.put(c.getId(), avg);
                    contribMap.put(c.getId(), contrib);
                    total = total.add(norm.multiply(BigDecimal.valueOf(c.getWeight())));
                }
            }

            BigDecimal roundedTotal = total.setScale(2, RoundingMode.HALF_UP);

            // Compute jury-level totals for standard deviation (TZ 10.2 rule 2)
            List<Double> perJuryTotals = new ArrayList<>();
            for (Long jId : juryIds) {
                double jt = 0.0;
                for (Criterion c : criteria) {
                    Optional<JuryScore> jsOpt = scores.stream()
                            .filter(s -> s.getJury().getId().equals(jId) && s.getCriterion().getId().equals(c.getId()))
                            .findFirst();
                    if (jsOpt.isPresent()) {
                        jt += ((double) jsOpt.get().getScore() / c.getMaxScore()) * c.getWeight();
                    }
                }
                perJuryTotals.add(jt);
            }
            double stdDev = calcStdDev(perJuryTotals);

            TeamScoreResult res = new TeamScoreResult();
            res.setTeam(team);
            res.setTotalScore(roundedTotal);
            res.setCriterionAvgMap(avgMap);
            res.setCriterionContributionMap(contribMap);
            res.setJuryCount(juryIds.size());
            res.setExpectedJuryCount(expectedJury);
            res.setFullyScored(expectedJury > 0 && juryIds.size() >= expectedJury);
            res.setScoreStdDev(stdDev);
            res.setTopCriterionContribution(topWeightCriterion != null
                    ? contribMap.getOrDefault(topWeightCriterion.getId(), BigDecimal.ZERO)
                    : BigDecimal.ZERO);
            Instant earliest = team.getSubmissions().stream()
                    .map(Submission::getSubmittedAt)
                    .min(Instant::compareTo)
                    .orElse(team.getCreatedAt());
            res.setEarliestSubmission(earliest);
            results.add(res);
        }

        // Sort per TZ 10.2: Total DESC -> TopCriterionContribution DESC -> StdDev ASC -> EarliestSubmission ASC
        results.sort(Comparator.comparing(TeamScoreResult::getTotalScore).reversed()
                .thenComparing(TeamScoreResult::getTopCriterionContribution, Comparator.reverseOrder())
                .thenComparingDouble(TeamScoreResult::getScoreStdDev)
                .thenComparing(TeamScoreResult::getEarliestSubmission));

        for (int i = 0; i < results.size(); i++) {
            results.get(i).setRank(i + 1);
        }
        return results;
    }

    @Transactional
    public void publishResults(User admin, Long hackathonId) {
        Hackathon h = hackathonRepository.findById(hackathonId)
                .orElseThrow(() -> new IllegalArgumentException("Хакатон не найден"));
        List<TeamScoreResult> results = calculateResults(hackathonId);
        List<String> incomplete = results.stream()
                .filter(r -> !r.isFullyScored())
                .map(r -> r.getTeam().getName())
                .toList();
        if (!incomplete.isEmpty()) {
            throw new IllegalStateException("Публикация невозможна: не все жюри оценили команды: " + String.join(", ", incomplete));
        }
        h.setResultsPublished(true);
        h.setStatus(HackathonStatus.FINISHED);
        hackathonRepository.save(h);

        auditService.log(admin, "RESULTS_PUBLISH", "hackathon", hackathonId, "false", "true (FINISHED)");

        // Notify all participants of the hackathon
        List<Team> allTeams = teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId);
        for (Team t : allTeams) {
            for (TeamMember tm : teamMemberRepository.findByTeamId(t.getId())) {
                notificationService.notify(tm.getUser(), "RESULTS_PUBLISHED",
                        "Опубликованы результаты хакатона «" + h.getTitle() + "»!",
                        "Итоговая таблица лидеров доступна на странице лидерборда.");
            }
        }
    }

    @Transactional
    public void unpublishResults(User admin, Long hackathonId, String comment) {
        if (comment == null || comment.isBlank()) {
            throw new IllegalArgumentException("При снятии результатов с публикации обязателен комментарий");
        }
        Hackathon h = hackathonRepository.findById(hackathonId)
                .orElseThrow(() -> new IllegalArgumentException("Хакатон не найден"));
        h.setResultsPublished(false);
        h.setStatus(HackathonStatus.JUDGING);
        hackathonRepository.save(h);
        auditService.log(admin, "RESULTS_UNPUBLISH", "hackathon", hackathonId, "true", "false (" + comment.trim() + ")");
    }

    @Transactional
    public void setPrizePlace(User admin, Long teamId, String prizePlace) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        String old = team.getPrizePlace();
        if (prizePlace == null || prizePlace.isBlank()) {
            team.setPrizePlace(null);
            if (team.getStatus() == TeamStatus.WINNER) {
                team.setStatus(TeamStatus.SCORED);
            }
        } else {
            team.setPrizePlace(prizePlace.trim());
            team.setStatus(TeamStatus.WINNER);
        }
        teamRepository.save(team);
        auditService.log(admin, "TEAM_PRIZE", "team", teamId, old, team.getPrizePlace());
    }

    private double calcStdDev(List<Double> values) {
        if (values.size() <= 1) return 0.0;
        double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double variance = values.stream().mapToDouble(v -> Math.pow(v - mean, 2)).sum() / values.size();
        return Math.sqrt(variance);
    }
}
