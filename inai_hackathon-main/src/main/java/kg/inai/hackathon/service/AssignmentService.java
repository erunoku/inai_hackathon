package kg.inai.hackathon.service;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class AssignmentService {

    private final MentorAssignmentRepository mentorAssignmentRepository;
    private final MentorDecisionRepository mentorDecisionRepository;
    private final JuryAssignmentRepository juryAssignmentRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public AssignmentService(MentorAssignmentRepository mentorAssignmentRepository,
                             MentorDecisionRepository mentorDecisionRepository,
                             JuryAssignmentRepository juryAssignmentRepository,
                             TeamRepository teamRepository,
                             TeamMemberRepository teamMemberRepository,
                             UserRepository userRepository,
                             UserRoleRepository userRoleRepository,
                             AuditService auditService,
                             NotificationService notificationService) {
        this.mentorAssignmentRepository = mentorAssignmentRepository;
        this.mentorDecisionRepository = mentorDecisionRepository;
        this.juryAssignmentRepository = juryAssignmentRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    public List<Team> getUnassignedSubmittedTeams(Long hackathonId) {
        List<Team> submitted = teamRepository.findByHackathonIdAndStatus(hackathonId, TeamStatus.SUBMITTED);
        List<Team> inReview = teamRepository.findByHackathonIdAndStatus(hackathonId, TeamStatus.IN_REVIEW);
        List<Team> candidates = new ArrayList<>(submitted);
        for (Team t : inReview) {
            int required = (t.getHackathon() != null && t.getHackathon().getMentorsPerTeam() != null)
                    ? Math.max(1, t.getHackathon().getMentorsPerTeam())
                    : 1;
            if (required > 1) {
                candidates.add(t);
            }
        }
        return candidates.stream()
                .filter(t -> {
                    int required = (t.getHackathon() != null && t.getHackathon().getMentorsPerTeam() != null)
                            ? Math.max(1, t.getHackathon().getMentorsPerTeam())
                            : 1;
                    return mentorAssignmentRepository.findByTeamIdAndActiveTrue(t.getId()).size() < required;
                })
                .toList();
    }

    public List<User> getMentorsForHackathon(Long hackathonId) {
        return userRoleRepository.findByRoleAndHackathonId(Role.MENTOR, hackathonId).stream()
                .map(UserRole::getUser)
                .toList();
    }

    public List<User> getJuryForHackathon(Long hackathonId) {
        return userRoleRepository.findByRoleAndHackathonId(Role.JURY, hackathonId).stream()
                .map(UserRole::getUser)
                .toList();
    }

    @Transactional
    public void assignTeamsToMentor(User admin, List<Long> teamIds, Long mentorId) {
        if (teamIds == null || teamIds.isEmpty()) {
            throw new IllegalArgumentException("Выберите хотя бы одну команду");
        }
        User mentor = userRepository.findById(mentorId)
                .orElseThrow(() -> new IllegalArgumentException("Ментор не найден"));

        int count = 0;
        for (Long teamId : teamIds) {
            Team team = teamRepository.findById(teamId)
                    .orElseThrow(() -> new IllegalArgumentException("Команда #" + teamId + " не найдена"));

            if (Instant.now().isAfter(team.getHackathon().getMentorDeadline())) {
                throw new IllegalStateException("Дедлайн работы менторов уже прошёл; распределение заблокировано");
            }
            if (team.getStatus() == TeamStatus.DRAFT) {
                throw new IllegalStateException("Запрещённый переход: команда «" + team.getName() + "» ещё не отправила работу");
            }
            if (teamMemberRepository.existsByTeamIdAndUserId(teamId, mentorId)) {
                throw new IllegalStateException("Конфликт интересов: ментор " + mentor.getFullName() + " состоит в команде «" + team.getName() + "»");
            }
            if (mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(teamId, mentorId)) {
                continue;
            }

            MentorAssignment ma = new MentorAssignment();
            ma.setTeam(team);
            ma.setMentor(mentor);
            ma.setAssignedBy(admin);
            ma.setAssignedAt(Instant.now());
            ma.setActive(true);
            mentorAssignmentRepository.save(ma);

            if (team.getStatus() == TeamStatus.SUBMITTED) {
                team.setStatus(TeamStatus.IN_REVIEW);
                teamRepository.save(team);
            }
            count++;
            auditService.log(admin, "MENTOR_ASSIGN", "team", teamId, null,
                    "Ментор: " + mentor.getFullName() + " (#" + mentorId + ")");
        }

        if (count > 0) {
            notificationService.notify(mentor, "TEAMS_ASSIGNED", "Вам назначено команд: " + count,
                    "Откройте комнату ментора для проверки закреплённых команд.");
        }
    }

    /**
     * Computes a round-robin load-balanced preview map: team -> mentor (TZ 7.8: "Распределить поровну").
     */
    public Map<Team, User> previewRoundRobin(Long hackathonId) {
        Map<Team, List<User>> multi = previewRoundRobinMulti(hackathonId);
        Map<Team, User> single = new LinkedHashMap<>();
        for (Map.Entry<Team, List<User>> e : multi.entrySet()) {
            if (!e.getValue().isEmpty()) {
                single.put(e.getKey(), e.getValue().get(0));
            }
        }
        return single;
    }

    /**
     * Computes a round-robin load-balanced preview supporting mentorsPerTeam >= 1 (TZ 7.8).
     */
    public Map<Team, List<User>> previewRoundRobinMulti(Long hackathonId) {
        List<Team> unassigned = getUnassignedSubmittedTeams(hackathonId);
        List<User> mentors = getMentorsForHackathon(hackathonId);
        if (mentors.isEmpty()) {
            throw new IllegalStateException("Для хакатона не назначено ни одного ментора");
        }
        if (unassigned.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, Long> load = new HashMap<>();
        for (User m : mentors) {
            long currentLoad = mentorAssignmentRepository
                    .findByMentorIdAndTeamHackathonIdAndActiveTrue(m.getId(), hackathonId).size();
            load.put(m.getId(), currentLoad);
        }

        Map<Team, List<User>> plan = new LinkedHashMap<>();
        for (Team team : unassigned) {
            List<MentorAssignment> activeAssignments = mentorAssignmentRepository.findByTeamIdAndActiveTrue(team.getId());
            Set<Long> alreadyAssignedIds = new HashSet<>();
            for (MentorAssignment ma : activeAssignments) {
                alreadyAssignedIds.add(ma.getMentor().getId());
            }
            int required = (team.getHackathon() != null && team.getHackathon().getMentorsPerTeam() != null)
                    ? Math.max(1, team.getHackathon().getMentorsPerTeam())
                    : 1;
            int needed = Math.max(0, required - alreadyAssignedIds.size());
            List<User> chosenForTeam = new ArrayList<>();
            for (int slot = 0; slot < needed; slot++) {
                List<User> eligible = mentors.stream()
                        .filter(m -> !alreadyAssignedIds.contains(m.getId()))
                        .filter(m -> !teamMemberRepository.existsByTeamIdAndUserId(team.getId(), m.getId()))
                        .sorted(Comparator.comparingLong((User m) -> load.getOrDefault(m.getId(), 0L))
                                .thenComparingLong(User::getId))
                        .toList();
                if (eligible.isEmpty()) {
                    throw new IllegalStateException("Нет доступного ментора без конфликта интересов для команды «" + team.getName() + "»");
                }
                User chosen = eligible.get(0);
                chosenForTeam.add(chosen);
                alreadyAssignedIds.add(chosen.getId());
                load.put(chosen.getId(), load.get(chosen.getId()) + 1);
            }
            if (!chosenForTeam.isEmpty()) {
                plan.put(team, chosenForTeam);
            }
        }
        return plan;
    }

    @Transactional
    public void confirmRoundRobin(User admin, Long hackathonId) {
        Map<Team, List<User>> plan = previewRoundRobinMulti(hackathonId);
        Map<Long, List<Long>> byMentor = new LinkedHashMap<>();
        for (Map.Entry<Team, List<User>> entry : plan.entrySet()) {
            for (User mentor : entry.getValue()) {
                byMentor.computeIfAbsent(mentor.getId(), k -> new ArrayList<>())
                        .add(entry.getKey().getId());
            }
        }
        for (Map.Entry<Long, List<Long>> entry : byMentor.entrySet()) {
            assignTeamsToMentor(admin, entry.getValue(), entry.getKey());
        }
    }

    @Transactional
    public void reassignTeam(User admin, Long teamId, Long newMentorId) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        if (teamMemberRepository.existsByTeamIdAndUserId(teamId, newMentorId)) {
            throw new IllegalStateException("Конфликт интересов: ментор состоит в этой команде");
        }
        User newMentor = userRepository.findById(newMentorId)
                .orElseThrow(() -> new IllegalArgumentException("Ментор не найден"));

        List<MentorAssignment> active = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId);
        StringBuilder oldMentors = new StringBuilder();
        for (MentorAssignment ma : active) {
            oldMentors.append(ma.getMentor().getFullName()).append(" ");
            ma.setActive(false);
            mentorAssignmentRepository.save(ma);
        }

        MentorAssignment next = new MentorAssignment();
        next.setTeam(team);
        next.setMentor(newMentor);
        next.setAssignedBy(admin);
        next.setAssignedAt(Instant.now());
        next.setActive(true);
        mentorAssignmentRepository.save(next);

        auditService.log(admin, "MENTOR_REASSIGN", "team", teamId, oldMentors.toString().trim(), newMentor.getFullName());
        notificationService.notify(newMentor, "TEAMS_ASSIGNED", "Вам переназначена команда «" + team.getName() + "»",
                "Администратор закрепил команду за вашей комнатой.");
    }

    @Transactional
    public void unassignTeam(User admin, Long teamId) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        if (mentorDecisionRepository.existsByTeamId(teamId)) {
            throw new IllegalStateException("Нельзя снять назначение: по команде уже принято решение ментора");
        }
        List<MentorAssignment> active = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId);
        for (MentorAssignment ma : active) {
            ma.setActive(false);
            mentorAssignmentRepository.save(ma);
        }
        if (team.getStatus() == TeamStatus.IN_REVIEW) {
            team.setStatus(TeamStatus.SUBMITTED);
            teamRepository.save(team);
        }
        auditService.log(admin, "MENTOR_UNASSIGN", "team", teamId, "IN_REVIEW", "SUBMITTED");
    }

    @Transactional
    public void assignTeamToJuryPool(User admin, Long teamId, Long juryId) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Команда не найдена"));
        User jury = userRepository.findById(juryId)
                .orElseThrow(() -> new IllegalArgumentException("Член жюри не найден"));
        if (!team.getStatus().isAtLeastApproved()) {
            throw new IllegalStateException("Назначать жюри можно только допущенным командам");
        }
        if (teamMemberRepository.existsByTeamIdAndUserId(teamId, juryId)) {
            throw new IllegalStateException("Конфликт интересов: член жюри состоит в этой команде");
        }
        boolean wasMentor = mentorAssignmentRepository.findByTeamIdAndActiveTrue(teamId).stream()
                .anyMatch(ma -> ma.getMentor().getId().equals(juryId));
        if (wasMentor) {
            throw new IllegalStateException("Конфликт интересов: этот пользователь был ментором данной команды");
        }
        if (!juryAssignmentRepository.existsByTeamIdAndJuryId(teamId, juryId)) {
            juryAssignmentRepository.save(new JuryAssignment(team, jury));
            auditService.log(admin, "JURY_POOL_ASSIGN", "team", teamId, null, jury.getFullName());
        }
    }
}
