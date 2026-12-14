package kg.inai.hackathon;

import kg.inai.hackathon.dto.TeamScoreResult;
import kg.inai.hackathon.dto.TeamSubmitRequest;
import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.Decision;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CoreBusinessRulesTest {

    @Mock private TeamRepository teamRepository;
    @Mock private CriterionRepository criterionRepository;
    @Mock private JuryScoreRepository juryScoreRepository;
    @Mock private JuryAssignmentRepository juryAssignmentRepository;
    @Mock private UserRoleRepository userRoleRepository;
    @Mock private HackathonRepository hackathonRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private MentorAssignmentRepository mentorAssignmentRepository;
    @Mock private MentorDecisionRepository mentorDecisionRepository;
    @Mock private TeamCommentRepository teamCommentRepository;
    @Mock private SubmissionRepository submissionRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuditService auditService;
    @Mock private NotificationService notificationService;

    @InjectMocks private ScoringService scoringService;
    @InjectMocks private MentorService mentorService;
    @InjectMocks private TeamService teamService;

    @Test
    void scoringFormulaAndTieBreakingFollowSpec() {
        Hackathon hackathon = new Hackathon();
        hackathon.setId(1L);
        hackathon.setJuryMode(JuryMode.ALL_EVALUATE_ALL);

        Criterion c1 = new Criterion();
        c1.setId(10L);
        c1.setName("Innovation");
        c1.setWeight((short) 60);
        c1.setMaxScore((short) 10);
        c1.setSortOrder((short) 1);

        Criterion c2 = new Criterion();
        c2.setId(11L);
        c2.setName("Execution");
        c2.setWeight((short) 40);
        c2.setMaxScore((short) 10);
        c2.setSortOrder((short) 2);

        Team teamA = new Team();
        teamA.setId(100L);
        teamA.setName("Alpha");
        teamA.setStatus(TeamStatus.APPROVED);
        teamA.setCreatedAt(Instant.now().minus(2, ChronoUnit.HOURS));

        Team teamB = new Team();
        teamB.setId(101L);
        teamB.setName("Beta");
        teamB.setStatus(TeamStatus.APPROVED);
        teamB.setCreatedAt(Instant.now().minus(1, ChronoUnit.HOURS));

        User jury1 = new User();
        jury1.setId(200L);

        // Both teams score 80.00 total:
        // Alpha: c1=10/10*60=60, c2=5/10*40=20 => 80.00 (top criterion = 60.00)
        // Beta:  c1=8/10*60=48,  c2=8/10*40=32 => 80.00 (top criterion = 48.00)
        JuryScore a1 = score(teamA, jury1, c1, (short) 10);
        JuryScore a2 = score(teamA, jury1, c2, (short) 5);
        JuryScore b1 = score(teamB, jury1, c1, (short) 8);
        JuryScore b2 = score(teamB, jury1, c2, (short) 8);

        when(hackathonRepository.findById(1L)).thenReturn(Optional.of(hackathon));
        when(criterionRepository.findByHackathonIdOrderBySortOrderAsc(1L)).thenReturn(List.of(c1, c2));
        when(teamRepository.findByHackathonIdAndStatusIn(eq(1L), any())).thenReturn(List.of(teamB, teamA));
        when(userRoleRepository.findByRoleAndHackathonId(Role.JURY, 1L)).thenReturn(List.of(new UserRole()));
        when(juryScoreRepository.findByTeamIdAndDraftFalse(100L)).thenReturn(List.of(a1, a2));
        when(juryScoreRepository.findByTeamIdAndDraftFalse(101L)).thenReturn(List.of(b1, b2));

        List<TeamScoreResult> results = scoringService.calculateResults(1L);

        assertEquals(2, results.size());
        assertEquals(new BigDecimal("80.00"), results.get(0).getTotalScore());
        assertEquals(new BigDecimal("80.00"), results.get(1).getTotalScore());
        // Alpha wins tie-breaker because its top-weighted criterion contribution (60) > Beta's (48)
        assertEquals("Alpha", results.get(0).getTeam().getName());
        assertEquals(1, results.get(0).getRank());
        assertEquals("Beta", results.get(1).getTeam().getName());
        assertEquals(2, results.get(1).getRank());
    }

    @Test
    void mentorRejectRequiresAtLeast30Characters() {
        User mentor = new User();
        mentor.setId(50L);

        Hackathon hackathon = new Hackathon();
        hackathon.setId(1L);
        hackathon.setMentorDeadline(Instant.now().plus(1, ChronoUnit.DAYS));
        hackathon.setSubmitDeadline(Instant.now().plus(1, ChronoUnit.DAYS));

        Team team = new Team();
        team.setId(100L);
        team.setName("NeuralKG");
        team.setHackathon(hackathon);
        team.setStatus(TeamStatus.IN_REVIEW);

        when(mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(100L, 50L)).thenReturn(true);
        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));

        assertThrows(IllegalArgumentException.class, () ->
                mentorService.makeDecision(mentor, 100L, Decision.REJECT, "Too short comment", null));

        verify(mentorDecisionRepository, never()).save(any());
    }

    @Test
    void mentorPassApprovesTeamAndLogsAudit() {
        User mentor = new User();
        mentor.setId(50L);

        Hackathon hackathon = new Hackathon();
        hackathon.setId(1L);
        hackathon.setMentorDeadline(Instant.now().plus(1, ChronoUnit.DAYS));

        Team team = new Team();
        team.setId(100L);
        team.setName("NeuralKG");
        team.setHackathon(hackathon);
        team.setStatus(TeamStatus.IN_REVIEW);

        when(mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(100L, 50L)).thenReturn(true);
        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));
        when(teamMemberRepository.findByTeamId(100L)).thenReturn(List.of());

        mentorService.makeDecision(mentor, 100L, Decision.PASS, "All links verified", null);

        assertEquals(TeamStatus.APPROVED, team.getStatus());
        verify(mentorDecisionRepository).save(any(MentorDecision.class));
        verify(teamRepository).save(team);
        verify(auditService).log(eq(mentor), eq("MENTOR_DECISION_PASS"), eq("team"), eq(100L), eq("IN_REVIEW"), anyString());
    }

    @Test
    void nonTeamleadCannotSubmitTeamWork() {
        User teamlead = new User();
        teamlead.setId(1L);
        User member = new User();
        member.setId(2L);

        Team team = new Team();
        team.setId(100L);
        team.setTeamlead(teamlead);

        TeamSubmitRequest req = new TeamSubmitRequest();
        req.setVideoUrl("https://youtu.be/demo");
        req.setPresentationUrl("https://docs.google.com/presentation/d/demo");
        req.setProjectUrl("https://github.com/example/demo");

        when(teamRepository.findById(100L)).thenReturn(Optional.of(team));

        assertThrows(AccessDeniedException.class, () ->
                teamService.submitWork(member, 100L, req));
    }

    private static JuryScore score(Team team, User jury, Criterion criterion, short val) {
        JuryScore js = new JuryScore();
        js.setTeam(team);
        js.setJury(jury);
        js.setCriterion(criterion);
        js.setScore(val);
        js.setDraft(false);
        return js;
    }
}
