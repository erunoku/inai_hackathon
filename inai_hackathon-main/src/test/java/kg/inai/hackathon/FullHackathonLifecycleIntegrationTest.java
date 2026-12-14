package kg.inai.hackathon;

import kg.inai.hackathon.dto.RegisterRequest;
import kg.inai.hackathon.dto.TeamScoreResult;
import kg.inai.hackathon.dto.TeamSubmitRequest;
import kg.inai.hackathon.entity.Criterion;
import kg.inai.hackathon.entity.Hackathon;
import kg.inai.hackathon.entity.Team;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.Decision;
import kg.inai.hackathon.entity.enums.EducationType;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.entity.enums.Role;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.CriterionRepository;
import kg.inai.hackathon.repository.NotificationRepository;
import kg.inai.hackathon.repository.TeamRepository;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class FullHackathonLifecycleIntegrationTest {

    @Autowired private UserService userService;
    @Autowired private HackathonService hackathonService;
    @Autowired private TeamService teamService;
    @Autowired private AssignmentService assignmentService;
    @Autowired private MentorService mentorService;
    @Autowired private JuryService juryService;
    @Autowired private ScoringService scoringService;
    @Autowired private UserRepository userRepository;
    @Autowired private CriterionRepository criterionRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private NotificationRepository notificationRepository;

    @Test
    void endToEndHackathonLifecyclePerTz15_4() {
        User admin = userRepository.findByEmailIgnoreCase("admin@hackaton.kg").orElseThrow();

        // 1. Register participants, mentor, and 2 jury users
        User lead = registerUser("Lead E2E", "e2e_lead@inai.kg");
        User member = registerUser("Member E2E", "e2e_member@inai.kg");
        User mentor = registerUser("Mentor E2E", "e2e_mentor@inai.kg");
        User jury1 = registerUser("Jury One E2E", "e2e_jury1@inai.kg");
        User jury2 = registerUser("Jury Two E2E", "e2e_jury2@inai.kg");

        // 2. Create and publish hackathon with criteria summing to 100%
        Instant now = Instant.now();
        Hackathon form = new Hackathon();
        form.setTitle("E2E Lifecycle Hack 2026");
        form.setShortDescription("End-to-end test hackathon");
        form.setTaskText("Build a working prototype");
        form.setRegStart(now.minus(2, ChronoUnit.DAYS));
        form.setRegDeadline(now.plus(2, ChronoUnit.DAYS));
        form.setSubmitDeadline(now.plus(3, ChronoUnit.DAYS));
        form.setMentorDeadline(now.plus(4, ChronoUnit.DAYS));
        form.setJuryStart(now.plus(5, ChronoUnit.DAYS));
        form.setJuryDeadline(now.plus(6, ChronoUnit.DAYS));
        form.setResultsDate(now.plus(7, ChronoUnit.DAYS));
        form.setMinTeamSize((short) 1);
        form.setMaxTeamSize((short) 5);
        form.setMentorsPerTeam((short) 1);
        form.setJuryMode(JuryMode.ALL_EVALUATE_ALL);

        Hackathon hackathon = hackathonService.saveHackathon(
                admin, form,
                List.of("Tech", "Impact"),
                List.of("Tech quality", "Real impact"),
                List.of((short) 60, (short) 40),
                List.of((short) 10, (short) 10),
                true
        );
        assertEquals(HackathonStatus.PUBLISHED, hackathon.getStatus());
        hackathonService.changeStage(admin, hackathon.getId(), HackathonStatus.RUNNING);

        // 3. Grant MENTOR and JURY roles
        userService.grantRole(admin, mentor.getId(), Role.MENTOR, hackathon.getId());
        userService.grantRole(admin, jury1.getId(), Role.JURY, hackathon.getId());
        userService.grantRole(admin, jury2.getId(), Role.JURY, hackathon.getId());

        // 4. Create team, join by code, verify non-teamlead cannot submit, then teamlead submits
        Team team = teamService.createTeam(lead, hackathon.getId(), "E2E Squad");
        teamService.joinTeam(member, team.getJoinCode());

        TeamSubmitRequest req = new TeamSubmitRequest();
        req.setVideoUrl("https://youtu.be/e2e-demo");
        req.setPresentationUrl("https://docs.google.com/presentation/d/e2e");
        req.setProjectUrl("https://github.com/sagakri/inai_hackathon");

        assertThrows(AccessDeniedException.class, () -> teamService.submitWork(member, team.getId(), req));
        teamService.submitWork(lead, team.getId(), req);
        assertEquals(TeamStatus.SUBMITTED, teamRepository.findById(team.getId()).orElseThrow().getStatus());

        // 5. Admin distributes via Round-Robin -> IN_REVIEW
        assignmentService.confirmRoundRobin(admin, hackathon.getId());
        assertEquals(TeamStatus.IN_REVIEW, teamRepository.findById(team.getId()).orElseThrow().getStatus());

        // 6. Mentor passes -> APPROVED
        mentorService.makeDecision(mentor, team.getId(), Decision.PASS, "All links verified", "{\"ok\":true}");
        assertEquals(TeamStatus.APPROVED, teamRepository.findById(team.getId()).orElseThrow().getStatus());

        // 7. Open judging and score by 2 jury members
        hackathonService.changeStage(admin, hackathon.getId(), HackathonStatus.JUDGING);
        List<Criterion> criteria = criterionRepository.findByHackathonIdOrderBySortOrderAsc(hackathon.getId());
        Criterion tech = criteria.get(0);
        Criterion impact = criteria.get(1);

        // jury1: 8/10 tech (48), 6/10 impact (24) => 72
        juryService.saveScores(jury1, team.getId(), Map.of(tech.getId(), (short) 8, impact.getId(), (short) 6), Map.of(), false);
        // jury2: 10/10 tech (60), 8/10 impact (32) => 92
        juryService.saveScores(jury2, team.getId(), Map.of(tech.getId(), (short) 10, impact.getId(), (short) 8), Map.of(), false);

        assertEquals(TeamStatus.SCORED, teamRepository.findById(team.getId()).orElseThrow().getStatus());

        // 8. Admin publishes results -> FINISHED + leaderboard score = avg(72, 92) = 82.00
        scoringService.publishResults(admin, hackathon.getId());
        Hackathon finished = hackathonService.getById(hackathon.getId());
        assertTrue(finished.isResultsPublished());
        assertEquals(HackathonStatus.FINISHED, finished.getStatus());

        List<TeamScoreResult> results = scoringService.calculateResults(hackathon.getId());
        assertEquals(1, results.size());
        assertEquals(1, results.get(0).getRank());
        assertEquals(new BigDecimal("82.00"), results.get(0).getTotalScore());
    }

    @Test
    void deadline24hReminderIsSentOncePerHackathonForDraftTeams() {
        User admin = userRepository.findByEmailIgnoreCase("admin@hackaton.kg").orElseThrow();
        User lead = registerUser("Reminder Lead", "rem_lead@inai.kg");

        Instant now = Instant.now();
        Hackathon form = new Hackathon();
        form.setTitle("Reminder Hack 2026");
        form.setShortDescription("24h reminder test");
        form.setTaskText("Task");
        form.setRegStart(now.minus(1, ChronoUnit.DAYS));
        form.setRegDeadline(now.plus(6, ChronoUnit.HOURS));
        form.setSubmitDeadline(now.plus(12, ChronoUnit.HOURS));
        form.setMentorDeadline(now.plus(2, ChronoUnit.DAYS));
        form.setJuryStart(now.plus(3, ChronoUnit.DAYS));
        form.setJuryDeadline(now.plus(4, ChronoUnit.DAYS));
        form.setResultsDate(now.plus(5, ChronoUnit.DAYS));
        form.setMinTeamSize((short) 1);
        form.setMaxTeamSize((short) 5);
        form.setMentorsPerTeam((short) 1);
        form.setJuryMode(JuryMode.ALL_EVALUATE_ALL);

        Hackathon hackathon = hackathonService.saveHackathon(
                admin, form,
                List.of("Overall"), List.of("All"),
                List.of((short) 100), List.of((short) 10),
                true
        );
        hackathonService.changeStage(admin, hackathon.getId(), HackathonStatus.RUNNING);
        teamService.createTeam(lead, hackathon.getId(), "Draft Reminder Team");

        hackathonService.checkAndSendDeadlineReminders(now);
        assertTrue(notificationRepository.existsByUserIdAndTypeAndTitleContaining(
                lead.getId(), "SUBMIT_REMINDER_24H", hackathon.getTitle()));

        long countAfterFirst = notificationRepository.findTop20ByUserIdOrderByCreatedAtDesc(lead.getId()).stream()
                .filter(n -> "SUBMIT_REMINDER_24H".equals(n.getType()))
                .count();
        assertEquals(1L, countAfterFirst);

        // Second run must not duplicate reminder
        hackathonService.checkAndSendDeadlineReminders(now.plus(10, ChronoUnit.MINUTES));
        long countAfterSecond = notificationRepository.findTop20ByUserIdOrderByCreatedAtDesc(lead.getId()).stream()
                .filter(n -> "SUBMIT_REMINDER_24H".equals(n.getType()))
                .count();
        assertEquals(1L, countAfterSecond);
    }

    private User registerUser(String name, String email) {
        RegisterRequest req = new RegisterRequest();
        req.setFullName(name);
        req.setEducationType(EducationType.UNIVERSITY);
        req.setCollegeOrUniName("INAI.KG");
        req.setCourse((short) 2);
        req.setFaculty("Software Engineering");
        req.setEmail(email);
        req.setPassword("Pass12345");
        req.setConfirmPassword("Pass12345");
        req.setPhone("+996555123456");
        req.setConsent(true);
        return userService.register(req);
    }
}
