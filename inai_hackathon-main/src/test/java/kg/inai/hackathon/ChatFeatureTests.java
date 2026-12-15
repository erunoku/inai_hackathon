package kg.inai.hackathon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.inai.hackathon.entity.Team;
import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.repository.TeamMemberRepository;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.TwoFactorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ChatFeatureTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private kg.inai.hackathon.security.CustomUserDetailsService userDetailsService;

    private MockHttpSession verifiedSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(TwoFactorService.SESSION_2FA_VERIFIED, true);
        return session;
    }

    @Test
    void testChatTabsLoadForParticipantMentorAndAdmin() throws Exception {
        var lead1 = userDetailsService.loadUserByUsername("lead1@hackaton.kg");
        var mentor1 = userDetailsService.loadUserByUsername("mentor1@hackaton.kg");
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");

        for (String tab : new String[]{"general", "mentor", "support"}) {
            mockMvc.perform(get("/chat").param("tab", tab).with(user(lead1)))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/chat").param("tab", tab).with(user(mentor1)).session(verifiedSession()))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/chat").param("tab", tab).with(user(admin)).session(verifiedSession()))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void testGeneralChatPostReadAndPermissionsOnDelete() throws Exception {
        var lead1 = userDetailsService.loadUserByUsername("lead1@hackaton.kg");
        var lead2 = userDetailsService.loadUserByUsername("lead2@hackaton.kg");
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");

        MvcResult postRes = mockMvc.perform(post("/api/chat/general")
                        .with(user(lead1))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Привет всем из общего чата!\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode created = objectMapper.readTree(postRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        long msgId = created.get("id").asLong();
        assertThat(created.get("body").asText()).isEqualTo("Привет всем из общего чата!");

        MvcResult listRes = mockMvc.perform(get("/api/chat/messages")
                        .param("tab", "general")
                        .with(user(lead2)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listRes.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("Привет всем из общего чата!");

        // Another participant cannot delete lead1's message
        mockMvc.perform(delete("/api/chat/general/" + msgId)
                        .with(user(lead2))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        // Admin can moderate/delete message
        mockMvc.perform(delete("/api/chat/general/" + msgId)
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    @Test
    void testMentorChatIsolationBetweenTeams() throws Exception {
        User lead1User = userRepository.findByEmailIgnoreCase("lead1@hackaton.kg").orElseThrow();
        Team team1 = teamMemberRepository.findByUserId(lead1User.getId()).get(0).getTeam();

        var lead1 = userDetailsService.loadUserByUsername("lead1@hackaton.kg");
        var mentor1 = userDetailsService.loadUserByUsername("mentor1@hackaton.kg");
        var lead2 = userDetailsService.loadUserByUsername("lead2@hackaton.kg");

        mockMvc.perform(post("/api/chat/mentor/" + team1.getId())
                        .with(user(lead1))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Вопрос ментору по демо\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/chat/mentor/" + team1.getId())
                        .with(user(mentor1))
                        .session(verifiedSession())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Отличный прогресс, проверил ссылки\"}"))
                .andExpect(status().isOk());

        MvcResult mentorRead = mockMvc.perform(get("/api/chat/messages")
                        .param("tab", "mentor")
                        .param("teamId", String.valueOf(team1.getId()))
                        .with(user(mentor1))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(mentorRead.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Вопрос ментору по демо")
                .contains("Отличный прогресс, проверил ссылки");

        // lead2 is in another team and must be blocked with 403
        mockMvc.perform(get("/api/chat/messages")
                        .param("tab", "mentor")
                        .param("teamId", String.valueOf(team1.getId()))
                        .with(user(lead2)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/chat/mentor/" + team1.getId())
                        .with(user(lead2))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Чужое сообщение\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void testTwoWayAdminSupportChatAndAdminSupportPageRendering() throws Exception {
        var lead1 = userDetailsService.loadUserByUsername("lead1@hackaton.kg");
        var lead2 = userDetailsService.loadUserByUsername("lead2@hackaton.kg");
        var admin = userDetailsService.loadUserByUsername("admin@hackaton.kg");

        MvcResult createRes = mockMvc.perform(post("/chat/support/new")
                        .with(user(lead1))
                        .with(csrf())
                        .param("subject", "Вопрос по регламенту")
                        .param("body", "Можно ли обновить состав команды?"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = createRes.getResponse().getHeader("Location");
        assertThat(location).isNotNull().contains("ticketId=");
        long ticketId = Long.parseLong(location.substring(location.indexOf("ticketId=") + "ticketId=".length()));

        // Admin replies via chat API
        mockMvc.perform(post("/api/chat/support/" + ticketId)
                        .with(user(admin))
                        .session(verifiedSession())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Да, до дедлайна подачи можно.\",\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusName").value("IN_PROGRESS"));

        // Participant sends follow-up message
        mockMvc.perform(post("/api/chat/support/" + ticketId)
                        .with(user(lead1))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Спасибо, всё понятно!\"}"))
                .andExpect(status().isOk());

        MvcResult threadRes = mockMvc.perform(get("/api/chat/messages")
                        .param("tab", "support")
                        .param("ticketId", String.valueOf(ticketId))
                        .with(user(lead1)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(threadRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Можно ли обновить состав команды?")
                .contains("Да, до дедлайна подачи можно.")
                .contains("Спасибо, всё понятно!");

        // Another user cannot access lead1's support ticket
        mockMvc.perform(get("/api/chat/messages")
                        .param("tab", "support")
                        .param("ticketId", String.valueOf(ticketId))
                        .with(user(lead2)))
                .andExpect(status().isForbidden());

        // Admin support page renders with tickets without Thymeleaf/SpEL errors
        MvcResult adminSupportRes = mockMvc.perform(get("/admin/support")
                        .with(user(admin))
                        .session(verifiedSession()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(adminSupportRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("Вопрос по регламенту");
    }
}
