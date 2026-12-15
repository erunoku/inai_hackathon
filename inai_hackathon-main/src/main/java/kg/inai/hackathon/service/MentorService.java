package kg.inai.hackathon.service;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Decision;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class MentorService {

    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final MentorDecisionRepository mentorDecisionRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final TeamCommentRepository teamCommentRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public MentorService(MentorAssignmentRepository mentorAssignmentRepository,
                         MentorDecisionRepository mentorDecisionRepository,
                         TeamRepository teamRepository,
                         TeamMemberRepository teamMemberRepository,
                         TeamCommentRepository teamCommentRepository,
                         AuditService auditService,
                         NotificationService notificationService) {
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.mentorDecisionRepository = mentorDecisionRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.teamCommentRepository = teamCommentRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    public List<Team> getMentorRoomTeams(Long mentorId) {
        return mentorAssignmentRepository.findByMentorIdAndActiveTrue(mentorId).stream()
                .map(MentorAssignment::getTeam)
                .toList();
    }

    public Team getAssignedTeamOrThrow(Long mentorId, Long teamId) {
        if (!mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(teamId, mentorId)) {
            throw new AccessDeniedException("Эта команда не закреплена за вашей комнатой");
        }
        return teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
    }

    @Transactional
    public void makeDecision(User mentor, Long teamId, Decision decision, String comment, String checklistSummary) {
        Team team = getAssignedTeamOrThrow(mentor.getId(), teamId);
        Hackathon hackathon = team.getHackathon();

        if (Instant.now().isAfter(hackathon.getMentorDeadline())) {
            throw new IllegalStateException("Дедлайн работы менторов прошёл; решения заблокированы");
        }
        if (team.getStatus() == TeamStatus.DRAFT) {
            throw new IllegalStateException("Команда ещё не отправила работу; решение по отсеву доступно после подачи проекта");
        }

        String trimmedComment = comment != null ? comment.trim() : "";
        if (decision == Decision.REJECT && trimmedComment.length() < 30) {
            throw new IllegalArgumentException("При отклонении команды обязателен комментарий длиной не менее 30 символов (сейчас: " + trimmedComment.length() + ")");
        }
        if (decision == Decision.REWORK && Instant.now().isAfter(hackathon.getSubmitDeadline())) {
            throw new IllegalStateException("Возврат на доработку недоступен после дедлайна подачи работ");
        }

        MentorDecision md = new MentorDecision();
        md.setTeam(team);
        md.setMentor(mentor);
        md.setDecision(decision);
        md.setComment(trimmedComment);
        md.setChecklistJson(checklistSummary);
        md.setDecidedAt(Instant.now());
        mentorDecisionRepository.save(md);

        String oldStatus = team.getStatus().name();
        TeamStatus newStatus;
        if (decision == Decision.PASS) {
            boolean allPassed = true;
            if (hackathon.isRequireAllMentors()) {
                List<MentorAssignment> assigned = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId);
                List<MentorDecision> history = mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(teamId);
                java.util.Map<Long, Decision> latestByMentor = new java.util.HashMap<>();
                latestByMentor.put(mentor.getId(), Decision.PASS);
                for (MentorDecision prev : history) {
                    latestByMentor.putIfAbsent(prev.getMentor().getId(), prev.getDecision());
                }
                for (MentorAssignment ma : assigned) {
                    if (latestByMentor.get(ma.getMentor().getId()) != Decision.PASS) {
                        allPassed = false;
                        break;
                    }
                }
            }
            newStatus = allPassed ? TeamStatus.APPROVED : TeamStatus.IN_REVIEW;
        } else if (decision == Decision.REJECT) {
            newStatus = TeamStatus.REJECTED;
        } else {
            newStatus = TeamStatus.REWORK;
        }
        team.setStatus(newStatus);
        teamRepository.save(team);

        auditService.log(mentor, "MENTOR_DECISION_" + decision.name(), "team", teamId, oldStatus,
                newStatus.name() + (trimmedComment.isEmpty() ? "" : " | " + trimmedComment));

        List<TeamMember> members = teamMemberRepository.findByTeamId(teamId);
        if (decision == Decision.PASS && newStatus == TeamStatus.APPROVED) {
            for (TeamMember tm : members) {
                notificationService.notify(tm.getUser(), "TEAM_APPROVED",
                        "Команда «" + team.getName() + "» допущена к жюри!",
                        "Ментор проверил вашу заявку и пропустил команду к оценке жюри.");
            }
        } else if (decision == Decision.PASS) {
            for (TeamMember tm : members) {
                notificationService.notify(tm.getUser(), "TEAM_MENTOR_PASS_PARTIAL",
                        "Ментор одобрил заявку команды «" + team.getName() + "»",
                        "Ожидается решение остальных назначенных менторов.");
            }
        } else if (decision == Decision.REJECT) {
            for (TeamMember tm : members) {
                notificationService.notify(tm.getUser(), "TEAM_REJECTED",
                        "Заявка команды «" + team.getName() + "» отклонена",
                        "Комментарий ментора: " + trimmedComment);
            }
        } else {
            notificationService.notify(team.getTeamlead(), "TEAM_REWORK",
                    "Работа команды «" + team.getName() + "» возвращена на доработку",
                    "Комментарий ментора: " + (trimmedComment.isEmpty() ? "Требуется уточнить ссылки." : trimmedComment));
        }
    }

    @Transactional
    public void reportNoLinkAccess(User mentor, Long teamId, String whichLink) {
        Team team = getAssignedTeamOrThrow(mentor.getId(), teamId);
        Hackathon hackathon = team.getHackathon();
        if (Instant.now().isAfter(hackathon.getSubmitDeadline())) {
            throw new IllegalStateException("Дедлайн подачи работ уже прошёл; перевод на доработку невозможен");
        }
        String msg = "Нет доступа к ссылке: " + whichLink + ". Откройте доступ и отправьте работу повторно.";
        makeDecision(mentor, teamId, Decision.REWORK, msg, null);
    }

    @Transactional
    public void addComment(User author, Long teamId, String body, boolean isMentor) {
        Team team = isMentor ? getAssignedTeamOrThrow(author.getId(), teamId)
                : teamRepository.findById(teamId).orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));

        if (!isMentor && !teamMemberRepository.existsByTeamIdAndUserId(teamId, author.getId())) {
            throw new AccessDeniedException("Вы не являетесь участником этой команды");
        }
        if (team.getHackathon().isResultsPublished()) {
            throw new IllegalStateException("Лента обратной связи закрыта после публикации результатов");
        }
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("Сообщение не может быть пустым");
        }

        TeamComment tc = new TeamComment();
        tc.setTeam(team);
        tc.setAuthor(author);
        tc.setBody(body.trim());
        tc.setCreatedAt(Instant.now());
        teamCommentRepository.save(tc);

        auditService.log(author, "TEAM_COMMENT", "team", teamId, null, body.trim());
    }
}
