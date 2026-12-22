package com.arthmatic.shumelahire.controller.performance;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.performance.PerformanceCycle;
import com.arthmatic.shumelahire.entity.performance.PerformanceContract;
import com.arthmatic.shumelahire.entity.performance.PerformanceTemplate;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.performance.PerformanceManagementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/performance")
@Validated
public class PerformanceManagementController {

    @Autowired
    private PerformanceManagementService performanceService;

    /** Names the actor from the session. These endpoints used to believe an X-User-Id header. */
    @Autowired
    private ActorResolver actorResolver;

    // ========== PERFORMANCE CYCLES ENDPOINTS ==========

    @PostMapping("/cycles")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER')")
    public ResponseEntity<PerformanceCycle> createCycle(
            @Valid @RequestBody PerformanceManagementService.CreateCycleRequest request,
            Authentication authentication) {

        try {
            String tenantId = TenantContext.requireCurrentTenant();
            PerformanceCycle cycle = performanceService.createCycle(
                    request, tenantId, actorResolver.actingUserId(authentication));
            return ResponseEntity.status(HttpStatus.CREATED).body(cycle);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/cycles")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER','EXECUTIVE','LINE_MANAGER')")
    public ResponseEntity<List<PerformanceCycle>> getCycles() {

        String tenantId = TenantContext.requireCurrentTenant();
        List<PerformanceCycle> cycles = performanceService.getCycles(tenantId);
        return ResponseEntity.ok(cycles);
    }

    @GetMapping("/cycles/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER','EXECUTIVE','LINE_MANAGER')")
    public ResponseEntity<PerformanceCycle> getCycle(@PathVariable String id) {

        String tenantId = TenantContext.requireCurrentTenant();
        Optional<PerformanceCycle> cycle = performanceService.getCycle(id, tenantId);
        return cycle.map(ResponseEntity::ok)
                   .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/cycles/{id}/activate")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER')")
    public ResponseEntity<Void> activateCycle(@PathVariable String id) {

        try {
            String tenantId = TenantContext.requireCurrentTenant();
            performanceService.activateCycle(id, tenantId);
            return ResponseEntity.ok().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // ========== PERFORMANCE CONTRACTS ENDPOINTS ==========

    @PostMapping("/contracts")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER')")
    public ResponseEntity<PerformanceContract> createContract(
            @Valid @RequestBody PerformanceManagementService.CreateContractRequest request) {

        try {
            String tenantId = TenantContext.requireCurrentTenant();
            PerformanceContract contract = performanceService.createContract(request, tenantId);
            return ResponseEntity.status(HttpStatus.CREATED).body(contract);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/contracts")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER','EXECUTIVE')"
            + " or (hasRole('LINE_MANAGER') and (@employeeAccess.isSelf(authentication, #employeeId)"
            + " or @employeeAccess.manages(authentication, #employeeId)))")
    public ResponseEntity<List<PerformanceContract>> getContracts(
            @RequestParam(required = false) String employeeId) {

        String tenantId = TenantContext.requireCurrentTenant();
        List<PerformanceContract> contracts;
        if (employeeId != null && !employeeId.isBlank()) {
            contracts = performanceService.getContractsByEmployee(employeeId, tenantId);
        } else {
            contracts = performanceService.getContracts(tenantId);
        }
        return ResponseEntity.ok(contracts);
    }

    @GetMapping("/contracts/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER','EXECUTIVE')"
            + " or (hasRole('LINE_MANAGER') and (@employeeAccess.ownsContract(authentication, #id)"
            + " or @employeeAccess.managesContract(authentication, #id)))")
    public ResponseEntity<PerformanceContract> getContract(@PathVariable String id) {

        String tenantId = TenantContext.requireCurrentTenant();
        Optional<PerformanceContract> contract = performanceService.getContract(id, tenantId);
        return contract.map(ResponseEntity::ok)
                      .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/contracts/{id}/submit")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER')"
            + " or (hasRole('LINE_MANAGER') and (@employeeAccess.ownsContract(authentication, #id)"
            + " or @employeeAccess.managesContract(authentication, #id)))")
    public ResponseEntity<Void> submitContract(@PathVariable String id) {

        try {
            String tenantId = TenantContext.requireCurrentTenant();
            performanceService.submitContract(id, tenantId);
            return ResponseEntity.ok().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    /** HR or the employee's own manager. Nobody approves their own contract, whatever their role. */
    @PostMapping("/contracts/{id}/approve")
    @PreAuthorize("(hasAnyRole('ADMIN','HR_MANAGER') or (hasRole('LINE_MANAGER')"
            + " and @employeeAccess.managesContract(authentication, #id)))"
            + " and !@employeeAccess.ownsContract(authentication, #id)")
    public ResponseEntity<Void> approveContract(
            @PathVariable String id,
            @RequestBody ApprovalRequest request,
            Authentication authentication) {

        try {
            String tenantId = TenantContext.requireCurrentTenant();
            performanceService.approveContract(
                    id, actorResolver.actingUserId(authentication), request.getComments(), tenantId);
            return ResponseEntity.ok().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // ========== PERFORMANCE TEMPLATES ENDPOINTS ==========

    @PostMapping("/templates")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER')")
    public ResponseEntity<PerformanceTemplate> createTemplate(
            @Valid @RequestBody PerformanceManagementService.CreateTemplateRequest request,
            Authentication authentication) {

        try {
            String tenantId = TenantContext.requireCurrentTenant();
            PerformanceTemplate template = performanceService.createTemplate(
                    request, tenantId, actorResolver.actingUserId(authentication));
            return ResponseEntity.status(HttpStatus.CREATED).body(template);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER','EXECUTIVE','LINE_MANAGER')")
    public ResponseEntity<List<PerformanceTemplate>> getTemplates() {

        String tenantId = TenantContext.requireCurrentTenant();
        List<PerformanceTemplate> templates = performanceService.getTemplates(tenantId);
        return ResponseEntity.ok(templates);
    }

    @GetMapping("/templates/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','HR_MANAGER','EXECUTIVE','LINE_MANAGER')")
    public ResponseEntity<PerformanceTemplate> getTemplate(@PathVariable String id) {

        String tenantId = TenantContext.requireCurrentTenant();
        Optional<PerformanceTemplate> template = performanceService.getTemplate(id, tenantId);
        return template.map(ResponseEntity::ok)
                      .orElse(ResponseEntity.notFound().build());
    }

    public static class ApprovalRequest {
        private String comments;

        public String getComments() { return comments; }
        public void setComments(String comments) { this.comments = comments; }
    }
}
