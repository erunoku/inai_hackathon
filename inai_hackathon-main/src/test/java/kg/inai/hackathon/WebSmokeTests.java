package kg.inai.hackathon;

import kg.inai.hackathon.entity.User;
import kg.inai.hackathon.repository.UserRepository;
import kg.inai.hackathon.security.TwoFactorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WebSmokeTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    private MockHttpSession verifiedSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(TwoFactorService.SESSION_2FA_VERIFIED, true);
        return session;
    }

    @Test
    void testPublicPages() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().isOk());
        mockMvc.perform(get("/about")).andExpect(status().isOk());
        mockMvc.perform(get("/partners")).andExpect(status().isOk());
        mockMvc.perform(get("/faq")).andExpect(status().isOk());
        mockMvc.perform(get("/leaderboard")).andExpect(status().isOk());
        mockMvc.perform(get("/support")).andExpect(status().isOk());
        mockMvc.perform(get("/login")).andExpect(status().isOk());
        mockMvc.perform(get("/register")).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("lead1@hackaton.kg")
    void testParticipantPages() throws Exception {
        mockMvc.perform(get("/dashboard")).andExpect(status().isOk());
        mockMvc.perform(get("/profile")).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("mentor1@hackaton.kg")
    void testMentorPages() throws Exception {
        mockMvc.perform(get("/mentor/room").session(verifiedSession())).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("jury1@hackaton.kg")
    void testJuryPages() throws Exception {
        mockMvc.perform(get("/jury/teams").session(verifiedSession())).andExpect(status().isOk());
        mockMvc.perform(get("/jury/my-scores").session(verifiedSession())).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("admin@hackaton.kg")
    void testAdminPages() throws Exception {
        MockHttpSession session = verifiedSession();
        mockMvc.perform(get("/admin/dashboard").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/hackathons").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/users").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/teams").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/mentors").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/assignment").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/jury").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/results").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/audit").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/support").session(session)).andExpect(status().isOk());
        mockMvc.perform(get("/admin/settings").session(session)).andExpect(status().isOk());
    }

    @Test
    void testAdminFormLoginsRedirectTo2fa() throws Exception {
        String[][] accounts = {
                {"admin@hackaton.kg", "Admin123"},
                {"admin@hackathon.kg", "Admin123"},
                {"admin@inai.kg", "admin123"}
        };
        for (String[] acc : accounts) {
            mockMvc.perform(post("/login")
                            .with(csrf())
                            .param("username", acc[0])
                            .param("password", acc[1]))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/2fa"));
        }
    }

    @Test
    void testLockoutMessageAndNoExtensionWhileLocked() throws Exception {
        String email = "lead4@hackaton.kg";
        try {
            for (int i = 0; i < 5; i++) {
                mockMvc.perform(post("/login")
                                .with(csrf())
                                .param("username", email)
                                .param("password", "WrongPass999"))
                        .andExpect(status().is3xxRedirection());
            }

            User lockedUser = userRepository.findByEmailIgnoreCase(email).orElseThrow();
            assertThat(lockedUser.getFailedAttempts()).isEqualTo(5);
            assertThat(lockedUser.getLockedUntil()).isNotNull();

            MvcResult lockedAttempt = mockMvc.perform(post("/login")
                            .with(csrf())
                            .param("username", email)
                            .param("password", "User1234"))
                    .andExpect(status().is3xxRedirection())
                    .andReturn();

            String location = lockedAttempt.getResponse().getHeader("Location");
            assertThat(location).isNotNull();
            String decodedLocation = URLDecoder.decode(location, StandardCharsets.UTF_8);
            assertThat(decodedLocation).contains("Слишком много неудачных попыток");
            assertThat(decodedLocation).doesNotContain("Неверный e-mail или пароль");

            User afterLockedAttempt = userRepository.findByEmailIgnoreCase(email).orElseThrow();
            assertThat(afterLockedAttempt.getFailedAttempts()).isEqualTo(5);
        } finally {
            userRepository.findByEmailIgnoreCase(email).ifPresent(u -> {
                u.setFailedAttempts(0);
                u.setLockedUntil(null);
                userRepository.save(u);
            });
        }
    }
}
