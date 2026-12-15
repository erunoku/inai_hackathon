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
        List<Team> draft = teamRepository.findByHackathonIdAndStatus(hackathonId, TeamStatus.DRAFT);
        List<Team> submitted = teamRepository.findByHackathonIdAndStatus(hackathonId, TeamStatus.SUBMITTED);
        List<Team> inReview = teamRepository.findByHackathonIdAndStatus(hackathonId, TeamStatus.IN_REVIEW);
        Map<Long, Team> candidateMap = new LinkedHashMap<>();
        for (Team t : submitted) {
            candidateMap.put(t.getId(), t);
        }
        for (Team t : draft) {
            candidateMap.putIfAbsent(t.getId(), t);
        }
        for (Team t : inReview) {
            int required = (t.getHackathon() != null && t.getHackathon().getMentorsPerTeam() != null)
                    ? Math.max(1, t.getHackathon().getMentorsPerTeam())
                    : 1;
            if (required > 1) {
                candidateMap.putIfAbsent(t.getId(), t);
            }
        }
        return candidateMap.values().stream()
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
    public int autoSplitIntoBlocks(User admin, Long hackathonId, String mode, Integer blockSize,
                                   Integer blockCount, boolean onlyWithoutBlock) {
        List<Team> allTeams = new ArrayList<>(teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId));
        allTeams.sort(Comparator.comparing(Team::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Team::getId, Comparator.nullsLast(Comparator.naturalOrder())));

        int startNumber = 1;
        if (onlyWithoutBlock) {
            for (Team t : allTeams) {
                Integer idx = extractBlockIndex(t.getMentorBlock());
                if (idx != null && idx >= startNumber) {
                    startNumber = idx + 1;
                }
            }
        }

        List<Team> targets = onlyWithoutBlock
                ? allTeams.stream()
                        .filter(t -> t.getMentorBlock() == null || t.getMentorBlock().isBlank())
                        .toList()
                : allTeams;

        if (targets.isEmpty()) {
            throw new IllegalStateException("Нет команд для разбиения на блоки");
        }

        List<List<Team>> chunks = new ArrayList<>();
        String normalizedMode = mode != null ? mode.trim().toUpperCase(Locale.ROOT) : "BY_MENTORS";
        if ("BY_SIZE".equals(normalizedMode)) {
            int size = blockSize != null ? blockSize : 3;
            if (size < 1) {
                throw new IllegalArgumentException("Размер блока должен быть не менее 1");
            }
            for (int i = 0; i < targets.size(); i += size) {
                chunks.add(targets.subList(i, Math.min(targets.size(), i + size)));
            }
        } else if ("BY_COUNT".equals(normalizedMode)) {
            if (blockCount == null || blockCount < 1) {
                throw new IllegalArgumentException("Количество блоков должно быть не менее 1");
            }
            int k = Math.min(blockCount, targets.size());
            splitBalanced(targets, k, chunks);
        } else {
            List<User> mentors = getMentorsForHackathon(hackathonId);
            if (mentors.isEmpty()) {
                throw new IllegalStateException("Для хакатона не назначено ни одного ментора");
            }
            int k = Math.min(mentors.size(), targets.size());
            splitBalanced(targets, k, chunks);
        }

        for (int i = 0; i < chunks.size(); i++) {
            String blockName = "Блок " + (startNumber + i);
            for (Team t : chunks.get(i)) {
                t.setMentorBlock(blockName);
                teamRepository.save(t);
            }
        }

        auditService.log(admin, "BLOCK_AUTO_SPLIT", "hackathon", hackathonId, null,
                "mode=" + normalizedMode + ", teams=" + targets.size() + ", blocks=" + chunks.size());
        return chunks.size();
    }

    @Transactional
    public void setTeamsBlock(User admin, Long hackathonId, List<Long> teamIds, String blockName) {
        if (teamIds == null || teamIds.isEmpty()) {
            throw new IllegalArgumentException("Выберите хотя бы одну команду");
        }
        String normalized = (blockName == null || blockName.isBlank()) ? null : blockName.trim();
        if (normalized != null && normalized.length() > 60) {
            throw new IllegalArgumentException("Название блока не должно превышать 60 символов");
        }
        for (Long teamId : teamIds) {
            Team team = teamRepository.findById(teamId)
                    .orElseThrow(() -> new IllegalArgumentException("Команда #" + teamId + " не найдена"));
            if (!team.getHackathon().getId().equals(hackathonId)) {
                throw new IllegalArgumentException("Команда «" + team.getName() + "» относится к другому хакатону");
            }
            String oldBlock = team.getMentorBlock();
            team.setMentorBlock(normalized);
            teamRepository.save(team);
            auditService.log(admin, "TEAM_BLOCK_UPDATE", "team", teamId, oldBlock, normalized);
        }
    }

    @Transactional
    public void assignBlockToMentor(User admin, Long hackathonId, String blockName, Long mentorId) {
        if (blockName == null || blockName.isBlank()) {
            throw new IllegalArgumentException("Укажите название блока");
        }
        String cleanBlock = blockName.trim();
        List<Team> blockTeams = teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId).stream()
                .filter(t -> cleanBlock.equals(t.getMentorBlock()))
                .sorted(Comparator.comparing(Team::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Team::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (blockTeams.isEmpty()) {
            throw new IllegalStateException("В блоке «" + cleanBlock + "» нет команд");
        }

        User mentor = userRepository.findById(mentorId)
                .orElseThrow(() -> new IllegalArgumentException("Ментор не найден"));

        Instant now = Instant.now();
        for (Team team : blockTeams) {
            if (now.isAfter(team.getHackathon().getMentorDeadline())) {
                throw new IllegalStateException("Дедлайн работы менторов уже прошёл; распределение заблокировано");
            }
            if (teamMemberRepository.existsByTeamIdAndUserId(team.getId(), mentorId)) {
                throw new IllegalStateException("Конфликт интересов: ментор " + mentor.getFullName()
                        + " состоит в команде «" + team.getName() + "» из блока «" + cleanBlock + "»");
            }
            int mentorsPerTeam = (team.getHackathon().getMentorsPerTeam() != null)
                    ? Math.max(1, team.getHackathon().getMentorsPerTeam())
                    : 1;
            if (mentorsPerTeam == 1 && !mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(team.getId(), mentorId)) {
                List<MentorAssignment> existing = mentorAssignmentRepository.findByTeamIdAndActiveTrue(team.getId());
                if (!existing.isEmpty() && mentorDecisionRepository.existsByTeamId(team.getId())) {
                    throw new IllegalStateException("По команде «" + team.getName() + "» уже принято решение другого ментора");
                }
            }
        }

        int newlyAssigned = 0;
        for (Team team : blockTeams) {
            if (mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(team.getId(), mentorId)) {
                continue;
            }
            int mentorsPerTeam = (team.getHackathon().getMentorsPerTeam() != null)
                    ? Math.max(1, team.getHackathon().getMentorsPerTeam())
                    : 1;
            if (mentorsPerTeam == 1) {
                for (MentorAssignment old : mentorAssignmentRepository.findByTeamIdAndActiveTrue(team.getId())) {
                    old.setActive(false);
                    mentorAssignmentRepository.save(old);
                }
            }

            MentorAssignment ma = new MentorAssignment();
            ma.setTeam(team);
            ma.setMentor(mentor);
            ma.setAssignedBy(admin);
            ma.setAssignedAt(now);
            ma.setActive(true);
            mentorAssignmentRepository.save(ma);

            if (team.getStatus() == TeamStatus.SUBMITTED) {
                team.setStatus(TeamStatus.IN_REVIEW);
                teamRepository.save(team);
            }
            if (team.getTeamlead() != null) {
                notificationService.notify(team.getTeamlead(), "MENTOR_ASSIGNED",
                        "Вашей команде назначен ментор (" + cleanBlock + ")",
                        "Ментор " + mentor.getFullName() + " закреплён за вашим блоком. Вы можете общаться в чате.");
            }
            newlyAssigned++;
            auditService.log(admin, "MENTOR_ASSIGN", "team", team.getId(), null,
                    "Блок: " + cleanBlock + ", Ментор: " + mentor.getFullName() + " (#" + mentorId + ")");
        }

        if (newlyAssigned > 0) {
            notificationService.notify(mentor, "TEAMS_ASSIGNED",
                    "Вам назначен блок «" + cleanBlock + "» (команд: " + blockTeams.size() + ")",
                    "Откройте комнату ментора для работы с командами вашего блока.");
        }
        auditService.log(admin, "BLOCK_MENTOR_ASSIGN", "hackathon", hackathonId, null,
                cleanBlock + " -> " + mentor.getFullName() + " (" + newlyAssigned + "/" + blockTeams.size() + ")");
    }

    @Transactional
    public int assignAllBlocksAuto(User admin, Long hackathonId) {
        List<Team> allTeams = teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId);
        Map<String, List<Team>> blocks = groupTeamsByBlock(allTeams);
        if (blocks.isEmpty()) {
            throw new IllegalStateException("Сначала разделите команды на блоки");
        }
        List<User> mentors = getMentorsForHackathon(hackathonId);
        if (mentors.isEmpty()) {
            throw new IllegalStateException("Для хакатона не назначено ни одного ментора");
        }

        Map<Long, Long> load = new HashMap<>();
        for (User m : mentors) {
            long current = mentorAssignmentRepository
                    .findByMentorIdAndTeamHackathonIdAndActiveTrue(m.getId(), hackathonId).size();
            load.put(m.getId(), current);
        }

        int assignedBlocks = 0;
        for (Map.Entry<String, List<Team>> entry : blocks.entrySet()) {
            String blockName = entry.getKey();
            List<Team> blockTeams = entry.getValue();

            // Skip blocks where every team already shares at least one common active mentor
            if (blockHasSharedActiveMentor(blockTeams)) {
                continue;
            }

            List<User> eligible = mentors.stream()
                    .filter(m -> blockTeams.stream()
                            .noneMatch(t -> teamMemberRepository.existsByTeamIdAndUserId(t.getId(), m.getId())))
                    .sorted(Comparator.comparingLong((User m) -> load.getOrDefault(m.getId(), 0L))
                            .thenComparingLong(User::getId))
                    .toList();
            if (eligible.isEmpty()) {
                throw new IllegalStateException("Нет ментора без конфликта интересов для блока «" + blockName + "»");
            }

            User chosen = eligible.get(0);
            assignBlockToMentor(admin, hackathonId, blockName, chosen.getId());
            load.put(chosen.getId(), load.getOrDefault(chosen.getId(), 0L) + blockTeams.size());
            assignedBlocks++;
        }
        return assignedBlocks;
    }

    @Transactional
    public void unassignBlock(User admin, Long hackathonId, String blockName) {
        if (blockName == null || blockName.isBlank()) {
            return;
        }
        String cleanBlock = blockName.trim();
        List<Team> blockTeams = teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId).stream()
                .filter(t -> cleanBlock.equals(t.getMentorBlock()))
                .toList();
        for (Team t : blockTeams) {
            boolean hasActive = !mentorAssignmentRepository.findByTeamIdAndActiveTrue(t.getId()).isEmpty();
            if (hasActive && !mentorDecisionRepository.existsByTeamId(t.getId())) {
                unassignTeam(admin, t.getId());
            }
        }
    }

    @Transactional
    public void clearBlocks(User admin, Long hackathonId) {
        List<Team> allTeams = teamRepository.findByHackathonIdOrderByCreatedAtDesc(hackathonId);
        int cleared = 0;
        for (Team t : allTeams) {
            if (t.getMentorBlock() != null && !t.getMentorBlock().isBlank()) {
                t.setMentorBlock(null);
                teamRepository.save(t);
                cleared++;
            }
        }
        auditService.log(admin, "BLOCK_CLEAR", "hackathon", hackathonId, String.valueOf(cleared), null);
    }

    public static Map<String, List<Team>> groupTeamsByBlock(List<Team> teams) {
        Map<String, List<Team>> raw = new LinkedHashMap<>();
        List<Team> sorted = new ArrayList<>(teams);
        sorted.sort(Comparator.comparing(Team::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Team::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        for (Team t : sorted) {
            if (t.getMentorBlock() != null && !t.getMentorBlock().isBlank()) {
                raw.computeIfAbsent(t.getMentorBlock().trim(), k -> new ArrayList<>()).add(t);
            }
        }
        List<String> keys = new ArrayList<>(raw.keySet());
        keys.sort((a, b) -> {
            Integer ia = extractBlockIndex(a);
            Integer ib = extractBlockIndex(b);
            if (ia != null && ib != null) {
                int cmp = Integer.compare(ia, ib);
                if (cmp != 0) return cmp;
            } else if (ia != null) {
                return -1;
            } else if (ib != null) {
                return 1;
            }
            return a.compareToIgnoreCase(b);
        });
        Map<String, List<Team>> ordered = new LinkedHashMap<>();
        for (String k : keys) {
            ordered.put(k, raw.get(k));
        }
        return ordered;
    }

    private static void splitBalanced(List<Team> targets, int k, List<List<Team>> chunks) {
        int n = targets.size();
        int base = n / k;
        int rem = n % k;
        int idx = 0;
        for (int i = 0; i < k; i++) {
            int size = base + (i < rem ? 1 : 0);
            chunks.add(targets.subList(idx, idx + size));
            idx += size;
        }
    }

    private static Integer extractBlockIndex(String blockName) {
        if (blockName == null) return null;
        String trimmed = blockName.trim();
        if (trimmed.regionMatches(true, 0, "Блок ", 0, 5)) {
            try {
                return Integer.parseInt(trimmed.substring(5).trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean blockHasSharedActiveMentor(List<Team> blockTeams) {
        Set<Long> common = null;
        for (Team t : blockTeams) {
            Set<Long> activeMentorIds = mentorAssignmentRepository.findByTeamIdAndActiveTrue(t.getId()).stream()
                    .map(ma -> ma.getMentor().getId())
                    .collect(java.util.stream.Collectors.toSet());
            if (activeMentorIds.isEmpty()) {
                return false;
            }
            if (common == null) {
                common = new HashSet<>(activeMentorIds);
            } else {
                common.retainAll(activeMentorIds);
            }
            if (common.isEmpty()) {
                return false;
            }
        }
        return common != null && !common.isEmpty();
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

    @Transactional
    public void unassignTeamFromJuryPool(User admin, Long teamId, Long juryId) {
        if (juryAssignmentRepository.existsByTeamIdAndJuryId(teamId, juryId)) {
            juryAssignmentRepository.deleteByTeamIdAndJuryId(teamId, juryId);
            auditService.log(admin, "JURY_POOL_UNASSIGN", "team", teamId, String.valueOf(juryId), null);
        }
    }
}
