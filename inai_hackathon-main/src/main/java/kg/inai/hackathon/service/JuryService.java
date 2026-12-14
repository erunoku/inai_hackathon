package kg.inai.hackathon.service;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class JuryService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final CriterionRepository criterionRepository;
    private final JuryAssignmentRepository juryAssignmentRepository;
    private final JuryScoreRepository juryScoreRepository;
    private final UserRoleRepository userRoleRepository;
    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public JuryService(TeamRepository teamRepository,
                       TeamMemberRepository teamMemberRepository,
                       CriterionRepository criterionRepository,
                       JuryAssignmentRepository juryAssignmentRepository,
                       JuryScoreRepository juryScoreRepository,
                       UserRoleRepository userRoleRepository,
                       MentorAssignmentRepository mentorAssignmentRepository,
                       AuditService auditService,
                       NotificationService notificationService) {
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.criterionRepository = criterionRepository;
        this.juryAssignmentRepository = juryAssignmentRepository;
        this.juryScoreRepository = juryScoreRepository;
        this.userRoleRepository = userRoleRepository;
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    public List<Team> getTeamsForJury(User jury, Long hackathonId) {
        Hackathon h = jury.getRoles().stream()
                .filter(r -> r.getRole() == Role.JURY && r.getHackathon() != null && r.getHackathon().getId().equals(hackathonId))
                .map(UserRole::getHackathon)
                .findFirst()
                .orElse(null);
        if (h == null) return List.of();

        List<Team> approved = teamRepository.findByHackathonIdAndStatusIn(hackathonId,
                List.of(TeamStatus.APPROVED, TeamStatus.SCORED, TeamStatus.WINNER));

        if (h.getJuryMode() == JuryMode.POOLS) {
            Set<Long> assignedTeamIds = new HashSet<>();
            for (JuryAssignment ja : juryAssignmentRepository.findByJuryId(jury.getId())) {
                assignedTeamIds.add(ja.getTeam().getId());
            }
            return approved.stream().filter(t -> assignedTeamIds.contains(t.getId())).toList();
        }
        return approved;
    }

    public Team getTeamForJuryOrThrow(User jury, Long teamId) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        if (!team.getStatus().isAtLeastApproved()) {
            throw new AccessDeniedException("Команда не допущена к оценке жюри");
        }
        boolean hasJuryRole = userRoleRepository.existsByUserIdAndRoleAndHackathonId(
                jury.getId(), Role.JURY, team.getHackathon().getId());
        if (!hasJuryRole) {
            throw new AccessDeniedException("У вас нет роли жюри для этого хакатона");
        }
        if (team.getHackathon().getJuryMode() == JuryMode.POOLS
                && !juryAssignmentRepository.existsByTeamIdAndJuryId(teamId, jury.getId())) {
            throw new AccessDeniedException("Команда не входит в ваш пул оценки");
        }
        return team;
    }

    public boolean hasJuryScoredTeam(Long teamId, Long juryId) {
        List<JuryScore> scores = juryScoreRepository.findByTeamIdAndJuryId(teamId, juryId);
        return !scores.isEmpty() && scores.stream().noneMatch(JuryScore::isDraft);
    }

    @Transactional
    public void saveScores(User jury, Long teamId, Map<Long, Short> scoreByCriterionId,
                           Map<Long, String> commentByCriterionId, boolean asDraft) {
        Team team = getTeamForJuryOrThrow(jury, teamId);
        Hackathon hackathon = team.getHackathon();

        if (!hackathon.isJudgingWindowOpen(Instant.now())) {
            throw new IllegalStateException("Окно оценки закрыто; изменение баллов невозможно");
        }
        if (teamMemberRepository.existsByTeamIdAndUserId(teamId, jury.getId())) {
            throw new IllegalStateException("Конфликт интересов: вы состоите в этой команде");
        }
        boolean wasMentor = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId).stream()
                .anyMatch(ma -> ma.getMentor().getId().equals(jury.getId()));
        if (wasMentor) {
            throw new IllegalStateException("Конфликт интересов: вы были ментором этой команды");
        }

        List<Criterion> criteria = criterionRepository.findByHackathonIdOrderBySortOrderAsc(hackathon.getId());
        if (criteria.isEmpty()) {
            throw new IllegalStateException("В хакатоне не настроены критерии оценки");
        }

        for (Criterion c : criteria) {
            Short val = scoreByCriterionId.get(c.getId());
            if (!asDraft && val == null) {
                throw new IllegalArgumentException("Не заполнен балл по критерию «" + c.getName() + "»");
            }
            if (val != null) {
                if (val < 0 || val > c.getMaxScore()) {
                    throw new IllegalArgumentException("Балл по критерию «" + c.getName() + "» должен быть от 0 до " + c.getMaxScore());
                }
            }
        }

        for (Criterion c : criteria) {
            Short val = scoreByCriterionId.get(c.getId());
            if (val == null) continue;
            String comm = commentByCriterionId != null ? commentByCriterionId.get(c.getId()) : null;

            JuryScore js = juryScoreRepository.findByTeamIdAndJuryIdAndCriterionId(teamId, jury.getId(), c.getId())
                    .orElseGet(JuryScore::new);
            String oldScore = js.getId() != null ? String.valueOf(js.getScore()) : null;
            js.setTeam(team);
            js.setJury(jury);
            js.setCriterion(c);
            js.setScore(val);
            js.setComment(comm != null && !comm.isBlank() ? comm.trim() : null);
            js.setDraft(asDraft);
            js.setScoredAt(Instant.now());
            juryScoreRepository.save(js);

            if (!asDraft) {
                auditService.log(jury, oldScore == null ? "JURY_SCORE_CREATE" : "JURY_SCORE_UPDATE",
                        "score", js.getId(), oldScore,
                        "Команда #" + teamId + ", критерий «" + c.getName() + "»: " + val);
            }
        }

        if (!asDraft) {
            checkAndMarkTeamScored(team);
        }
    }

    @Transactional
    public void declareConflict(User jury, Long teamId, String reason) {
        Team team = getTeamForJuryOrThrow(jury, teamId);
        juryScoreRepository.deleteByTeamIdAndJuryId(teamId, jury.getId());
        if (team.getHackathon().getJuryMode() == JuryMode.POOLS) {
            juryAssignmentRepository.deleteByTeamIdAndJuryId(teamId, jury.getId());
        }
        auditService.log(jury, "JURY_CONFLICT", "team", teamId, null,
                "Самоотвод жюри " + jury.getFullName() + ": " + (reason != null ? reason : ""));
        for (UserRole adminRole : userRoleRepository.findByRole(Role.ADMIN)) {
            notificationService.notify(adminRole.getUser(), "JURY_CONFLICT",
                    "Самоотвод члена жюри",
                    jury.getFullName() + " заявил конфликт интересов по команде «" + team.getName() + "».");
        }
    }

    private void checkAndMarkTeamScored(Team team) {
        Long hackathonId = team.getHackathon().getId();
        List<UserRole> juryRoles = userRoleRepository.findByRoleAndHackathonId(Role.JURY, hackathonId);
        int expectedJury;
        if (team.getHackathon().getJuryMode() == JuryMode.POOLS) {
            expectedJury = juryAssignmentRepository.findByTeamId(team.getId()).size();
        } else {
            expectedJury = juryRoles.size();
        }
        if (expectedJury == 0) return;

        long scoredJury = juryScoreRepository.findByTeamIdAndDraftFalse(team.getId()).stream()
                .map(s -> s.getJury().getId())
                .distinct()
                .count();
        if (scoredJury >= expectedJury && team.getStatus() == TeamStatus.APPROVED) {
            team.setStatus(TeamStatus.SCORED);
            teamRepository.save(team);
        }
    }
}
