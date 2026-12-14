package kg.inai.hackathon;

import kg.inai.hackathon.entity.*;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.*;
import kg.inai.hackathon.service.AuditService;
import kg.inai.hackathon.service.HackathonService;
import kg.inai.hackathon.service.NotificationService;
import kg.inai.hackathon.service.ScoringService;
import kg.inai.hackathon.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HackathonAndRoleRulesTest {

    @Mock private HackathonRepository hackathonRepository;
    @Mock private CriterionRepository criterionRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserRoleRepository userRoleRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private MentorAssignmentRepository mentorAssignmentRepository;
    @Mock private JuryScoreRepository juryScoreRepository;
    @Mock private JuryAssignmentRepository juryAssignmentRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuditService auditService;
    @Mock private NotificationService notificationService;

    @InjectMocks private HackathonService hackathonService;
    @InjectMocks private UserService userService;
    @InjectMocks private ScoringService scoringService;

    @Test
    void publishHackathonRejectsCriteriaWeightsNotEqualTo100() {
        User admin = user(1L, "Admin");
        Hackathon h = hackathon(10L, "AI Hack", HackathonStatus.DRAFT);

        Criterion c1 = criterion((short) 40);
        Criterion c2 = criterion((short) 50);

        when(hackathonRepository.findById(10L)).thenReturn(Optional.of(h));
        when(criterionRepository.findByHackathonIdOrderBySortOrderAsc(10L)).thenReturn(List.of(c1, c2));

        assertThrows(IllegalStateException.class, () -> hackathonService.publish(admin, 10L));
        assertEquals(HackathonStatus.DRAFT, h.getStatus());
        verify(hackathonRepository, never()).save(any());
    }

    @Test
    void publishHackathonSucceedsWhenWeightsSumTo100() {
        User admin = user(1L, "Admin");
        Hackathon h = hackathon(10L, "AI Hack", HackathonStatus.DRAFT);

        Criterion c1 = criterion((short) 60);
        Criterion c2 = criterion((short) 40);

        when(hackathonRepository.findById(10L)).thenReturn(Optional.of(h));
        when(criterionRepository.findByHackathonIdOrderBySortOrderAsc(10L)).thenReturn(List.of(c1, c2));

        hackathonService.publish(admin, 10L);

        assertEquals(HackathonStatus.PUBLISHED, h.getStatus());
        verify(hackathonRepository).save(h);
    }

    @Test
    void deleteHackathonRejectsWhenTeamsExist() {
        User admin = user(1L, "Admin");
        Hackathon h = hackathon(10L, "AI Hack", HackathonStatus.PUBLISHED);

        when(hackathonRepository.findById(10L)).thenReturn(Optional.of(h));
        when(teamRepository.countByHackathonId(10L)).thenReturn(2L);

        assertThrows(IllegalStateException.class, () -> hackathonService.delete(admin, 10L, "AI Hack"));
        verify(hackathonRepository, never()).delete(any());
    }

    @Test
    void revokeMentorRoleUnassignsInReviewTeamsBackToSubmitted() {
        User admin = user(1L, "Admin");
        User mentor = user(20L, "Mentor");
        Hackathon h = hackathon(10L, "AI Hack", HackathonStatus.MENTORING);

        UserRole ur = new UserRole();
        ur.setId(5L);
        ur.setUser(mentor);
        ur.setRole(Role.MENTOR);
        ur.setHackathon(h);

        Team inReview = new Team();
        inReview.setId(100L);
        inReview.setStatus(TeamStatus.IN_REVIEW);

        MentorAssignment ma = new MentorAssignment();
        ma.setTeam(inReview);
        ma.setMentor(mentor);
        ma.setActive(true);

        when(userRoleRepository.findById(5L)).thenReturn(Optional.of(ur));
        when(mentorAssignmentRepository.findByMentorIdAndTeamHackathonIdAndActiveTrue(20L, 10L))
                .thenReturn(List.of(ma));

        userService.revokeRole(admin, 5L);

        assertFalse(ma.isActive());
        assertEquals(TeamStatus.SUBMITTED, inReview.getStatus());
        verify(mentorAssignmentRepository).save(ma);
        verify(userRoleRepository).delete(ur);
    }

    @Test
    void publishResultsRejectsIncompleteJuryScoring() {
        User admin = user(1L, "Admin");
        Hackathon h = hackathon(10L, "AI Hack", HackathonStatus.JUDGING);
        h.setJuryMode(JuryMode.ALL_EVALUATE_ALL);

        Team approvedTeam = new Team();
        approvedTeam.setId(100L);
        approvedTeam.setName("NeuralKG");
        approvedTeam.setStatus(TeamStatus.APPROVED);

        when(hackathonRepository.findById(10L)).thenReturn(Optional.of(h));
        when(criterionRepository.findByHackathonIdOrderBySortOrderAsc(10L)).thenReturn(List.of());
        when(teamRepository.findByHackathonIdAndStatusIn(eq(10L), any())).thenReturn(List.of(approvedTeam));
        when(userRoleRepository.findByRoleAndHackathonId(Role.JURY, 10L)).thenReturn(List.of(new UserRole()));
        when(juryScoreRepository.findByTeamIdAndDraftFalse(100L)).thenReturn(List.of());

        assertThrows(IllegalStateException.class, () -> scoringService.publishResults(admin, 10L));
        assertFalse(h.isResultsPublished());
    }

    private static User user(Long id, String name) {
        User u = new User();
        u.setId(id);
        u.setFullName(name);
        return u;
    }

    private static Hackathon hackathon(Long id, String title, HackathonStatus status) {
        Hackathon h = new Hackathon();
        h.setId(id);
        h.setTitle(title);
        h.setStatus(status);
        return h;
    }

    private static Criterion criterion(short weight) {
        Criterion c = new Criterion();
        c.setWeight(weight);
        c.setMaxScore((short) 10);
        return c;
    }
}
