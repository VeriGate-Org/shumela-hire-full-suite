package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.entity.ReferenceListType;
import com.arthmatic.shumelahire.entity.ReferenceValue;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.ReferenceValueService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The tenant's reference lists.
 *
 * <p>Register #139. Reading a list is open to everyone who fills in a form — a recruiter choosing a
 * grade needs the grades. Changing one is ADMIN/HR_MANAGER: a reference list is the vocabulary the
 * whole tenant's records are written in, and editing it is closer to configuration than to
 * day-to-day work.
 *
 * <p>Nothing here enforces anything yet. The lists exist and can be maintained; the free-text
 * fields across Requisition, Application and JobPosting carry on accepting what they always have.
 * Switching that on is a separate decision — see {@code ReferenceValueService}.
 */
@RestController
@RequestMapping("/api/reference-lists")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
public class ReferenceValueController {

    private final ReferenceValueService referenceValueService;
    private final ActorResolver actorResolver;

    public ReferenceValueController(ReferenceValueService referenceValueService,
                                    ActorResolver actorResolver) {
        this.referenceValueService = referenceValueService;
        this.actorResolver = actorResolver;
    }

    /** Which lists exist, and whether each nests — so a client can build its own admin screen. */
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listTypes() {
        return ResponseEntity.ok(Arrays.stream(ReferenceListType.values())
                .map(t -> Map.<String, Object>of(
                        "listType", t.name(),
                        "displayName", t.getDisplayName(),
                        "supportsHierarchy", t.supportsHierarchy()))
                .toList());
    }

    /**
     * One list.
     *
     * <p>{@code activeOnly=true} is what a picker wants; the default returns retired values too,
     * because an admin screen and any record still holding a retired value both need them.
     */
    @GetMapping("/{listType}")
    public ResponseEntity<?> values(@PathVariable ReferenceListType listType,
                                    @RequestParam(defaultValue = "false") boolean activeOnly) {
        return ResponseEntity.ok(activeOnly
                ? referenceValueService.options(listType)
                : referenceValueService.list(listType));
    }

    @GetMapping("/{listType}/{id}/children")
    public ResponseEntity<?> children(@PathVariable ReferenceListType listType,
                                      @PathVariable String id) {
        if (!listType.supportsHierarchy()) {
            return ResponseEntity.badRequest().body(new ErrorResponse(
                    listType.getDisplayName() + " values do not nest."));
        }
        return ResponseEntity.ok(referenceValueService.children(id));
    }

    @PostMapping("/{listType}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> create(@PathVariable ReferenceListType listType,
                                    @RequestBody ReferenceValue body,
                                    Authentication authentication) {
        body.setListType(listType);
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(
                    referenceValueService.create(body, actor(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    @PutMapping("/{listType}/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> update(@PathVariable ReferenceListType listType,
                                    @PathVariable String id,
                                    @RequestBody ReferenceValue body,
                                    Authentication authentication) {
        try {
            return ResponseEntity.ok(referenceValueService.update(id, body, actor(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    /**
     * Retire a value, or reinstate one.
     *
     * <p>There is no DELETE. Removing a value would leave every record holding it pointing at
     * something the system can no longer explain — the opposite of what a controlled list is for.
     */
    @PostMapping("/{listType}/{id}/active")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<?> setActive(@PathVariable ReferenceListType listType,
                                       @PathVariable String id,
                                       @RequestParam boolean active,
                                       Authentication authentication) {
        try {
            return ResponseEntity.ok(
                    referenceValueService.setActive(id, active, actor(authentication)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage()));
        }
    }

    private String actor(Authentication authentication) {
        return actorResolver.userId(authentication).orElse(null);
    }
}
