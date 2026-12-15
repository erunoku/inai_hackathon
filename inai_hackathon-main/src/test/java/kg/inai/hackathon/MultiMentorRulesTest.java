package kg.inai.hackathon;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Decision;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.service.AssignmentService;
import kg.inai.hackathon.service.AuditService;
import kg.inai.hackathon.service.MentorService;
import kg.inai.hackathon.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MultiMentorRulesTest {

    @Mock private MentorAssignmentRepository mentorAssignmentRepository;
    @Mock private MentorDecisionRepository mentorDecisionRepository;
    @Mock private JuryAssignmentRepository juryAssignmentRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserRoleRepository userRoleRepository;
    @Mock private TeamCommentRepository teamCommentRepository;
    @Mock private AuditService auditService;
    @Mock private NotificationService notificationService;

    @InjectMocks private AssignmentService assignmentService;
    @InjectMocks private MentorService mentorService;

    @Test
    void roundRobinMultiAssignsDistinctMentorsPerTeam() {
        Hackathon h = new Hackathon();
        h.setId(1L);
        h.setMentorsPerTeam((short) 2);

        Team team = new Team();
        team.setId(100L);
        team.setName("MultiTeam");
        team.setHackathon(h);
        team.setStatus(TeamStatus.SUBMITTED);

        User m1 = user(10L, "M1");
        User m2 = user(20L, "M2");
        User m3 = user(30L, "M3");

        when(teamRepository.findByHackathonIdAndStatus(1L, TeamStatus.SUBMITTED)).thenReturn(List.of(team));
        when(teamRepository.findByHackathonIdAndStatus(1L, TeamStatus.IN_REVIEW)).thenReturn(List.of());
        when(teamRepository.findByHackathonIdAndStatus(1L, TeamStatus.DRAFT)).thenReturn(List.of());
        when(mentorAssignmentRepository.findByTeamIdAndActiveTrue(100L)).thenReturn(List.of());
        when(userRoleRepository.findByRoleAndHackathonId(Role.MENTOR, 1L))
                .thenReturn(List.of(role(m1, h), role(m2, h), role(m3, h)));
        when(mentorAssignmentRepository.findByMentorIdAndTeamHackathonIdAndActiveTrue(anyLong(), eq(1L)))
                .thenReturn(List.of());
        when(teamMemberRepository.existsByTeamIdAndUserId(eq(100L), anyLong())).thenReturn(false);

        Map<Team, List<User>> plan = assignmentService.previewRoundRobinMulti(1L);
        List<User> assigned = plan.get(team);

        assertNotNull(assigned);
        assertEquals(2, assigned.size());
        assertNotEquals(assigned.get(0).getId(), assigned.get(1).getId());
    }

    @Test
    void requireAllMentorsKeepsInReviewUntilAllPass() {
        Hackathon h = new Hackathon();
        h.setId(1L);
        h.setMentorsPerTeam((short) 2);
        h.setRequireAllMentors(true);
        h.setMentorDeadline(Instant.now().plus(1, ChronoUnit.DAYS));

        Team team = new Team();
        team.setId(100L);
        team.setName("MultiTeam");
        team.setHackathon(h);
        team.setStatus(TeamStatus.IN_REVIEW);

        User m1 = user(10L, "M1");
        User m2 = user(20L, "M2");

        MentorAssignment a1 = assignment(team, m1);
        MentorAssignment a2 = assignment(team, m2);

        when(mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(100L, 10L)).thenReturn(true);
        when(mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(100L, 20L)).thenReturn(true);
        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(mentorAssignmentRepository.findByTeamIdAndActiveTrue(100L)).thenReturn(List.of(a1, a2));
        when(teamMemberRepository.findByTeamId(100L)).thenReturn(List.of());

        // First mentor passes -> still IN_REVIEW
        when(mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(100L)).thenReturn(List.of());
        mentorService.makeDecision(m1, 100L, Decision.PASS, "Looks good", null);
        assertEquals(TeamStatus.IN_REVIEW, team.getStatus());

        // Second mentor passes -> now APPROVED
        MentorDecision d1 = new MentorDecision();
        d1.setMentor(m1);
        d1.setDecision(Decision.PASS);
        when(mentorDecisionRepository.findByTeamIdOrderByDecidedAtDesc(100L)).thenReturn(List.of(d1));
        mentorService.makeDecision(m2, 100L, Decision.PASS, "Confirmed", null);
        assertEquals(TeamStatus.APPROVED, team.getStatus());
    }

    private static User user(Long id, String name) {
        User u = new User();
        u.setId(id);
        u.setFullName(name);
        return u;
    }

    private static UserRole role(User u, Hackathon h) {
        UserRole ur = new UserRole();
        ur.setUser(u);
        ur.setRole(Role.MENTOR);
        ur.setHackathon(h);
        return ur;
    }

    private static MentorAssignment assignment(Team t, User m) {
        MentorAssignment ma = new MentorAssignment();
        ma.setTeam(t);
        ma.setMentor(m);
        ma.setActive(true);
        return ma;
    }
}
