package com.nexusai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nexusai.chat.TicketStatusSelector;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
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
import org.springframework.test.web.servlet.ResultActions;

/** A fake selector: this checks authorisation and argument checks, not whether the model calls the tool. */
@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.storage.dir=target/test-documents",
        "app.admin.email=admin@example.com",
        "app.admin.password=admin-password-123"
})
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, TicketStatusChatIntegrationTest.FakeModels.class})
class TicketStatusChatIntegrationTest {

    @TestConfiguration
    static class FakeModels {
        @Bean
        @Primary
        TicketStatusSelector fakeSelector() {
            return message -> {
                if (message.contains("NOTOOL")) {
                    return Optional.empty();
                }
                if (message.contains("WRONGID")) {
                    return Optional.of("999999");
                }
                var number = Pattern.compile("\\d+").matcher(message);
                return number.find() ? Optional.of(number.group()) : Optional.empty();
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private static String bearer(MvcResult result) throws Exception {
        return "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken");
    }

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

    private long ticket(String token) throws Exception {
        String body = "{\"title\":\"Secret printer fault\",\"description\":\"Jammed\",\"priority\":\"LOW\"}";
        MvcResult result = mvc.perform(post("/api/v1/tickets").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.<Number>read(result.getResponse().getContentAsString(), "$.id").longValue();
    }

    private ResultActions say(String token, String message) throws Exception {
        MvcResult session = mvc.perform(post("/api/v1/chat/sessions").header("Authorization", token))
                .andExpect(status().isCreated()).andReturn();
        String id = JsonPath.read(session.getResponse().getContentAsString(), "$.id");
        return mvc.perform(post("/api/v1/chat/sessions/" + id + "/messages").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"%s\"}".formatted(message)));
    }

    private int logged(long ticket, String outcome) {
        return jdbc.queryForObject("""
                select count(*) from tool_execution_logs
                where tool_name = 'getTicketStatus' and arguments->>'ticketId' = ? and outcome = ?
                """, Integer.class, Long.toString(ticket), outcome);
    }

    @Test
    void theOwnerAndAnAdminSeeTheStatus() throws Exception {
        String owner = employee();
        long id = ticket(owner);

        say(owner, "status of ticket #" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(containsString("is OPEN with LOW priority")));
        say(admin(), "status of ticket #" + id)
                .andExpect(jsonPath("$.answer").value(containsString("Secret printer fault")));

        assertThat(logged(id, "FOUND")).isEqualTo(2);
    }

    @Test
    void anotherEmployeeLearnsNothingAboutTheTicket() throws Exception {
        long id = ticket(employee());

        say(employee(), "status of ticket #" + id)
                .andExpect(jsonPath("$.answer").value("I could not find ticket #" + id + " among the tickets you can see."))
                .andExpect(jsonPath("$.answer").value(not(containsString("printer"))));

        assertThat(logged(id, "NOT_FOUND")).isEqualTo(1);
    }

    @Test
    void aDifferentNumberFromTheModelIsRejected() throws Exception {
        String owner = employee();
        long id = ticket(owner);

        say(owner, "WRONGID status of ticket #" + id)
                .andExpect(jsonPath("$.answer").value(startsWith("I could not look up that ticket")));

        assertThat(logged(id, "REJECTED")).isEqualTo(1);
    }

    @Test
    void nothingIsReadWhenTheModelDoesNotCallTheTool() throws Exception {
        String owner = employee();
        long id = ticket(owner);

        say(owner, "NOTOOL status of ticket #" + id)
                .andExpect(jsonPath("$.answer").value(startsWith("I could not look up that ticket")));

        assertThat(logged(id, "NOT_CALLED")).isEqualTo(1);
    }
}
