package kg.inai.hackathon;

import kg.inai.hackathon.entity.Hackathon;
import kg.inai.hackathon.entity.Team;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.TeamStatus;
import kg.inai.hackathon.repository.HackathonRepository;
import kg.inai.hackathon.repository.MentorAssignmentRepository;
import kg.inai.hackathon.repository.TeamRepository;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.security.TwoFactorService;
import kg.inai.hackathon.service.NotificationService;
import kg.inai.hackathon.util.TimeUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminFixesTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private CustomUserDetailsService userDetailsService;
    @Autowired private UserRepository userRepository;
    @Autowired private HackathonRepository hackathonRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private MentorAssignmentRepository mentorAssignmentRepository;
    @Autowired private NotificationService notificationService;

    private MockHttpSession verifiedSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(TwoFactorService.SESSION_2FA_VERIFIED, true);
        return session;
    }

    @Test
    void testAdminTeamCardRendersAndActionsWork() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        Hackathon h = hackathonRepository.findAll().get(0);
        Team approvedTeam = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.APPROVED).get(0);

        MvcResult res = mockMvc.perform(get("/admin/teams/" + approvedTeam.getId())
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains(approvedTeam.getName());

        mockMvc.perform(post("/admin/teams/" + approvedTeam.getId() + "/set-prize")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("place", "1-е место"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/teams/" + approvedTeam.getId()));

        Team reloaded = teamRepository.findById(approvedTeam.getId()).orElseThrow();
        assertThat(reloaded.getPrizePlace()).isEqualTo("1-е место");
    }

    @Test
    void testAdminSettingsSaveAndReload() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");

        mockMvc.perform(post("/admin/settings/save")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("about", "О платформе INAI")
                        .param("partners", "Партнёр А\nПартнёр Б")
                        .param("faq", "Вопрос? Ответ.")
                        .param("supportContact", "support@inai.kg")
                        .param("institutions", "INAI.KG\nАУЦА\nКГТУ"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/settings"));

        MvcResult res = mockMvc.perform(get("/admin/settings")
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        String html = res.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("О платформе INAI").contains("support@inai.kg").contains("INAI.KG");
    }

    @Test
    void testAdminAssignmentPreviewAndManualAssign() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        Hackathon h = hackathonRepository.findAll().get(0);
        User mentor1 = userRepository.findByEmailIgnoreCase("mentor1@hackaton.kg").orElseThrow();
        Team unassigned = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.SUBMITTED).get(0);

        mockMvc.perform(post("/admin/assignment/round-robin-preview")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("hackathonId", String.valueOf(h.getId())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/assignment?hackathonId=" + h.getId() + "&previewAuto=true"));

        MvcResult previewRes = mockMvc.perform(get("/admin/assignment")
                        .param("hackathonId", String.valueOf(h.getId()))
                        .param("previewAuto", "true")
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(previewRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains(unassigned.getName());

        mockMvc.perform(post("/admin/assignment/assign")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("hackathonId", String.valueOf(h.getId()))
                        .param("teamId", String.valueOf(unassigned.getId()))
                        .param("mentorId", String.valueOf(mentor1.getId())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/assignment?hackathonId=" + h.getId()));
    }

    @Test
    void testAdminMentorsAndJuryPagesAndPoolActions() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        Hackathon h = hackathonRepository.findAll().get(0);
        User jury1 = userRepository.findByEmailIgnoreCase("jury1@hackaton.kg").orElseThrow();
        Team approvedTeam = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.APPROVED).get(0);

        mockMvc.perform(get("/admin/mentors")
                        .param("hackathonId", String.valueOf(h.getId()))
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("candidates"));

        mockMvc.perform(get("/admin/jury")
                        .param("hackathonId", String.valueOf(h.getId()))
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("candidates"));

        mockMvc.perform(post("/admin/jury/assign-pool")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("hackathonId", String.valueOf(h.getId()))
                        .param("teamId", String.valueOf(approvedTeam.getId()))
                        .param("juryId", String.valueOf(jury1.getId())))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(post("/admin/jury/unassign-pool")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("hackathonId", String.valueOf(h.getId()))
                        .param("teamId", String.valueOf(approvedTeam.getId()))
                        .param("juryId", String.valueOf(jury1.getId())))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void testAdminResultsDetailedViewAndPrize() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        Hackathon h = hackathonRepository.findAll().get(0);
        Team approvedTeam = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.APPROVED).get(0);

        mockMvc.perform(get("/admin/results")
                        .param("hackathonId", String.valueOf(h.getId()))
                        .param("view", "detailed")
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("viewMode", "detailed"));

        mockMvc.perform(post("/admin/results/set-prize")
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .param("hackathonId", String.valueOf(h.getId()))
                        .param("teamId", String.valueOf(approvedTeam.getId()))
                        .param("place", "2-е место"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/results?hackathonId=" + h.getId()));

        Team updated = teamRepository.findById(approvedTeam.getId()).orElseThrow();
        assertThat(updated.getPrizePlace()).isEqualTo("2-е место");
    }

    @Test
    void testMentorChatShowsMentorTeamCardLink() throws Exception {
        var mentor1 = userDetailsService.loadUserByUsername("mentor1@hackaton.kg");
        MvcResult res = mockMvc.perform(get("/chat")
                        .param("tab", "mentor")
                        .with(user(mentor1))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        String html = res.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html)
                .contains("/mentor/teams/")
                .doesNotContain("href=\"/teams/1\"")
                .doesNotContain("href=\"/teams/2\"");
    }

    @Test
    void testAdminBannerUploadAndHomepageRendering() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        Hackathon h = hackathonRepository.findAll().get(0);
        byte[] pngBytes = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MockMultipartFile file = new MockMultipartFile("bannerFile", "test-banner.png", "image/png", pngBytes);

        String storedUrl = null;
        try {
            mockMvc.perform(multipart("/admin/hackathons/save")
                            .file(file)
                            .with(user(admin))
                            .session(verifiedSession())
                            .with(csrf())
                            .param("id", String.valueOf(h.getId()))
                            .param("title", h.getTitle())
                            .param("shortDescription", h.getShortDescription())
                            .param("taskText", h.getTaskText())
                            .param("bannerBadge", "AUTUMN-HACK 2026")
                            .param("bannerLocation", "Бишкек · Кампус")
                            .param("bannerTheme", "FinTech & AI")
                            .param("bannerAudience", "Студенты и школьники")
                            .param("bannerOrganizer", "INAI.KG Lab")
                            .param("regStartStr", TimeUtils.formatForInput(h.getRegStart()))
                            .param("regDeadlineStr", TimeUtils.formatForInput(h.getRegDeadline()))
                            .param("submitDeadlineStr", TimeUtils.formatForInput(h.getSubmitDeadline()))
                            .param("mentorDeadlineStr", TimeUtils.formatForInput(h.getMentorDeadline()))
                            .param("juryStartStr", TimeUtils.formatForInput(h.getJuryStart()))
                            .param("juryDeadlineStr", TimeUtils.formatForInput(h.getJuryDeadline()))
                            .param("resultsDateStr", TimeUtils.formatForInput(h.getResultsDate()))
                            .param("minTeamSize", String.valueOf(h.getMinTeamSize()))
                            .param("maxTeamSize", String.valueOf(h.getMaxTeamSize()))
                            .param("mentorsPerTeam", String.valueOf(h.getMentorsPerTeam()))
                            .param("juryMode", h.getJuryMode().name())
                            .param("publishNow", "false"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/admin/hackathons/" + h.getId() + "/edit"));

            Hackathon updated = hackathonRepository.findById(h.getId()).orElseThrow();
            storedUrl = updated.getBannerUrl();
            assertThat(storedUrl).isNotNull().startsWith("/uploads/banners/").endsWith(".png");

            MvcResult homeAnon = mockMvc.perform(get("/"))
                    .andExpect(status().isOk())
                    .andReturn();
            String homeHtml = homeAnon.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(homeHtml)
                    .contains(storedUrl)
                    .contains("AUTUMN-HACK 2026")
                    .contains("Бишкек · Кампус")
                    .contains("FinTech &amp; AI")
                    .contains("INAI.KG Lab");

            MvcResult homeAdmin = mockMvc.perform(get("/")
                            .with(user(admin))
                            .session(verifiedSession()))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(homeAdmin.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .contains("/admin/hackathons/" + h.getId() + "/edit");
        } finally {
            if (storedUrl != null && storedUrl.startsWith("/uploads/banners/")) {
                Path p = Paths.get("data", "uploads", "banners", storedUrl.substring("/uploads/banners/".length()))
                        .toAbsolutePath().normalize();
                Files.deleteIfExists(p);
            }
        }
    }

    @Test
    void testAdminAndParticipantWorkspacesStrictlySeparated() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        var lead1 = userDetailsService.loadUserByUsername("lead1@hackaton.kg");

        // Admin CAN enter participant workspace (/dashboard, /teams/create, /teams/join, /workspace)
        MvcResult adminAsParticipant = mockMvc.perform(get("/dashboard").with(user(admin)).session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(adminAsParticipant.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("href=\"/teams/my\"")
                .contains("href=\"/admin\"")
                .contains("Чат и поддержка");

        mockMvc.perform(get("/teams/create").with(user(admin)).session(verifiedSession()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/teams/join").with(user(admin)).session(verifiedSession()))
                .andExpect(status().isOk());

        MvcResult workspaceRes = mockMvc.perform(get("/workspace").with(user(admin)).session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(workspaceRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("href=\"/admin\"")
                .contains("href=\"/dashboard\"");

        // Admin Desk navbar (/admin/dashboard) stays separated from participant team links and shows switch link to /dashboard
        MvcResult adminDash = mockMvc.perform(get("/admin/dashboard")
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        String adminHtml = adminDash.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(adminHtml)
                .contains("Чат и поддержка")
                .contains("href=\"/dashboard\"")
                .doesNotContain("href=\"/teams/my\"");

        // Participant navbar shows /dashboard, /teams/my, unified Chat & Support, and no /admin or separate /support nav link
        MvcResult partDash = mockMvc.perform(get("/dashboard").with(user(lead1)))
                .andExpect(status().isOk())
                .andReturn();
        String partHtml = partDash.getResponse().getContentAsString(StandardCharsets.UTF_8);
        String partHeader = partHtml.substring(partHtml.indexOf("<header"), partHtml.indexOf("</header>"));
        assertThat(partHtml)
                .contains("href=\"/dashboard\"")
                .contains("href=\"/teams/my\"")
                .contains("Чат и поддержка")
                .doesNotContain("href=\"/admin\"");
        assertThat(partHeader)
                .doesNotContain("href=\"/support\"");
    }

    @Test
    void testProfileNotificationsDarkThemeAndHackathonBentoPage() throws Exception {
        var lead1 = userDetailsService.loadUserByUsername("lead1@hackaton.kg");
        User lead1User = userRepository.findByEmailIgnoreCase("lead1@hackaton.kg").orElseThrow();
        notificationService.notify(lead1User, "TEST_NOTICE", "Тестовое уведомление", "Проверка тёмной темы");

        MvcResult profileRes = mockMvc.perform(get("/profile").with(user(lead1)))
                .andExpect(status().isOk())
                .andReturn();
        String profileHtml = profileRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(profileHtml)
                .doesNotContain("#eff6ff")
                .contains("profile-hero")
                .contains("notif-list")
                .contains("notif-item--unread")
                .contains("Тестовое уведомление");

        Hackathon h = hackathonRepository.findAll().get(0);
        MvcResult hackRes = mockMvc.perform(get("/hackathons/" + h.getId()).with(user(lead1)))
                .andExpect(status().isOk())
                .andReturn();
        String hackHtml = hackRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(hackHtml)
                .contains("hackathon-bento")
                .contains("milestone-tile")
                .contains("criterion-tile");
    }

    @Test
    void testBlockSplitMoveAndAssignToMentorIncludingDraftTeams() throws Exception {
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        var mentor1Principal = userDetailsService.loadUserByUsername("mentor1@hackaton.kg");
        User mentor1 = userRepository.findByEmailIgnoreCase("mentor1@hackaton.kg").orElseThrow();
        Hackathon h = hackathonRepository.findAll().get(0);

        // 1. Auto-split all hackathon teams (including DRAFT) into blocks of size 2
        mockMvc.perform(post("/admin/assignment/blocks/auto-split")
                        .with(user(admin)).with(csrf()).session(verifiedSession())
                        .param("hackathonId", h.getId().toString())
                        .param("mode", "BY_SIZE")
                        .param("blockSize", "2"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/assignment?hackathonId=" + h.getId()));

        Team draftTeam = teamRepository.findByHackathonIdAndStatus(h.getId(), TeamStatus.DRAFT).stream()
                .findFirst().orElseThrow();
        assertThat(draftTeam.getMentorBlock()).isNotNull().startsWith("Блок ");

        // 2. Move the DRAFT team into a named block "Спец-блок"
        mockMvc.perform(post("/admin/assignment/blocks/move")
                        .with(user(admin)).with(csrf()).session(verifiedSession())
                        .param("hackathonId", h.getId().toString())
                        .param("teamIds", draftTeam.getId().toString())
                        .param("customBlockName", "Спец-блок"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/assignment?hackathonId=" + h.getId()));

        Team moved = teamRepository.findById(draftTeam.getId()).orElseThrow();
        assertThat(moved.getMentorBlock()).isEqualTo("Спец-блок");

        // 3. Assign the entire "Спец-блок" (containing DRAFT team) to mentor1
        mockMvc.perform(post("/admin/assignment/blocks/assign")
                        .with(user(admin)).with(csrf()).session(verifiedSession())
                        .param("hackathonId", h.getId().toString())
                        .param("blockName", "Спец-блок")
                        .param("mentorId", mentor1.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/assignment?hackathonId=" + h.getId()));

        assertThat(mentorAssignmentRepository.existsByTeamIdAndMentorIdAndActiveTrue(draftTeam.getId(), mentor1.getId()))
                .isTrue();
        assertThat(teamRepository.findById(draftTeam.getId()).orElseThrow().getStatus())
                .isEqualTo(TeamStatus.DRAFT);

        // 4. Verify admin assignment board, mentor room, mentor card decision guard, and chat visibility
        MvcResult boardRes = mockMvc.perform(get("/admin/assignment")
                        .with(user(admin)).session(verifiedSession())
                        .param("hackathonId", h.getId().toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(boardRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("blocks-board")
                .contains("Спец-блок")
                .contains("Блок 1");

        MvcResult roomRes = mockMvc.perform(get("/mentor/room")
                        .with(user(mentor1Principal)).session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(roomRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains(draftTeam.getName())
                .contains("Спец-блок");

        // Mentor cannot PASS/REJECT a DRAFT team yet, must wait until submission
        MvcResult decisionAttempt = mockMvc.perform(post("/mentor/teams/" + draftTeam.getId() + "/decision")
                        .with(user(mentor1Principal)).with(csrf()).session(verifiedSession())
                        .param("decision", "PASS")
                        .param("comment", "Testing draft guard"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/mentor/teams/" + draftTeam.getId()))
                .andReturn();
        assertThat(decisionAttempt.getFlashMap().get("error")).asString()
                .contains("не отправила работу");

        // Mentor sees block badge in chat mentor conversations
        MvcResult chatRes = mockMvc.perform(get("/chat")
                        .with(user(mentor1Principal)).session(verifiedSession())
                        .param("tab", "mentor")
                        .param("teamId", draftTeam.getId().toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(chatRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Спец-блок")
                .contains(draftTeam.getName());
    }
}
