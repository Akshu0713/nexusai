package com.nexusai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.admin.email=admin@example.com",
        "app.admin.password=admin-password-123"
})
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class TicketFlowIntegrationTest {

    @Autowired MockMvc mvc;

    private String employee() throws Exception {
        String body = "{\"email\":\"user-%s@example.com\",\"password\":\"correct-horse-battery\",\"fullName\":\"T\"}"
                .formatted(UUID.randomUUID());
        return bearer(mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn());
    }

    private String admin() throws Exception {
        String body = "{\"email\":\"admin@example.com\",\"password\":\"admin-password-123\"}";
        return bearer(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn());
    }

    private static String bearer(MvcResult result) throws Exception {
        return "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private long createTicket(String token) throws Exception {
        String body = "{\"title\":\"VPN down\",\"description\":\"Cannot connect\",\"priority\":\"HIGH\"}";
        MvcResult result = mvc.perform(post("/api/v1/tickets").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn();
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        return id.longValue();
    }

    private ResultActions move(String token, long id, String to, long version) throws Exception {
        return mvc.perform(patch("/api/v1/admin/tickets/" + id).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"%s\",\"version\":%d}".formatted(to, version)));
    }

    @Test
    void ownerSeesTheTicketAndAnotherEmployeeDoesNot() throws Exception {
        String owner = employee();
        String stranger = employee();
        long id = createTicket(owner);

        mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", owner)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", stranger)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/tickets").header("Authorization", stranger))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0));
        mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", admin())).andExpect(status().isOk());
    }

    @Test
    void onlyTheAdminListNamesTheRequester() throws Exception {
        String owner = employee();
        long id = createTicket(owner);

        mvc.perform(get("/api/v1/admin/tickets?size=100").header("Authorization", admin()))
                .andExpect(jsonPath("$.items[?(@.id == %d)].requesterName".formatted(id)).value("T"))
                .andExpect(jsonPath("$.items[?(@.id == %d)].requesterEmail".formatted(id)).exists());
        mvc.perform(get("/api/v1/tickets").header("Authorization", owner))
                .andExpect(jsonPath("$.items[0].requesterEmail").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void onlyAdminsChangeStatus() throws Exception {
        String owner = employee();
        long id = createTicket(owner);

        move(owner, id, "RESOLVED", 0).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/tickets").header("Authorization", owner)).andExpect(status().isForbidden());
    }

    @Test
    void invalidTransitionsAndStaleVersionsAreConflicts() throws Exception {
        String admin = admin();
        long id = createTicket(employee());

        move(admin, id, "RESOLVED", 0).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        move(admin, id, "CLOSED", 0).andExpect(status().isConflict());   // stale version
        move(admin, id, "CLOSED", 1).andExpect(status().isOk());
        move(admin, id, "OPEN", 2).andExpect(status().isConflict());     // closed is final
    }

    @Test
    void badInputAndAnonymousCallsAreRejected() throws Exception {
        String owner = employee();

        mvc.perform(post("/api/v1/tickets").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\",\"description\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.priority").exists());
        mvc.perform(get("/api/v1/tickets?sort=title").header("Authorization", owner))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/tickets")).andExpect(status().isUnauthorized());
    }
}
