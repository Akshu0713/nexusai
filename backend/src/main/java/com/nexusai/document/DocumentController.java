package com.nexusai.document;

import com.nexusai.document.DocumentDtos.DocumentResponse;
import com.nexusai.document.DocumentDtos.UpdateAccessRequest;
import com.nexusai.user.PageResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class DocumentController {

    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    /** 202: the file is accepted, but it is not searchable until it has been processed. */
    @PostMapping(path = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    DocumentResponse upload(@AuthenticationPrincipal Jwt jwt,
                            @RequestPart("file") MultipartFile file,
                            @RequestParam(required = false) String title,
                            @RequestParam(defaultValue = "GENERAL") DocumentCategory category,
                            @RequestParam(defaultValue = "PRIVATE") Visibility visibility) {
        return documents.upload(userId(jwt), isAdmin(jwt), file, title, category, visibility);
    }

    @GetMapping("/documents")
    PageResponse<DocumentResponse> list(
            @AuthenticationPrincipal Jwt jwt,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return documents.list(userId(jwt), pageable);
    }

    @GetMapping("/admin/documents")
    PageResponse<DocumentResponse> listAll(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return documents.listAll(pageable);
    }

    @GetMapping("/documents/{id}")
    DocumentResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return documents.get(id, userId(jwt));
    }

    @PutMapping("/documents/{id}/permissions")
    DocumentResponse updateAccess(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                  @Valid @RequestBody UpdateAccessRequest request) {
        return documents.updateAccess(id, userId(jwt), isAdmin(jwt), request);
    }

    @PostMapping("/documents/{id}/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    DocumentResponse reindex(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return documents.reindex(id, userId(jwt), isAdmin(jwt));
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        documents.delete(id, userId(jwt), isAdmin(jwt));
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static boolean isAdmin(Jwt jwt) {
        return "ADMIN".equals(jwt.getClaimAsString("role"));
    }
}
