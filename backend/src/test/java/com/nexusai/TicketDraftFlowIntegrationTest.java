package com.nexusai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nexusai.chat.TicketDrafter;
import com.nexusai.ingestion.Embedder;
import com.nexusai.ticket.TicketDtos.CreateTicketRequest;
import com.nexusai.ticket.TicketPriority;
import java.util.List;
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
import org.springframework.test.web.servlet.ResultActions;

/** A fake drafter: this checks confirmation and ownership, not whether the model calls the tool. */
@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.storage.dir=target/test-documents"
})
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, TicketDraftFlowIntegrationTest.FakeModels.class})
class TicketDraftFlowIntegrationTest {

    private static final String REQUEST = "My VPN is down, please raise a ticket";

    @TestConfiguration
    static class FakeModels {
        @Bean
        @Primary
        TicketDrafter fakeDrafter() {
            return message -> message.contains("NOTOOL") ? Optional.empty()
                    : Optional.of(new CreateTicketRequest("VPN is down", message, TicketPriority.HIGH));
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

    private String employee() throws Exception {
        String body = "{\"email\":\"user-%s@example.com\",\"password\":\"correct-horse-battery\",\"fullName\":\"T\"}"
                .formatted(UUID.randomUUID());
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions say(String token, String message) throws Exception {
        MvcResult session = mvc.perform(post("/api/v1/chat/sessions").header("Authorization", token))
                .andExpect(status().isCreated()).andReturn();
        String id = JsonPath.read(session.getResponse().getContentAsString(), "$.id");
        return mvc.perform(post("/api/v1/chat/sessions/" + id + "/messages").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"%s\"}".formatted(message)));
    }

    private String draft(String token) throws Exception {
        MvcResult result = say(token, REQUEST).andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.ticketDraft.actionId");
    }

    private ResultActions act(String token, String action, String verb) throws Exception {
        return mvc.perform(post("/api/v1/actions/" + action + "/" + verb).header("Authorization", token));
    }

    private int ticketsFor(String action) {
        return jdbc.queryForObject("select count(*) from support_tickets where action_id = ?::uuid",
                Integer.class, action);
    }

    @Test
    void nothingIsCreatedUntilTheUserConfirms() throws Exception {
        String user = employee();
        String action = draft(user);
        assertThat(ticketsFor(action)).isZero();

        act(user, action, "confirm")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("VPN is down"))
                .andExpect(jsonPath("$.description").value(REQUEST))
                .andExpect(jsonPath("$.priority").value("HIGH"));
        assertThat(ticketsFor(action)).isEqualTo(1);
    }

    @Test
    void aDraftMakesAtMostOneTicket() throws Exception {
        String user = employee();
        String action = draft(user);
        act(user, action, "confirm").andExpect(status().isCreated());

        act(user, action, "confirm").andExpect(status().isConflict());
        assertThat(ticketsFor(action)).isEqualTo(1);
    }

    @Test
    void anotherUserCannotUseTheDraft() throws Exception {
        String action = draft(employee());

        act(employee(), action, "confirm").andExpect(status().isNotFound());
        assertThat(ticketsFor(action)).isZero();
    }

    @Test
    void aCancelledOrExpiredDraftCannotBeConfirmed() throws Exception {
        String user = employee();
        String cancelled = draft(user);
        act(user, cancelled, "cancel").andExpect(status().isNoContent());
        act(user, cancelled, "confirm").andExpect(status().isConflict());

        String expired = draft(user);
        jdbc.update("update pending_actions set expires_at = now() - interval '1 minute' where id = ?::uuid", expired);
        act(user, expired, "confirm").andExpect(status().isConflict());
    }

    @Test
    void theUserCanCorrectTheDraft() throws Exception {
        String user = employee();
        String action = draft(user);

        mvc.perform(post("/api/v1/actions/" + action + "/confirm").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"VPN fails\",\"description\":\"Since Monday\",\"priority\":\"LOW\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("VPN fails"))
                .andExpect(jsonPath("$.priority").value("LOW"));
    }

    private ResultActions history(String token, String session) throws Exception {
        return mvc.perform(get("/api/v1/chat/sessions/" + session + "/messages").header("Authorization", token));
    }

    private String latestSession(String token) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/chat/sessions").header("Authorization", token)).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$[0].id");
    }

    @Test
    void theDraftIsRestoredWithTheChatAndShowsWhatHappenedToIt() throws Exception {
        String user = employee();
        String action = draft(user);
        String session = latestSession(user);
        history(user, session)
                .andExpect(jsonPath("$[1].draft.actionId").value(action))
                .andExpect(jsonPath("$[1].draft.status").value("PENDING"))
                .andExpect(jsonPath("$[1].draft.priority").value("HIGH"))
                .andExpect(jsonPath("$[0].draft").isEmpty());

        MvcResult created = act(user, action, "confirm").andExpect(status().isCreated()).andReturn();
        Integer ticket = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        history(user, session)
                .andExpect(jsonPath("$[1].draft.status").value("CONFIRMED"))
                .andExpect(jsonPath("$[1].draft.ticketId").value(ticket));

        history(employee(), session).andExpect(status().isNotFound());
    }

    @Test
    void aRestoredDraftShowsThatItWasCancelledOrHasExpired() throws Exception {
        String user = employee();
        act(user, draft(user), "cancel").andExpect(status().isNoContent());
        history(user, latestSession(user)).andExpect(jsonPath("$[1].draft.status").value("CANCELLED"));

        String expired = draft(user);
        jdbc.update("update pending_actions set expires_at = now() - interval '1 minute' where id = ?::uuid", expired);
        String session = jdbc.queryForObject("select session_id::text from pending_actions where id = ?::uuid",
                String.class, expired);
        history(user, session).andExpect(jsonPath("$[1].draft.status").value("EXPIRED"));
    }

    @Test
    void aQuestionAboutTicketsIsNotARequestForOne() throws Exception {
        say(employee(), "How do I raise a ticket?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketDraft").doesNotExist());
    }

    @Test
    void noDraftIsShownWhenTheModelDoesNotCallTheTool() throws Exception {
        say(employee(), "NOTOOL please raise a ticket")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketDraft").doesNotExist());
    }
}
