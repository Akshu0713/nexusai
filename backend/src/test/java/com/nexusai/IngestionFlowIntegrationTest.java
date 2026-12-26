package com.nexusai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nexusai.ingestion.Embedder;
import com.nexusai.ingestion.IngestionWorker;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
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

/** Real database, real PDFs, fake embeddings. It proves the pipeline, not the quality of the model. */
@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.storage.dir=target/test-documents"
})
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, IngestionFlowIntegrationTest.FakeEmbeddings.class})
class IngestionFlowIntegrationTest {

    /** Texts that share words get similar vectors. */
    @TestConfiguration
    static class FakeEmbeddings {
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
                    if (text.contains("EXPLODE")) {
                        throw new IllegalStateException("embedding service down");
                    }
                    float[] vector = new float[768];
                    vector[0] = 0.01f;
                    for (String word : text.toLowerCase().split("\\W+")) {
                        vector[Math.floorMod(word.hashCode(), 768)] += 1;
                    }
                    return vector;
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired IngestionWorker worker;

    private String employee() throws Exception {
        String body = "{\"email\":\"user-%s@example.com\",\"password\":\"correct-horse-battery\",\"fullName\":\"T\"}"
                .formatted(UUID.randomUUID());
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private static byte[] pdf(String... pages) throws IOException {
        try (PDDocument document = new PDDocument(); var out = new ByteArrayOutputStream()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (var content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(text);
                    content.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private String upload(String token, byte[] bytes) throws Exception {
        MvcResult result = mvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "doc.pdf", "application/pdf", bytes))
                        .header("Authorization", token))
                .andExpect(status().isAccepted()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private void drainQueue() {
        while (worker.processNext()) {
            // process every queued job, including retries
        }
    }

    private ResultActions document(String token, String id) throws Exception {
        return mvc.perform(get("/api/v1/documents/" + id).header("Authorization", token));
    }

    private ResultActions search(String token, String question) throws Exception {
        return mvc.perform(post("/api/v1/search").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"%s\"}".formatted(question)));
    }

    @Test
    void anIndexedDocumentIsFoundWithTheRightPage() throws Exception {
        String owner = employee();
        String id = upload(owner, pdf("Office parking opens at eight", "Travel claims need original receipts"));
        drainQueue();

        document(owner, id).andExpect(jsonPath("$.status").value("READY"));
        search(owner, "travel claims receipts")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].documentId").value(id))
                .andExpect(jsonPath("$[0].pageNumber").value(2));
    }

    @Test
    void searchNeverReturnsAnotherUsersPrivatePassages() throws Exception {
        String owner = employee();
        String stranger = employee();
        String id = upload(owner, pdf("Confidential salary bands for engineers"));
        drainQueue();

        search(stranger, "salary bands engineers")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.documentId == '" + id + "')]").isEmpty());
    }

    @Test
    void aPdfWithoutTextFails() throws Exception {
        String owner = employee();
        String id = upload(owner, pdf(""));
        drainQueue();

        document(owner, id).andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void aFailingModelIsRetriedThenReportedAndCanBeReindexed() throws Exception {
        String owner = employee();
        String id = upload(owner, pdf("EXPLODE"));
        drainQueue();

        document(owner, id).andExpect(jsonPath("$.status").value("FAILED"));
        mvc.perform(post("/api/v1/documents/" + id + "/reindex").header("Authorization", owner))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }
}
