package kg.inai.hackathon;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.service.AssignmentService;
import kg.inai.hackathon.service.AuditService;
import kg.inai.hackathon.service.JuryService;
import kg.inai.hackathon.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AssignmentAndJuryRulesTest {

    @Mock private MentorAssignmentRepository mentorAssignmentRepository;
    @Mock private MentorDecisionRepository mentorDecisionRepository;
    @Mock private JuryAssignmentRepository juryAssignmentRepository;
    @Mock private JuryScoreRepository juryScoreRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private CriterionRepository criterionRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserRoleRepository userRoleRepository;
    @Mock private AuditService auditService;
    @Mock private NotificationService notificationService;

    @InjectMocks private AssignmentService assignmentService;
    @InjectMocks private JuryService juryService;

    @Test
    void assignMentorRejectsConflictOfInterest() {
        User admin = user(1L, "Admin");
        User mentor = user(10L, "Mentor");
        Hackathon hackathon = activeHackathon();
        Team team = team(100L, "Alpha", hackathon, TeamStatus.SUBMITTED);

        when(userRepository.findById(10L)).thenReturn(Optional.of(mentor));
        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(teamMemberRepository.existsByTeamIdAndUserId(100L, 10L)).thenReturn(true);

        assertThrows(IllegalStateException.class, () ->
                assignmentService.assignTeamsToMentor(admin, List.of(100L), 10L));

        verify(mentorAssignmentRepository, never()).save(any());
    }

    @Test
    void assignMentorMovesSubmittedTeamToInReview() {
        User admin = user(1L, "Admin");
        User mentor = user(10L, "Mentor");
        Hackathon hackathon = activeHackathon();
        Team team = team(100L, "Alpha", hackathon, TeamStatus.SUBMITTED);

        when(userRepository.findById(10L)).thenReturn(Optional.of(mentor));
        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(teamMemberRepository.existsByTeamIdAndUserId(100L, 10L)).thenReturn(false);
        when(mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(100L, 10L)).thenReturn(false);

        assignmentService.assignTeamsToMentor(admin, List.of(100L), 10L);

        assertEquals(TeamStatus.IN_REVIEW, team.getStatus());
        verify(mentorAssignmentRepository).save(any(MentorAssignment.class));
        verify(teamRepository).save(team);
        verify(notificationService).notify(eq(mentor), eq("TEAMS_ASSIGNED"), anyString(), anyString());
    }

    @Test
    void roundRobinBalancesLoadAndSkipsConflictOfInterest() {
        Hackathon hackathon = activeHackathon();
        Team team1 = team(101L, "Alpha", hackathon, TeamStatus.SUBMITTED);
        Team team2 = team(102L, "Beta", hackathon, TeamStatus.SUBMITTED);

        User mentor1 = user(10L, "Mentor 1");
        User mentor2 = user(20L, "Mentor 2");

        UserRole r1 = new UserRole();
        r1.setUser(mentor1);
        r1.setRole(Role.MENTOR);
        r1.setHackathon(hackathon);
        UserRole r2 = new UserRole();
        r2.setUser(mentor2);
        r2.setRole(Role.MENTOR);
        r2.setHackathon(hackathon);

        when(teamRepository.findByHackathonIdAndStatus(1L, TeamStatus.SUBMITTED)).thenReturn(List.of(team1, team2));
        when(teamRepository.findByHackathonIdAndStatus(1L, TeamStatus.DRAFT)).thenReturn(List.of());
        when(teamRepository.findByHackathonIdAndStatus(1L, TeamStatus.IN_REVIEW)).thenReturn(List.of());
        when(mentorAssignmentRepository.findByTeamIdAndActiveTrue(anyLong())).thenReturn(List.of());
        when(userRoleRepository.findByRoleAndHackathonId(Role.MENTOR, 1L)).thenReturn(List.of(r1, r2));
        when(mentorAssignmentRepository.findByMentorIdAndTeamHackathonIdAndActiveTrue(10L, 1L)).thenReturn(List.of());
        when(mentorAssignmentRepository.findByMentorIdAndTeamHackathonIdAndActiveTrue(20L, 1L)).thenReturn(List.of());

        // Mentor 1 has COI on team1, so team1 must go to Mentor 2, and then team2 goes to Mentor 1 (load 0 < 1)
        when(teamMemberRepository.existsByTeamIdAndUserId(101L, 10L)).thenReturn(true);
        when(teamMemberRepository.existsByTeamIdAndUserId(101L, 20L)).thenReturn(false);
        when(teamMemberRepository.existsByTeamIdAndUserId(102L, 10L)).thenReturn(false);
        when(teamMemberRepository.existsByTeamIdAndUserId(102L, 20L)).thenReturn(false);

        Map<Team, User> plan = assignmentService.previewRoundRobin(1L);

        assertEquals(mentor2.getId(), plan.get(team1).getId());
        assertEquals(mentor1.getId(), plan.get(team2).getId());
    }

    @Test
    void juryCannotScoreTeamTheyMentored() {
        User jury = user(30L, "Jury/Mentor");
        Hackathon hackathon = activeHackathon();
        hackathon.setStatus(HackathonStatus.JUDGING);
        Team team = team(100L, "Alpha", hackathon, TeamStatus.APPROVED);

        MentorAssignment ma = new MentorAssignment();
        ma.setTeam(team);
        ma.setMentor(jury);
        ma.setActive(true);

        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(userRoleRepository.existsByUserIdAndRoleAndHackathonId(30L, Role.JURY, 1L)).thenReturn(true);
        when(teamMemberRepository.existsByTeamIdAndUserId(100L, 30L)).thenReturn(false);
        when(mentorAssignmentRepository.findByTeamIdAndActiveTrue(100L)).thenReturn(List.of(ma));

        assertThrows(IllegalStateException.class, () ->
                juryService.saveScores(jury, 100L, Map.of(1L, (short) 8), Map.of(), false));

        verify(juryScoreRepository, never()).save(any());
    }

    @Test
    void juryPoolModeBlocksUnassignedTeam() {
        User jury = user(30L, "Jury");
        Hackathon hackathon = activeHackathon();
        hackathon.setJuryMode(JuryMode.POOLS);
        Team team = team(100L, "Alpha", hackathon, TeamStatus.APPROVED);

        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(userRoleRepository.existsByUserIdAndRoleAndHackathonId(30L, Role.JURY, 1L)).thenReturn(true);
        when(juryAssignmentRepository.existsByTeamIdAndJuryId(100L, 30L)).thenReturn(false);

        assertThrows(AccessDeniedException.class, () ->
                juryService.getTeamForJuryOrThrow(jury, 100L));
    }

    @Test
    void juryScoreOutOfRangeIsRejected() {
        User jury = user(30L, "Jury");
        Hackathon hackathon = activeHackathon();
        hackathon.setStatus(HackathonStatus.JUDGING);
        Team team = team(100L, "Alpha", hackathon, TeamStatus.APPROVED);

        Criterion c1 = new Criterion();
        c1.setId(5L);
        c1.setName("Demo");
        c1.setMaxScore((short) 10);

        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(userRoleRepository.existsByUserIdAndRoleAndHackathonId(30L, Role.JURY, 1L)).thenReturn(true);
        when(teamMemberRepository.existsByTeamIdAndUserId(100L, 30L)).thenReturn(false);
        when(mentorAssignmentRepository.findByTeamIdAndActiveTrue(100L)).thenReturn(List.of());
        when(criterionRepository.findByHackathonIdOrderBySortOrderAsc(1L)).thenReturn(List.of(c1));

        assertThrows(IllegalArgumentException.class, () ->
                juryService.saveScores(jury, 100L, Map.of(5L, (short) 15), Map.of(), false));

        verify(juryScoreRepository, never()).save(any());
    }

    private static Hackathon activeHackathon() {
        Hackathon h = new Hackathon();
        h.setId(1L);
        h.setStatus(HackathonStatus.RUNNING);
        h.setJuryMode(JuryMode.ALL_EVALUATE_ALL);
        h.setMentorDeadline(Instant.now().plus(1, ChronoUnit.DAYS));
        h.setJuryStart(Instant.now().minus(1, ChronoUnit.HOURS));
        h.setJuryDeadline(Instant.now().plus(1, ChronoUnit.DAYS));
        return h;
    }

    private static User user(Long id, String name) {
        User u = new User();
        u.setId(id);
        u.setFullName(name);
        return u;
    }

    private static Team team(Long id, String name, Hackathon h, TeamStatus status) {
        Team t = new Team();
        t.setId(id);
        t.setName(name);
        t.setHackathon(h);
        t.setStatus(status);
        return t;
    }
}
