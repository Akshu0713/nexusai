package com.nexusai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nexusai.chat.AnswerModel;
import com.nexusai.ingestion.Embedder;
import com.nexusai.ingestion.IngestionWorker;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Fake models: this checks retrieval, permissions and citations, not how good the answers are. */
@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.storage.dir=target/test-documents"
})
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, ChatFlowIntegrationTest.FakeModels.class})
class ChatFlowIntegrationTest {

    static final AtomicInteger MODEL_CALLS = new AtomicInteger();
    static final List<String> REWRITES = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class FakeModels {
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
                    vector[0] = 0.01f;
                    for (String word : text.toLowerCase().split("\\W+")) {
                        vector[Math.floorMod(word.hashCode(), 768)] += 1;
                    }
                    return vector;
                }
            };
        }

        @Bean
        @Primary
        AnswerModel fakeAnswerModel() {
            return (instructions, prompt) -> {
                if (instructions.startsWith("Rewrite the last question")) {
                    REWRITES.add(prompt);
                    // A canned rewrite: the test checks the wiring, not the model.
                    return "parking permits renew";
                }
                if (prompt.contains("EXPLODE")) {
                    throw new IllegalStateException("model down");
                }
                MODEL_CALLS.incrementAndGet();
                if (prompt.contains("UNSURE")) {
                    return "I could not find this in the documents you have access to. [1]";
                }
                if (prompt.contains("MARKERONLY")) {
                    return "[1]";
                }
                return "Original receipts are needed [1].";
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired IngestionWorker worker;

    private record Account(String email, String token) {
    }

    private Account employee() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        String body = "{\"email\":\"%s\",\"password\":\"correct-horse-battery\",\"fullName\":\"T\"}".formatted(email);
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return new Account(email,
                "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken"));
    }

    private String indexed(String token, String text) throws Exception {
        byte[] bytes = pdf(text);
        MvcResult result = mvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "doc.pdf", "application/pdf", bytes))
                        .header("Authorization", token))
                .andExpect(status().isAccepted()).andReturn();
        while (worker.processNext()) {
            // drain the queue
        }
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static byte[] pdf(String text) throws IOException {
        try (PDDocument document = new PDDocument(); var out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (var content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText(text);
                content.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private String session(String token) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/chat/sessions").header("Authorization", token))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private ResultActions ask(String token, String session, String question) throws Exception {
        return mvc.perform(post("/api/v1/chat/sessions/" + session + "/messages").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"%s\"}".formatted(question)));
    }

    private ResultActions history(String token, String session) throws Exception {
        return mvc.perform(get("/api/v1/chat/sessions/" + session + "/messages").header("Authorization", token));
    }

    @Test
    void answersFromADocumentAndCitesThePage() throws Exception {
        String user = employee().token();
        String document = indexed(user, "Travel claims need original receipts");

        ask(user, session(user), "travel claims receipts")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grounded").value(true))
                .andExpect(jsonPath("$.citations[0].documentId").value(document))
                .andExpect(jsonPath("$.citations[0].pageNumber").value(1));
    }

    @Test
    void aBareCitationIsNotShownAsAnAnswer() throws Exception {
        String user = employee().token();
        indexed(user, "MARKERONLY");

        ask(user, session(user), "MARKERONLY")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(startsWith("The model did not write an answer")))
                .andExpect(jsonPath("$.citations[0].number").value(1));
    }

    @Test
    void theModelsRefusalIsShownWithoutACitation() throws Exception {
        String user = employee().token();
        indexed(user, "UNSURE");

        ask(user, session(user), "UNSURE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("I could not find this in the documents you have access to."))
                .andExpect(jsonPath("$.grounded").value(false))
                .andExpect(jsonPath("$.citations").isEmpty());
    }

    @Test
    void aGreetingGetsAFixedReplyButAQuestionAfterHiIsStillSearched() throws Exception {
        String user = employee().token();
        indexed(user, "Travel claims need original receipts");
        int before = MODEL_CALLS.get();

        ask(user, session(user), "Hi, how are you?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(startsWith("Hi! I answer questions")))
                .andExpect(jsonPath("$.citations").isEmpty());
        assertThat(MODEL_CALLS.get()).isEqualTo(before);

        ask(user, session(user), "Hi travel claims receipts").andExpect(jsonPath("$.grounded").value(true));
    }

    @Test
    void refusesWithoutCallingTheModelWhenNothingIsRelevant() throws Exception {
        String user = employee().token();
        indexed(user, "Travel claims need original receipts");
        int before = MODEL_CALLS.get();

        ask(user, session(user), "maternity holiday allowance")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grounded").value(false))
                .andExpect(jsonPath("$.citations").isEmpty());
        assertThat(MODEL_CALLS.get()).isEqualTo(before);
    }

    @Test
    void aFollowUpIsSearchedWithContextButStoredAsTyped() throws Exception {
        String user = employee().token();
        indexed(user, "Parking permits renew every January");
        String session = session(user);
        ask(user, session, "parking permits renew").andExpect(jsonPath("$.searchedFor").value(nullValue()));

        ask(user, session, "what about it")
                .andExpect(jsonPath("$.grounded").value(true))
                .andExpect(jsonPath("$.searchedFor").value("parking permits renew"));

        history(user, session).andExpect(jsonPath("$[2].content").value("what about it"));
        assertThat(REWRITES.getLast()).contains("- parking permits renew")
                .contains("Previous answer:\nOriginal receipts are needed");
    }

    @Test
    void aClearNewQuestionIsNotRewritten() throws Exception {
        String user = employee().token();
        indexed(user, "Parking permits renew every January");
        String session = session(user);
        ask(user, session, "parking permits renew");
        int before = REWRITES.size();

        ask(user, session, "maternity holiday allowance for new employees")
                .andExpect(jsonPath("$.searchedFor").value(nullValue()))
                .andExpect(jsonPath("$.grounded").value(false));

        assertThat(REWRITES).hasSize(before);
    }

    @Test
    void aFollowUpWithNothingBeforeItIsNotRewritten() throws Exception {
        String user = employee().token();
        indexed(user, "Parking permits renew every January");
        int before = REWRITES.size();

        ask(user, session(user), "what about it").andExpect(jsonPath("$.grounded").value(false));

        assertThat(REWRITES).hasSize(before);
    }

    @Test
    void aFollowUpCannotReachADocumentAfterAccessIsRemoved() throws Exception {
        String owner = employee().token();
        Account colleague = employee();
        String document = indexed(owner, "Parking permits renew every January");
        String path = "/api/v1/documents/" + document + "/permissions";
        mvc.perform(put(path).header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"SHARED\",\"userEmails\":[\"%s\"]}".formatted(colleague.email())))
                .andExpect(status().isOk());
        String session = session(colleague.token());
        ask(colleague.token(), session, "parking permits renew").andExpect(jsonPath("$.grounded").value(true));

        mvc.perform(put(path).header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"visibility\":\"PRIVATE\"}")).andExpect(status().isOk());

        ask(colleague.token(), session, "what about it")
                .andExpect(jsonPath("$.grounded").value(false))
                .andExpect(jsonPath("$.citations").isEmpty());
        // The old answer was written from that document, so the model does not see it again.
        assertThat(REWRITES.getLast()).doesNotContain("Original receipts are needed");
    }

    @Test
    void chatsArePrivate() throws Exception {
        String owner = employee().token();
        String stranger = employee().token();
        String session = session(owner);

        history(stranger, session).andExpect(status().isNotFound());
        ask(stranger, session, "anything").andExpect(status().isNotFound());
    }

    @Test
    void losingAccessHidesOldCitations() throws Exception {
        String owner = employee().token();
        Account colleague = employee();
        String document = indexed(owner, "Parking permits renew every January");
        String path = "/api/v1/documents/" + document + "/permissions";
        mvc.perform(put(path).header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"SHARED\",\"userEmails\":[\"%s\"]}".formatted(colleague.email())))
                .andExpect(status().isOk());
        String session = session(colleague.token());
        ask(colleague.token(), session, "parking permits renew")
                .andExpect(jsonPath("$.citations[0].documentId").value(document));
        history(colleague.token(), session).andExpect(jsonPath("$[1].citations[0].number").value(1));

        mvc.perform(put(path).header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"visibility\":\"PRIVATE\"}")).andExpect(status().isOk());

        history(colleague.token(), session).andExpect(jsonPath("$[1].citations").isEmpty());
    }

    private void share(String owner, String document, String email) throws Exception {
        String body = email == null ? "{\"visibility\":\"PRIVATE\"}"
                : "{\"visibility\":\"SHARED\",\"userEmails\":[\"%s\"]}".formatted(email);
        mvc.perform(put("/api/v1/documents/" + document + "/permissions").header("Authorization", owner)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    @Test
    void anOldAnswerIsHiddenWhileAccessIsRemovedAndReturnsWithIt() throws Exception {
        String owner = employee().token();
        Account colleague = employee();
        String document = indexed(owner, "Parking permits renew every January");
        share(owner, document, colleague.email());
        String session = session(colleague.token());
        ask(colleague.token(), session, "parking permits renew");

        share(owner, document, null);
        history(colleague.token(), session)
                .andExpect(jsonPath("$[0].content").value("parking permits renew"))
                .andExpect(jsonPath("$[1].content").value(startsWith("This answer is hidden")))
                .andExpect(jsonPath("$[1].hidden").value(true))
                .andExpect(jsonPath("$[1].citations").isEmpty());

        share(owner, document, colleague.email());
        history(colleague.token(), session)
                .andExpect(jsonPath("$[1].content").value("Original receipts are needed [1]."));
    }

    @Test
    void anAnswerBuiltOnAnEarlierOneIsHiddenWithIt() throws Exception {
        String owner = employee().token();
        Account colleague = employee();
        String shared = indexed(owner, "Travel claims need original receipts");
        share(owner, shared, colleague.email());
        indexed(colleague.token(), "Parking permits renew every January");
        String session = session(colleague.token());
        ask(colleague.token(), session, "travel claims receipts");
        // The fake rewrite turns this into a parking question, answered from the colleague's own file.
        ask(colleague.token(), session, "what about it").andExpect(jsonPath("$.grounded").value(true));

        share(owner, shared, null);

        history(colleague.token(), session)
                .andExpect(jsonPath("$[3].content").value(startsWith("This answer is hidden")));
    }

    @Test
    void aModelOutageIsReportedAsUnavailable() throws Exception {
        String user = employee().token();
        indexed(user, "EXPLODE");

        ask(user, session(user), "EXPLODE").andExpect(status().isServiceUnavailable());
    }
}
