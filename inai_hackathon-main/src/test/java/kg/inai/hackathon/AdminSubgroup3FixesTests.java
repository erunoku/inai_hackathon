package kg.inai.hackathon;

import kg.inai.hackathon.entity.AuditLog;
import kg.inai.hackathon.entity.Hackathon;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.entity.enums.HackathonStatus;
import kg.inai.hackathon.entity.enums.JuryMode;
import kg.inai.hackathon.repository.HackathonRepository;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.CustomUserDetailsService;
import kg.inai.hackathon.security.TwoFactorService;
import kg.inai.hackathon.service.AuditService;
import kg.inai.hackathon.service.HackathonService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Исправления модулей подгруппы 3 (AdminController, HackathonService):
 * обход БП-01 через смену этапа, утечка токена сброса, фильтры журнала аудита,
 * назначение роли без выбранного пользователя.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminSubgroup3FixesTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private CustomUserDetailsService userDetailsService;
    @Autowired private UserRepository userRepository;
    @Autowired private HackathonRepository hackathonRepository;
    @Autowired private HackathonService hackathonService;
    @Autowired private AuditService auditService;

    private MockHttpSession verifiedSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(TwoFactorService.SESSION_2FA_VERIFIED, true);
        return session;
    }

    private User admin() {
        return userRepository.findByEmailIgnoreCase("admin@hackaton.kg").orElseThrow();
    }

    private Hackathon draftWithWeights(short w1, short w2) {
        Instant now = Instant.now();
        Hackathon form = new Hackathon();
        form.setTitle("Черновик БП-01 " + now.toEpochMilli());
        form.setShortDescription("Проверка суммы весов");
        form.setTaskText("Задача");
        form.setRegStart(now.plus(1, ChronoUnit.DAYS));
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
        return hackathonService.saveHackathon(admin(), form,
                List.of("A", "B"), List.of("", ""), List.of(w1, w2), List.of((short) 10, (short) 10), false);
    }

    @Test
    void stageChangeCannotBypassWeightRuleBp01() {
        Hackathon draft = draftWithWeights((short) 40, (short) 50);
        assertEquals(HackathonStatus.DRAFT, draft.getStatus());

        assertThrows(IllegalStateException.class,
                () -> hackathonService.changeStage(admin(), draft.getId(), HackathonStatus.RUNNING));
        assertEquals(HackathonStatus.DRAFT, hackathonRepository.findById(draft.getId()).orElseThrow().getStatus());

        Hackathon ok = draftWithWeights((short) 60, (short) 40);
        hackathonService.changeStage(admin(), ok.getId(), HackathonStatus.RUNNING);
        assertEquals(HackathonStatus.RUNNING, hackathonRepository.findById(ok.getId()).orElseThrow().getStatus());
    }

    @Test
    void finishedAndArchivedAreNotSetByStageSwitch() {
        Hackathon ok = draftWithWeights((short) 60, (short) 40);
        assertThrows(IllegalStateException.class,
                () -> hackathonService.changeStage(admin(), ok.getId(), HackathonStatus.FINISHED));
        assertThrows(IllegalStateException.class,
                () -> hackathonService.changeStage(admin(), ok.getId(), HackathonStatus.ARCHIVED));
        assertEquals(HackathonStatus.DRAFT, hackathonRepository.findById(ok.getId()).orElseThrow().getStatus());
    }

    @Test
    void resetPasswordDoesNotShowTokenToAdmin() throws Exception {
        var adminDetails = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        User target = userRepository.findByEmailIgnoreCase("lead1@hackaton.kg").orElseThrow();

        MvcResult res = mockMvc.perform(post("/admin/users/" + target.getId() + "/reset-password")
                        .with(user(adminDetails)).session(verifiedSession()).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String flash = String.valueOf(res.getFlashMap().get("success"));
        String token = userRepository.findById(target.getId()).orElseThrow().getResetToken();
        assertThat(token).isNotBlank();
        assertThat(flash).doesNotContain(token).doesNotContainIgnoringCase("токен");
    }

    @Test
    void grantRoleWithoutSelectedUserShowsErrorInsteadOf500() throws Exception {
        var adminDetails = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        Long hId = hackathonRepository.findAll().get(0).getId();

        MvcResult mentor = mockMvc.perform(post("/admin/mentors/grant")
                        .with(user(adminDetails)).session(verifiedSession()).with(csrf())
                        .param("userId", "").param("hackathonId", hId.toString()))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(mentor.getFlashMap().get("error")).isNotNull();

        MvcResult jury = mockMvc.perform(post("/admin/jury/grant")
                        .with(user(adminDetails)).session(verifiedSession()).with(csrf())
                        .param("userId", "").param("hackathonId", hId.toString()))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(jury.getFlashMap().get("error")).isNotNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void auditFiltersSearchWholeJournalAndDates() throws Exception {
        var adminDetails = userDetailsService.loadUserByUsername("admin@hackaton.kg");
        // Старая уникальная запись, затем 30 новых — она уходит дальше первой страницы
        auditService.log(admin(), "UNIQUE_OLD_ACTION", "platform", null, "было", "стало");
        for (int i = 0; i < 30; i++) {
            auditService.log(admin(), "BULK_FILLER", "platform", null, null, "n" + i);
        }

        MvcResult found = mockMvc.perform(get("/admin/audit").param("action", " unique_old ")
                        .with(user(adminDetails)).session(verifiedSession()))
                .andExpect(status().isOk()).andReturn();
        List<AuditLog> logs = (List<AuditLog>) found.getModelAndView().getModel().get("logs");
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getOldValue()).isEqualTo("было");
        assertThat(found.getResponse().getContentAsString()).contains("было");

        String tomorrow = LocalDate.now().plusDays(2).toString();
        MvcResult future = mockMvc.perform(get("/admin/audit").param("dateFrom", tomorrow)
                        .with(user(adminDetails)).session(verifiedSession()))
                .andExpect(status().isOk()).andReturn();
        assertThat((List<AuditLog>) future.getModelAndView().getModel().get("logs")).isEmpty();

        MvcResult csv = mockMvc.perform(get("/admin/audit/export").param("action", "UNIQUE_OLD")
                        .with(user(adminDetails)).session(verifiedSession()))
                .andExpect(status().isOk()).andReturn();
        String body = csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains("UNIQUE_OLD_ACTION").doesNotContain("BULK_FILLER");
    }
}
