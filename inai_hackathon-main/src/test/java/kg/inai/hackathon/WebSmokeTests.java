package kg.inai.hackathon;

import kg.inai.hackathon.security.TwoFactorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WebSmokeTests {

    @Autowired
    private MockMvc mockMvc;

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
}
