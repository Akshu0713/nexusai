package com.nexusai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {
        "spring.datasource.password=unused-overridden-by-service-connection",
        "app.security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC10ZXN0LW9ubHktc2VjcmV0ISE=",
        "app.security.cookie-secure=false",
        "app.admin.email=admin@example.com",
        "app.admin.password=admin-password-123",
        "app.storage.dir=target/test-documents"
})
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class DocumentFlowIntegrationTest {

    @Autowired MockMvc mvc;

    private record Account(String email, String token) {
    }

    private Account employee() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        String body = "{\"email\":\"%s\",\"password\":\"correct-horse-battery\",\"fullName\":\"T\"}".formatted(email);
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated()).andReturn();
        return new Account(email, bearer(result));
    }

    private String admin() throws Exception {
        String body = "{\"email\":\"admin@example.com\",\"password\":\"admin-password-123\"}";
        return bearer(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn());
    }

    private static String bearer(MvcResult result) throws Exception {
        return "Bearer " + JsonPath.<String>read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private static MockMultipartFile pdf() {
        return new MockMultipartFile("file", "policy.pdf", "application/pdf",
                ("%PDF-1.7 " + UUID.randomUUID()).getBytes());
    }

    private ResultActions upload(String token, MockMultipartFile file, String visibility) throws Exception {
        return mvc.perform(multipart("/api/v1/documents").file(file)
                .param("visibility", visibility).header("Authorization", token));
    }

    private String uploadedId(String token) throws Exception {
        MvcResult result = upload(token, pdf(), "PRIVATE")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.storageKey").doesNotExist())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private ResultActions read(String token, String id) throws Exception {
        return mvc.perform(get("/api/v1/documents/" + id).header("Authorization", token));
    }

    private ResultActions access(String token, String id, String json) throws Exception {
        return mvc.perform(put("/api/v1/documents/" + id + "/permissions").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void aPrivateDocumentIsInvisibleToOthers() throws Exception {
        String owner = employee().token();
        String stranger = employee().token();
        String id = uploadedId(owner);

        read(owner, id).andExpect(status().isOk());
        read(stranger, id).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/documents").header("Authorization", stranger))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')]").isEmpty());
        mvc.perform(delete("/api/v1/documents/" + id).header("Authorization", stranger))
                .andExpect(status().isNotFound());
    }

    @Test
    void sharingGrantsReadOnlyAccessAndCanBeRevoked() throws Exception {
        String owner = employee().token();
        Account colleague = employee();
        String id = uploadedId(owner);

        access(owner, id, "{\"visibility\":\"SHARED\",\"userEmails\":[\"%s\"]}".formatted(colleague.email()))
                .andExpect(status().isOk());
        read(colleague.token(), id).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/documents/" + id).header("Authorization", colleague.token()))
                .andExpect(status().isForbidden());

        access(owner, id, "{\"visibility\":\"PRIVATE\"}").andExpect(status().isOk());
        read(colleague.token(), id).andExpect(status().isNotFound());
    }

    @Test
    void onlyAdminsCanPublishToTheWholeOrganisation() throws Exception {
        String owner = employee().token();
        String other = employee().token();
        String id = uploadedId(owner);

        upload(owner, pdf(), "ORG").andExpect(status().isForbidden());
        access(owner, id, "{\"visibility\":\"ORG\"}").andExpect(status().isForbidden());
        access(admin(), id, "{\"visibility\":\"ORG\"}").andExpect(status().isOk());
        read(other, id).andExpect(status().isOk());
    }

    @Test
    void fakePdfsAndDuplicatesAreRejected() throws Exception {
        String owner = employee().token();
        var fake = new MockMultipartFile("file", "virus.pdf", "application/pdf", "MZ not a pdf".getBytes());
        upload(owner, fake, "PRIVATE").andExpect(status().isBadRequest());

        MockMultipartFile file = pdf();
        upload(owner, file, "PRIVATE").andExpect(status().isAccepted());
        upload(owner, file, "PRIVATE").andExpect(status().isConflict());
    }

    @Test
    void theOwnerCanDelete() throws Exception {
        String owner = employee().token();
        String id = uploadedId(owner);

        mvc.perform(delete("/api/v1/documents/" + id).header("Authorization", owner))
                .andExpect(status().isNoContent());
        read(owner, id).andExpect(status().isNotFound());
    }

    @Test
    void sharingChangesAreRecordedAndOnlyAdminsCanReadThem() throws Exception {
        Account owner = employee();
        Account colleague = employee();
        String path = "/api/v1/documents/" + uploadedId(owner.token()) + "/permissions";
        String share = "{\"visibility\":\"SHARED\",\"userEmails\":[\"%s\"]}".formatted(colleague.email());

        for (String body : new String[] {share, share, "{\"visibility\":\"PRIVATE\"}"}) {
            mvc.perform(put(path).header("Authorization", owner.token())
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        }

        mvc.perform(get("/api/v1/admin/access-changes").header("Authorization", owner.token()))
                .andExpect(status().isForbidden());
        String log = mvc.perform(get("/api/v1/admin/access-changes").header("Authorization", admin()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> mine = JsonPath.read(log, "$[?(@.changedBy == '%s')]".formatted(owner.email()));
        // Newest first. Repeating the same share changed nothing, so it is not recorded.
        assertThat(mine).hasSize(2);
        assertThat(mine.get(0)).containsEntry("from", "SHARED").containsEntry("to", "PRIVATE")
                .containsEntry("removed", List.of(colleague.email()));
        assertThat(mine.get(1)).containsEntry("from", "PRIVATE").containsEntry("to", "SHARED")
                .containsEntry("added", List.of(colleague.email()));
    }
}
