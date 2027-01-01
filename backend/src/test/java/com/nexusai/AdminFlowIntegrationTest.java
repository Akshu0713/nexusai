package com.nexusai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nexusai.chat.TicketDrafter;
import com.nexusai.ingestion.Embedder;
import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketPriority;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.storage.dir=target/test-documents",
        "app.admin.email=admin@example.com",
        "app.admin.password=admin-password-123"
})
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, AdminFlowIntegrationTest.FakeModels.class})
class AdminFlowIntegrationTest {

    @TestConfiguration
    static class FakeModels {
        @Bean
        @Primary
        TicketDrafter fakeDrafter() {
            return message -> Optional.of(new CreateTicketRequest("VPN is down", message, TicketPriority.HIGH));
        }

        @Bean
        @Primary
        Embedder fakeEmbedder() {
            return new Embedder() {
                @Override
                public List<float[]> embedDocuments(List<String> texts) {
                    return texts.stream().map(this::embedQuery).toList();
                }

                @Override
                public float[] embedQuery(String text) {
                    float[] vector = new float[768];
                    vector[0] = 1;
                    return vector;
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private MvcResult register(String email) throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"correct-horse-battery\",\"fullName\":\"T\"}".formatted(email);
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
    }

    private static String read(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }

    private MvcResult adminLogin() throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.com\",\"password\":\"admin-password-123\"}"))
                .andExpect(status().isOk()).andReturn();
    }

    private static String newEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void onlyAnAdminSeesStats() throws Exception {
        String employee = "Bearer " + read(register(newEmail()), "$.accessToken");

        mvc.perform(get("/api/v1/admin/stats").header("Authorization", employee)).andExpect(status().isForbidden());
    }

    @Test
    void anAnswerIsCountedAndTimed() throws Exception {
        String user = "Bearer " + read(register(newEmail()), "$.accessToken");
        String session = read(mvc.perform(post("/api/v1/chat/sessions").header("Authorization", user))
                .andReturn(), "$.id");
        mvc.perform(post("/api/v1/chat/sessions/" + session + "/messages").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"anything\"}"))
                .andExpect(status().isOk());

        String admin = "Bearer " + read(adminLogin(), "$.accessToken");
        mvc.perform(get("/api/v1/admin/stats").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers").value(1))
                .andExpect(jsonPath("$.answeredWithoutModel").value(1))
                .andExpect(jsonPath("$.averageRetrievalMs").isNumber());
    }

    private String draft(String user) throws Exception {
        String session = read(mvc.perform(post("/api/v1/chat/sessions").header("Authorization", user))
                .andReturn(), "$.id");
        return read(mvc.perform(post("/api/v1/chat/sessions/" + session + "/messages").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"My VPN is down, please raise a ticket\"}"))
                .andExpect(status().isOk()).andReturn(), "$.ticketDraft.actionId");
    }

    private Map<String, Integer> draftCounts(String admin) throws Exception {
        String body = mvc.perform(get("/api/v1/admin/stats").header("Authorization", admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.ticketDrafts");
    }

    @Test
    void draftsAreCountedByTheirCurrentState() throws Exception {
        String admin = "Bearer " + read(adminLogin(), "$.accessToken");
        String user = "Bearer " + read(register(newEmail()), "$.accessToken");
        Map<String, Integer> before = draftCounts(admin);

        mvc.perform(post("/api/v1/actions/" + draft(user) + "/confirm").header("Authorization", user))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/actions/" + draft(user) + "/cancel").header("Authorization", user))
                .andExpect(status().isNoContent());
        jdbc.update("update pending_actions set expires_at = now() - interval '1 minute' where id = ?::uuid",
                draft(user));
        draft(user);

        Map<String, Integer> after = draftCounts(admin);
        for (String state : List.of("CONFIRMED", "CANCELLED", "EXPIRED", "PENDING")) {
            assertThat(after.getOrDefault(state, 0) - before.getOrDefault(state, 0)).as(state).isEqualTo(1);
        }
    }

    @Test
    void aDisabledUserCannotSignIn() throws Exception {
        String email = newEmail();
        String id = read(register(email), "$.user.id");
        String admin = "Bearer " + read(adminLogin(), "$.accessToken");

        mvc.perform(patch("/api/v1/admin/users/" + id).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"correct-horse-battery\"}".formatted(email)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disablingEndsSessionsAtOnceAndEnablingDoesNotReviveThem() throws Exception {
        MvcResult registered = register(newEmail());
        String user = "Bearer " + read(registered, "$.accessToken");
        var cookie = registered.getResponse().getCookie("refresh_token");
        String path = "/api/v1/admin/users/" + read(registered, "$.user.id");
        String admin = "Bearer " + read(adminLogin(), "$.accessToken");
        mvc.perform(get("/api/v1/users/me").header("Authorization", user)).andExpect(status().isOk());

        mvc.perform(patch(path).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/users/me").header("Authorization", user)).andExpect(status().isUnauthorized());

        mvc.perform(patch(path).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie).header("X-CSRF-Protection", "1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anAdminCannotDisableThemselves() throws Exception {
        MvcResult login = adminLogin();

        mvc.perform(patch("/api/v1/admin/users/" + read(login, "$.user.id"))
                        .header("Authorization", "Bearer " + read(login, "$.accessToken"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isBadRequest());
    }
}
