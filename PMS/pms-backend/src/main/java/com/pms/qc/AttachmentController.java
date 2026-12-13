package com.pms.qc;

import com.pms.qc.AttachmentService.DownloadedAttachment;
import com.pms.qc.QcDtos.AttachmentResponse;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/qc")
class AttachmentController {

    private final AttachmentService service;

    AttachmentController(AttachmentService service) {
        this.service = service;
    }

    @PostMapping(value = "/inspections/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_INSPECT')")
    AttachmentResponse upload(@PathVariable UUID id,
                              @RequestParam(required = false) String ownerType,
                              @RequestParam(required = false) UUID ownerId,
                              @RequestParam("file") MultipartFile file) {
        return service.upload(id, ownerType, ownerId, file);
    }

    @PostMapping(value = "/ncrs/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('QC_NCR_MANAGE')")
    AttachmentResponse uploadNcr(@PathVariable UUID id, @RequestParam("file") MultipartFile file) {
        return service.uploadForNcr(id, file);
    }

    @GetMapping("/attachments/{id}/download")
    @PreAuthorize("hasAuthority('QC_VIEW')")
    ResponseEntity<byte[]> download(@PathVariable UUID id) {
        DownloadedAttachment doc = service.download(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(doc.contentType()));
        headers.setContentDisposition(ContentDisposition.inline().filename(doc.fileName()).build());
        return ResponseEntity.ok().headers(headers).body(doc.content());
    }
}
