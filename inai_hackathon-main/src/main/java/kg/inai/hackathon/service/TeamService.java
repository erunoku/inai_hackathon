package kg.inai.hackathon.service;

import kg.inai.hackathon.dto.TeamSubmitRequest;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class TeamService {

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final HackathonRepository hackathonRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public TeamService(TeamRepository teamRepository,
                       TeamMemberRepository teamMemberRepository,
                       SubmissionRepository submissionRepository,
                       HackathonRepository hackathonRepository,
                       UserRepository userRepository,
                       AuditService auditService,
                       NotificationService notificationService) {
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.submissionRepository = submissionRepository;
        this.hackathonRepository = hackathonRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    public Team getById(Long id) {
        return teamRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
    }

    public Optional<Team> findUserTeamInHackathon(Long hackathonId, Long userId) {
        return teamMemberRepository.findByTeamHackathonIdAndUserId(hackathonId, userId)
                .map(TeamMember::getTeam);
    }

    public List<Team> findUserTeams(Long userId) {
        return teamMemberRepository.findByUserId(userId).stream()
                .map(TeamMember::getTeam)
                .toList();
    }

    @Transactional
    public Team createTeam(User creator, Long hackathonId, String name) {
        Hackathon hackathon = hackathonRepository.findById(hackathonId)
                .orElseThrow(() -> new IllegalArgumentException("Хакатон не найден"));
        if (hackathon.getStatus() == HackathonStatus.DRAFT || hackathon.getStatus() == HackathonStatus.ARCHIVED
                || hackathon.getStatus() == HackathonStatus.FINISHED) {
            throw new IllegalStateException("Регистрация на этот хакатон недоступна");
        }
        if (Instant.now().isAfter(hackathon.getRegDeadline())) {
            throw new IllegalStateException("Создание команды запрещено после дедлайна регистрации");
        }
        if (teamMemberRepository.existsByTeamHackathonIdAndUserId(hackathonId, creator.getId())) {
            throw new IllegalStateException("Вы уже состоите в команде в рамках этого хакатона");
        }
        String trimmed = name.trim();
        if (trimmed.length() < 3 || trimmed.length() > 50) {
            throw new IllegalArgumentException("Название команды должно быть от 3 до 50 символов");
        }
        if (teamRepository.existsByHackathonIdAndNameIgnoreCase(hackathonId, trimmed)) {
            throw new IllegalArgumentException("Команда с таким названием уже существует в этом хакатоне");
        }

        Team team = new Team();
        team.setHackathon(hackathon);
        team.setName(trimmed);
        team.setJoinCode(generateUniqueCode());
        team.setTeamlead(creator);
        team.setStatus(TeamStatus.DRAFT);
        team.setCreatedAt(Instant.now());
        team = teamRepository.save(team);

        TeamMember member = new TeamMember(team, creator);
        teamMemberRepository.save(member);

        auditService.log(creator, "TEAM_CREATE", "team", team.getId(), null, team.getName() + " (" + team.getJoinCode() + ")");
        notificationService.notify(creator, "TEAM_CREATED", "Команда «" + team.getName() + "» создана",
                "Код для приглашения участников: " + team.getJoinCode() + ". Вы назначены тимлидом.");
        return team;
    }

    @Transactional
    public Team joinTeam(User user, String joinCode) {
        Team team = teamRepository.findByJoinCodeIgnoreCase(joinCode.trim())
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        Hackathon hackathon = team.getHackathon();

        if (Instant.now().isAfter(hackathon.getRegDeadline())) {
            throw new IllegalStateException("Дедлайн регистрации уже прошёл");
        }
        if (teamMemberRepository.existsByTeamHackathonIdAndUserId(hackathon.getId(), user.getId())) {
            throw new IllegalStateException("Вы уже состоите в другой команде этого хакатона");
        }
        List<TeamMember> members = teamMemberRepository.findByTeamId(team.getId());
        if (members.size() >= hackathon.getMaxTeamSize()) {
            throw new IllegalStateException("Команда уже укомплектована (максимум " + hackathon.getMaxTeamSize() + " чел.)");
        }

        TeamMember tm = new TeamMember(team, user);
        teamMemberRepository.save(tm);

        auditService.log(user, "TEAM_JOIN", "team", team.getId(), null, user.getFullName());
        notificationService.notify(team.getTeamlead(), "TEAM_MEMBER_JOINED",
                "Новый участник в команде «" + team.getName() + "»",
                user.getFullName() + " присоединился к вашей команде.");
        return team;
    }

    @Transactional
    public void leaveTeam(User user, Long teamId) {
        Team team = getById(teamId);
        if (team.getTeamlead().getId().equals(user.getId())) {
            throw new IllegalStateException("Тимлид не может покинуть команду");
        }
        if (Instant.now().isAfter(team.getHackathon().getSubmitDeadline())) {
            throw new IllegalStateException("Выход из команды запрещён после дедлайна подачи работ");
        }
        TeamMember tm = teamMemberRepository.findById(new TeamMember.TeamMemberId(teamId, user.getId()))
                .orElseThrow(() -> new IllegalArgumentException("Вы не состоите в этой команде"));
        teamMemberRepository.delete(tm);
        auditService.log(user, "TEAM_LEAVE", "team", teamId, user.getFullName(), null);
    }

    @Transactional
    public Submission submitWork(User actor, Long teamId, TeamSubmitRequest req) {
        Team team = getById(teamId);
        // Server-side TEAMLEAD check per TZ 6.9
        if (!team.getTeamlead().getId().equals(actor.getId())) {
            throw new AccessDeniedException("Отправить работу может только тимлид команды");
        }
        if (Instant.now().isAfter(team.getHackathon().getSubmitDeadline())) {
            throw new IllegalStateException("Приём работ закрыт (дедлайн прошёл)");
        }
        if (team.getStatus() != TeamStatus.DRAFT && team.getStatus() != TeamStatus.SUBMITTED
                && team.getStatus() != TeamStatus.REWORK) {
            throw new IllegalStateException("Отправка невозможна в текущем статусе команды: " + team.getStatus().getLabel());
        }

        Optional<Submission> latestOpt = submissionRepository.findTopByTeamIdOrderByVersionDesc(teamId);
        short nextVersion = latestOpt.map(s -> (short) (s.getVersion() + 1)).orElse((short) 1);

        Submission sub = new Submission();
        sub.setTeam(team);
        sub.setVersion(nextVersion);
        sub.setVideoUrl(req.getVideoUrl().trim());
        sub.setPresentationUrl(req.getPresentationUrl().trim());
        sub.setProjectUrl(req.getProjectUrl().trim());
        sub.setSubmittedBy(actor);
        sub.setSubmittedAt(Instant.now());
        sub = submissionRepository.save(sub);

        String oldStatus = team.getStatus().name();
        team.setStatus(TeamStatus.SUBMITTED);
        teamRepository.save(team);

        auditService.log(actor, "TEAM_SUBMIT", "team", teamId, oldStatus,
                "Версия " + nextVersion + " -> SUBMITTED");

        List<TeamMember> members = teamMemberRepository.findByTeamId(teamId);
        for (TeamMember tm : members) {
            notificationService.notify(tm.getUser(), "WORK_SUBMITTED",
                    "Работа команды «" + team.getName() + "» отправлена (версия " + nextVersion + ")",
                    "Тимлид отправил ссылки: Видео, Презентация, Проект.");
        }
        return sub;
    }

    @Transactional
    public void changeTeamlead(User admin, Long teamId, Long newLeaderId) {
        Team team = getById(teamId);
        if (!teamMemberRepository.existsByTeamIdAndUserId(teamId, newLeaderId)) {
            throw new IllegalArgumentException("Новый тимлид должен быть участником этой команды");
        }
        User newLeader = userRepository.findById(newLeaderId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        String oldLeader = team.getTeamlead().getFullName() + " (#" + team.getTeamlead().getId() + ")";
        team.setTeamlead(newLeader);
        teamRepository.save(team);

        String newLeaderStr = newLeader.getFullName() + " (#" + newLeader.getId() + ")";
        auditService.log(admin, "TEAM_CHANGE_LEADER", "team", teamId, oldLeader, newLeaderStr);
    }

    @Transactional
    public void reopenRejectedTeam(User admin, Long teamId, String reason) {
        Team team = getById(teamId);
        if (team.getStatus() != TeamStatus.REJECTED) {
            throw new IllegalStateException("Пересмотр возможен только для отклонённой команды");
        }
        team.setStatus(TeamStatus.IN_REVIEW);
        teamRepository.save(team);
        auditService.log(admin, "TEAM_REOPEN", "team", teamId, "REJECTED",
                "IN_REVIEW (" + (reason != null ? reason : "") + ")");
    }

    @Transactional
    public void disbandTeam(User admin, Long teamId) {
        Team team = getById(teamId);
        if (Instant.now().isAfter(team.getHackathon().getSubmitDeadline())) {
            throw new IllegalStateException("Расформирование команды возможно только до дедлайна подачи работ");
        }
        String name = team.getName();
        teamRepository.delete(team);
        auditService.log(admin, "TEAM_DISBAND", "team", teamId, name, null);
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            }
            String code = sb.toString();
            if (!teamRepository.existsByJoinCode(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Не удалось сгенерировать уникальный код команды");
    }
}
