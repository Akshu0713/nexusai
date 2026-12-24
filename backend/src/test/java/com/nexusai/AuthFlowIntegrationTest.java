package com.nexusai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nexusai.ai.EmbeddingProperties;
import com.nexusai.ai.EmbeddingSchemaValidator;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Full HTTP stack: real security filter chain, real database. */
@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.admin.email=admin@example.com",
        "app.admin.password=admin-password-123"
})
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class AuthFlowIntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static String newEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private MvcResult register(String email) throws Exception {
        return postJson("/api/v1/auth/register",
                "{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Test User\"}".formatted(email, PASSWORD))
                .andExpect(status().isCreated()).andReturn();
    }

    private static String accessToken(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions refresh(Cookie cookie) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").cookie(cookie).header("X-CSRF-Protection", "1"));
    }

    @Test
    void registeredUserIsAnEmployeeAndCanReadOwnProfile() throws Exception {
        String email = newEmail();
        MvcResult result = register(email);

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + accessToken(result)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("EMPLOYEE"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void requestsWithoutOrWithTamperedTokenAreRejected() throws Exception {
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());

        String token = accessToken(register(newEmail()));
        String tampered = token.substring(0, token.lastIndexOf('.') + 1) + "AAAAAAAA";
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminsCanListUsers() throws Exception {
        String employee = accessToken(register(newEmail()));
        mvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + employee))
                .andExpect(status().isForbidden());

        MvcResult login = postJson("/api/v1/auth/login",
                "{\"email\":\"admin@example.com\",\"password\":\"admin-password-123\"}")
                .andExpect(status().isOk()).andReturn();
        String admin = "Bearer " + accessToken(login);

        mvc.perform(get("/api/v1/admin/users").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        mvc.perform(get("/api/v1/admin/users?sort=passwordHash").header("Authorization", admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidAndDuplicateRegistrationsAreRejected() throws Exception {
        postJson("/api/v1/auth/register", "{\"email\":\"bad\",\"password\":\"short\",\"fullName\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());

        String email = newEmail();
        register(email);
        postJson("/api/v1/auth/register",
                "{\"email\":\"%s\",\"password\":\"%s\",\"fullName\":\"Again\"}".formatted(email.toUpperCase(), PASSWORD))
                .andExpect(status().isConflict());
    }

    @Test
    void reusingARefreshTokenRevokesEverySession() throws Exception {
        Cookie first = register(newEmail()).getResponse().getCookie("refresh_token");
        assertThat(first).isNotNull();
        assertThat(first.isHttpOnly()).isTrue();

        Cookie second = refresh(first).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("refresh_token");

        refresh(first).andExpect(status().isUnauthorized());    // replay
        refresh(second).andExpect(status().isUnauthorized());   // revoked by the replay
    }

    @Test
    void logoutEndsTheSessionAndRefreshNeedsTheCsrfHeader() throws Exception {
        Cookie cookie = register(newEmail()).getResponse().getCookie("refresh_token");

        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/logout").cookie(cookie).header("X-CSRF-Protection", "1"))
                .andExpect(status().isNoContent());
        refresh(cookie).andExpect(status().isUnauthorized());
    }

    @Test
    void startupFailsWhenTheDimensionDoesNotMatchTheColumn() {
        var validator = new EmbeddingSchemaValidator(jdbc, new EmbeddingProperties("other-model", 1536));

        assertThatThrownBy(() -> validator.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vector(768)");
    }
}
