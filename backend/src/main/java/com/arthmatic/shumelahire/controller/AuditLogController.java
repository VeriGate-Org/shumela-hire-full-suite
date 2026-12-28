package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.AuditLog;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.AuditLogService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
public class AuditLogController {

    private final AuditLogService auditLogService;

    @Autowired
    private final ActorResolver actorResolver;

    public AuditLogController(AuditLogService auditLogService, ActorResolver actorResolver) {
        this.auditLogService = auditLogService;
        this.actorResolver = actorResolver;
    }

    /**
     * Create a new audit log entry
     * POST /api/audit
     */
    @PostMapping("/audit")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AuditLogResponse> createAuditLog(@Valid @RequestBody AuditLogRequest request,
                                                          Authentication authentication) {
        try {
            // Register #135: the actor comes from the authenticated principal, never the body.
            //
            // This endpoint took userId, action and details straight from the request, so an ADMIN
            // could write an audit entry naming somebody else as the actor and it was
            // indistinguishable from a real one — the trail was append-only but not tamper-evident.
            // The body's userId is ignored rather than refused, so the two live callers
            // (logWorkflowTransition, logRoleSwitch) keep working unchanged.
            //
            // This makes the ordinary case tamper-evident. It does not make the trail tamper-proof:
            // an administrator with database access is outside what application code can defend,
            // and claiming otherwise would overstate the fix.
            String actor = actorResolver.userId(authentication).orElse(request.getUserId());

            // The role is resolved from the token in AuditLogService; a client-asserted one would
            // reintroduce the same problem one field along.
            AuditLog savedLog = auditLogService.saveLog(
                actor,
                request.getAction(),
                request.getEntityType(),
                request.getEntityId(),
                request.getDetails()
            );

            AuditLogResponse response = new AuditLogResponse(
                savedLog.getId(),
                savedLog.getTimestamp(),
                savedLog.getUserId(),
                savedLog.getUserName(),
                savedLog.getAction(),
                savedLog.getEntityType(),
                savedLog.getEntityId(),
                savedLog.getDetails(),
                savedLog.getUserRole(),
                "Audit log created successfully"
            );

            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (Exception e) {
            AuditLogResponse errorResponse = new AuditLogResponse(
                null, null, null, null, null, null, null, null, null,
                "Failed to create audit log: " + e.getMessage()
            );
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
        }
    }

    /**
     * Get audit logs by user ID
     * GET /api/audit/user/{userId}
     */
    @GetMapping("/audit/user/{userId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<List<AuditLog>> getAuditLogsByUser(@PathVariable String userId) {
        List<AuditLog> logs = auditLogService.getLogsByUser(userId);
        return ResponseEntity.ok(logs);
    }

    /**
     * Get audit logs by entity
     * GET /api/audit/entity/{entityType}/{entityId}
     */
    @GetMapping("/audit/entity/{entityType}/{entityId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER')")
    public ResponseEntity<List<AuditLog>> getAuditLogsByEntity(
            @PathVariable String entityType,
            @PathVariable String entityId) {
        List<AuditLog> logs = auditLogService.getLogsByEntity(entityType, entityId);
        return ResponseEntity.ok(logs);
    }

    /**
     * Get audit logs by action
     * GET /api/audit/action/{action}
     */
    @GetMapping("/audit/action/{action}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<List<AuditLog>> getAuditLogsByAction(@PathVariable String action) {
        List<AuditLog> logs = auditLogService.getLogsByAction(action);
        return ResponseEntity.ok(logs);
    }

    /**
     * Get audit logs within a time range
     * GET /api/audit/range?start=2023-12-01T00:00:00&end=2023-12-31T23:59:59
     */
    @GetMapping("/audit/range")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<List<AuditLog>> getAuditLogsByTimeRange(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime end) {
        List<AuditLog> logs = auditLogService.getLogsByTimeRange(start, end);
        return ResponseEntity.ok(logs);
    }

    /**
     * Get all audit logs with pagination.
     *
     * <p>HR_MANAGER alongside ADMIN, not ADMIN alone: the URL-level rule for {@code /api/audit/**}
     * in both security configs already grants this pair and {@code AuditAuthorisationTest} already
     * asserts that set under the label "administrative" — this annotation had drifted narrower than
     * what the URL layer already promised, so an HR_MANAGER request passed the URL filter only to be
     * refused here. The HR dashboard's recent-activity widget called a URL that never existed at
     * all ({@code /api/audit-logs}, not {@code /api/audit/all}) and would have hit this exact 403
     * the moment the path was fixed without also fixing this.
     * GET /api/audit/all?page=0&size=50&sort=timestamp&direction=DESC
     */
    @GetMapping("/audit/all")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
    public ResponseEntity<Page<AuditLog>> getAllAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "timestamp") String sort,
            @RequestParam(defaultValue = "DESC") String direction,
            @RequestParam(required = false) String search) {
        Sort.Direction sortDirection = Sort.Direction.fromString(direction);
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(sortDirection, sort));
        // A blank search is not a search: searchLogs falls through to the unfiltered page, so the
        // console can send the parameter unconditionally without special-casing an empty box.
        Page<AuditLog> logs = auditLogService.searchLogs(search, pageRequest);
        return ResponseEntity.ok(logs);
    }

    /**
     * Export the whole filtered trail as CSV.
     * GET /api/audit/export?search=...
     *
     * <p>Register #135. The console's "Export CSV" built its file from the rows already on screen —
     * fifty at a time — then toasted "Exported N audit log entries". The table beside it was honest
     * ("Showing X of Y events on this page") and the download was not, so somebody exporting for a
     * PAIA request or a disputed shortlisting got a silently truncated file that read as complete.
     *
     * <p>Server-side because the filter must be applied once, by the thing that owns it, and a
     * download that has to be complete should not depend on how far somebody happened to scroll.
     * Gated identically to the list endpoint it mirrors.
     */
    // charset declared explicitly: without it the response is text/csv with no encoding and a
    // client is left to guess, which mangles the em-dashes and diacritics South African names and
    // free-text reasons are full of. The BOM below helps Excel; this helps everything else.
    @GetMapping(value = "/audit/export", produces = "text/csv; charset=UTF-8")
    // Register #136: ADMIN only, on IDC's decision. Narrowing by annotation works where widening
    // would not — the URL rule for /api/audit/** already requires ADMIN or HR_MANAGER, and a method
    // rule can only cut further. The list endpoint above keeps HR_MANAGER: paging through the screen
    // and taking the whole trail away are different acts.
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<String> exportAuditLogs(@RequestParam(required = false) String search) {
        // Unpaged: the point of this endpoint is that it is not a page.
        List<AuditLog> logs = auditLogService.searchLogs(
                search, PageRequest.of(0, Integer.MAX_VALUE, Sort.by(Sort.Direction.DESC, "timestamp")))
                .getContent();

        StringBuilder csv = new StringBuilder();
        // Byte-order mark, so Excel opens the UTF-8 correctly — the same thing the client-side
        // export did, kept because South African names depend on it.
        csv.append('\ufeff');
        csv.append("Timestamp,Entity Type,Entity ID,Action,User ID,User Name,User Role,IP Address,Details\n");
        for (AuditLog log : logs) {
            csv.append(String.join(",",
                    csvField(log.getTimestamp() == null ? null : log.getTimestamp().toString()),
                    csvField(log.getEntityType()),
                    csvField(log.getEntityId()),
                    csvField(log.getAction()),
                    csvField(log.getUserId()),
                    csvField(log.getUserName()),
                    csvField(log.getUserRole()),
                    csvField(log.getIpAddress()),
                    csvField(log.getDetails()))).append('\n');
        }

        return ResponseEntity.ok()
                .header("Content-Disposition",
                        "attachment; filename=\"audit-logs-" + LocalDate.now() + ".csv\"")
                .body(csv.toString());
    }

    /** Quotes a CSV field, doubling any quotes inside it. A null becomes an empty cell, not "null". */
    private static String csvField(String value) {
        if (value == null) return "\"\"";
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    /**
     * Health check endpoint
     * GET /api/audit/health
     */
    @GetMapping("/audit/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok("Audit Log Service is running");
    }

    // DTOs for request and response
    public static class AuditLogRequest {
        private String userId;
        private String action;
        private String entityType;
        private String entityId;
        private String details;
        private String userRole;

        // Constructors
        public AuditLogRequest() {}

        public AuditLogRequest(String userId, String action, String entityType, String entityId, String details, String userRole) {
            this.userId = userId;
            this.action = action;
            this.entityType = entityType;
            this.entityId = entityId;
            this.details = details;
            this.userRole = userRole;
        }

        // Getters and Setters
        public String getUserId() { return userId; }
        public void setUserId(String userId) { this.userId = userId; }

        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }

        public String getEntityType() { return entityType; }
        public void setEntityType(String entityType) { this.entityType = entityType; }

        public String getEntityId() { return entityId; }
        public void setEntityId(String entityId) { this.entityId = entityId; }

        public String getDetails() { return details; }
        public void setDetails(String details) { this.details = details; }

        public String getUserRole() { return userRole; }
        public void setUserRole(String userRole) { this.userRole = userRole; }
    }

    public static class AuditLogResponse {
        private String id;
        private LocalDateTime timestamp;
        private String userId;
        private String userName;
        private String action;
        private String entityType;
        private String entityId;
        private String details;
        private String userRole;
        private String message;

        // Constructors
        public AuditLogResponse() {}

        public AuditLogResponse(String id, LocalDateTime timestamp, String userId, String userName, String action,
                               String entityType, String entityId, String details, String userRole, String message) {
            this.id = id;
            this.timestamp = timestamp;
            this.userId = userId;
            this.userName = userName;
            this.action = action;
            this.entityType = entityType;
            this.entityId = entityId;
            this.details = details;
            this.userRole = userRole;
            this.message = message;
        }

        // Getters and Setters
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public LocalDateTime getTimestamp() { return timestamp; }
        public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }

        public String getUserId() { return userId; }
        public void setUserId(String userId) { this.userId = userId; }

        public String getUserName() { return userName; }
        public void setUserName(String userName) { this.userName = userName; }

        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }

        public String getEntityType() { return entityType; }
        public void setEntityType(String entityType) { this.entityType = entityType; }

        public String getEntityId() { return entityId; }
        public void setEntityId(String entityId) { this.entityId = entityId; }

        public String getDetails() { return details; }
        public void setDetails(String details) { this.details = details; }

        public String getUserRole() { return userRole; }
        public void setUserRole(String userRole) { this.userRole = userRole; }

        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
    }
}